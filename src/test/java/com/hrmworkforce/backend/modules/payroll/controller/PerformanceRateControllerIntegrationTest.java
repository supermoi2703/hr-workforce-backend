package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class PerformanceRateControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/payroll/performance-rates";

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JsonMapper json;

    private User hr;
    private User config;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        UUID office = UUID.randomUUID();
        hr = people.person("rates.hr." + office + "@test.com", "HR", office);
        config = people.person("rates.config." + office + "@test.com", "HR_COMPANY", office);
        today = LocalDate.now(clock);
    }

    @Test
    @DisplayName("R-3, W10-03 requires payroll:config, rejects negative amounts and protects effective rates")
    void rejectsUnauthorizedAndInvalidRequests() throws Exception {
        UUID effective = seedSeniorRateId();
        as(hr, get(BASE)).andExpect(status().isForbidden());
        as(hr, request(5000000, today.plusDays(1))).andExpect(status().isForbidden());
        as(hr, delete(BASE + "/{id}", effective)).andExpect(status().isForbidden());
        as(config, request(-1, today.plusDays(1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        as(config, delete(BASE + "/{id}", effective))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RATE_IN_USE"));
    }

    @Test
    @DisplayName("W10-03 generic payroll policy writes also require payroll:config and redact values from audit")
    void w10_03_payrollPolicyWritesRequireConfig() throws Exception {
        String url = "/api/policies/payroll.base_salary/values";
        String request = "{\"value\":\"87654321\",\"validFrom\":\"" + today.plusDays(365) + "\"}";
        as(hr, post(url).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isForbidden());
        String response = as(config, post(url).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = json.readTree(response).get("data").get("id").asString();
        as(hr, delete(url + "/" + id)).andExpect(status().isForbidden());
        as(config, delete(url + "/" + id)).andExpect(status().isOk());
        entityManager.flush();
        assertThat(jdbc.queryForList("""
                select metadata::text from audit_logs where action in ('POLICY_UPDATED', 'POLICY_VALUE_DELETED')
                and target_id = 'payroll.base_salary'
                """, String.class)).hasSize(2).allSatisfy(meta -> assertThat(meta).doesNotContain("87654321"));
    }

    @Test
    @DisplayName("R-3 lists active, historical and future rates and deletes a future rate")
    void listsAndDeletesScheduledRate() throws Exception {
        LocalDate future = today.plusDays(1);
        LocalDate effective = LocalDate.of(2026, 11, 1);
        String active = as(config, request(4750000, effective))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.active").value(true))
                .andReturn().getResponse().getContentAsString();
        String activeId = json.readTree(active).get("data").get("id").asString();
        String created = as(config, request(5000000, future))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.effectiveFrom").value(future.toString()))
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(created).get("data").get("id").asString();

        as(config, get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == '%s')].active".formatted(activeId)).value(true))
                .andExpect(jsonPath("$.data[?(@.id == '%s')].active".formatted(seedSeniorRateId())).value(false))
                .andExpect(jsonPath("$.data[?(@.id == '%s')].amount".formatted(id)).value(5000000));
        as(config, delete(BASE + "/{id}", id)).andExpect(status().isOk());
        as(config, delete(BASE + "/{id}", id))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RATE_NOT_FOUND"));
    }

    @Test
    @DisplayName("R-3 a duplicate general rate for the same date returns a conflict")
    void rejectsDuplicateGeneralRate() throws Exception {
        as(config, request(5000000, LocalDate.of(2026, 1, 1)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RATE_ALREADY_EXISTS"));
    }

    private UUID seedSeniorRateId() {
        return jdbc.queryForObject("""
                select id from payroll_performance_rates
                where level = 'SENIOR' and position_id is null and effective_from = date '2026-01-01'
                """, UUID.class);
    }

    private MockHttpServletRequestBuilder request(int amount, LocalDate date) {
        return post(BASE).contentType(MediaType.APPLICATION_JSON).content("""
                {"level":"SENIOR","amount":%d,"effectiveFrom":"%s"}
                """.formatted(amount, date));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }
}
