package com.hrmworkforce.backend.modules.policy;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dùng khóa đã seed approval.leave_hr_step_min_days (INTEGER 1–365, cho ghi đè theo văn phòng). */
@Transactional
class PolicyControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String KEY = "approval.leave_hr_step_min_days";
    /** Khóa kiểu TIME (HH:mm), cho ghi đè theo văn phòng. */
    private static final String WORK_START = "calendar.work_start";

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private AuditLogRepository auditRepository;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;

    private String hr;

    @BeforeEach
    void setUp() {
        policySettings.evict();
        // HR toàn công ty (HR + HR_COMPANY): sửa được mọi phạm vi
        User hrUser = users.create("policy.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        hrUser.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrUser);
        hr = tokens.bearer(hrUser);
    }

    @Test
    void officeHrChangesOnlyValuesOfOwnOffice() throws Exception {
        UUID ownOffice = UUID.randomUUID();
        String officeHr = tokens.bearer(people.person("policy.office-hr@test.com", RoleCodes.HR, ownOffice));
        LocalDate tomorrow = LocalDate.now(BusinessTime.ZONE).plusDays(1);

        mockMvc.perform(get("/api/policies/" + KEY).header(HttpHeaders.AUTHORIZATION, officeHr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manageScope.companyWide").value(false))
                .andExpect(jsonPath("$.data.manageScope.officeId").value(ownOffice.toString()));
        add(officeHr, KEY, ownOffice, "5", tomorrow).andExpect(status().isCreated());
        add(officeHr, KEY, null, "5", tomorrow).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POLICY_OUT_OF_SCOPE"));
        add(officeHr, KEY, UUID.randomUUID(), "5", tomorrow).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POLICY_OUT_OF_SCOPE"));
        assertThat(policySettings.getInt(KEY, null, tomorrow)).isEqualTo(3);
    }

    @Test
    void officeHrDeletesOnlyValuesOfOwnOffice() throws Exception {
        UUID ownOffice = UUID.randomUUID();
        String officeHr = tokens.bearer(people.person("policy.office-del@test.com", RoleCodes.HR, ownOffice));
        LocalDate tomorrow = LocalDate.now(BusinessTime.ZONE).plusDays(1);
        String company = valueId(add(null, "5", tomorrow));
        String other = valueId(add(UUID.randomUUID(), "6", tomorrow));
        String own = valueId(add(ownOffice, "7", tomorrow));

        for (String id : new String[]{company, other}) {
            mockMvc.perform(delete("/api/policies/" + KEY + "/values/" + id)
                            .header(HttpHeaders.AUTHORIZATION, officeHr))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("POLICY_OUT_OF_SCOPE"));
        }
        mockMvc.perform(delete("/api/policies/" + KEY + "/values/" + own).header(HttpHeaders.AUTHORIZATION, officeHr))
                .andExpect(status().isOk());
    }

    @Test
    void officeHrWithoutEmployeeProfileChangesNothing() throws Exception {
        String unlinked = tokens.bearer(users.create("policy.unlinked@test.com", UserStatus.ACTIVE, RoleCodes.HR));
        LocalDate tomorrow = LocalDate.now(BusinessTime.ZONE).plusDays(1);

        mockMvc.perform(get("/api/policies/" + KEY).header(HttpHeaders.AUTHORIZATION, unlinked))
                .andExpect(jsonPath("$.data.manageScope.companyWide").value(false))
                .andExpect(jsonPath("$.data.manageScope.officeId").isEmpty());
        add(unlinked, KEY, UUID.randomUUID(), "5", tomorrow).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POLICY_OUT_OF_SCOPE"));
    }

    @AfterEach
    void tearDown() {
        policySettings.evict();
    }

    @Test
    void employeeCannotReadPolicies() throws Exception {
        User employee = users.create("policy.emp@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(get("/api/policies").header(HttpHeaders.AUTHORIZATION, tokens.bearer(employee)))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrListsPoliciesWithCurrentValue() throws Exception {
        mockMvc.perform(get("/api/policies").param("ownerModule", "approval").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].key").value(KEY))
                .andExpect(jsonPath("$.data[0].valueType").value("INTEGER"))
                .andExpect(jsonPath("$.data[0].currentValue").value("3"));
    }

    @Test
    void futureValueIsAddedWithHistoryAndAuditButTodayIsUnchanged() throws Exception {
        LocalDate tomorrow = LocalDate.now(BusinessTime.ZONE).plusDays(1);

        add(null, "5", tomorrow).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.inEffect").value(false));

        assertThat(policySettings.getInt(KEY)).isEqualTo(3);
        assertThat(policySettings.getInt(KEY, null, tomorrow)).isEqualTo(5);
        mockMvc.perform(get("/api/policies/" + KEY).header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(jsonPath("$.data.values.length()").value(2))
                .andExpect(jsonPath("$.data.values[0].value").value("5"));
        assertThat(auditRepository.findAll())
                .anySatisfy(log -> {
                    assertThat(log.getAction()).isEqualTo(AuditAction.POLICY_UPDATED);
                    assertThat(log.getTargetId()).isEqualTo(KEY);
                    assertThat(log.getMetadata()).contains("\"from\"").contains("3").contains("5");
                });
    }

    @Test
    void sameFutureDateUpdatesInsteadOfDuplicating() throws Exception {
        LocalDate nextWeek = LocalDate.now(BusinessTime.ZONE).plusDays(7);
        add(null, "5", nextWeek).andExpect(status().isCreated());
        add(null, "6", nextWeek).andExpect(status().isCreated());

        assertThat(policySettings.getInt(KEY, null, nextWeek)).isEqualTo(6);
    }

    @Test
    void officeOverrideIsAccepted() throws Exception {
        UUID office = UUID.randomUUID();
        LocalDate tomorrow = LocalDate.now(BusinessTime.ZONE).plusDays(1);

        add(office, "1", tomorrow).andExpect(status().isCreated());

        assertThat(policySettings.getInt(KEY, office, tomorrow)).isEqualTo(1);
        assertThat(policySettings.getInt(KEY, UUID.randomUUID(), tomorrow)).isEqualTo(3);
    }

    @Test
    void invalidValuesAreRejected() throws Exception {
        LocalDate tomorrow = LocalDate.now(BusinessTime.ZONE).plusDays(1);

        add(null, "abc", tomorrow).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_POLICY_VALUE"));
        add(null, "0", tomorrow).andExpect(status().isBadRequest()); // min = 1
        add(null, "999", tomorrow).andExpect(status().isBadRequest()); // max = 365
    }

    @Test
    void timeValuesMustBeHourMinute() throws Exception {
        LocalDate tomorrow = LocalDate.now().plusDays(1);

        for (String invalid : new String[]{"8h30", "8:30", "25:00", "08:30:00", "abc"}) {
            add(WORK_START, null, invalid, tomorrow).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_POLICY_VALUE"));
        }
        add(WORK_START, null, " 08:00 ", tomorrow).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.value").value("08:00"));
        mockMvc.perform(get("/api/policies/" + WORK_START).header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(jsonPath("$.data.valueType").value("TIME"));
    }

    @Test
    void pastDatesAndValuesInEffectCannotChange() throws Exception {
        add(null, "4", LocalDate.now(BusinessTime.ZONE).minusDays(1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("POLICY_VALUE_IN_EFFECT"));
        // giá trị ban đầu (2000-01-01) đã có hiệu lực → không xóa được
        String body = mockMvc.perform(get("/api/policies/" + KEY).header(HttpHeaders.AUTHORIZATION, hr))
                .andReturn().getResponse().getContentAsString();
        String seededId = JsonPath.read(body, "$.data.values[0].id");

        mockMvc.perform(delete("/api/policies/" + KEY + "/values/" + seededId).header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isConflict());
    }

    @Test
    void futureValueCanBeDeleted() throws Exception {
        String body = add(null, "5", LocalDate.now(BusinessTime.ZONE).plusDays(3)).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.data.id");

        mockMvc.perform(delete("/api/policies/" + KEY + "/values/" + id).header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk());
        assertThat(policySettings.getInt(KEY, null, LocalDate.now(BusinessTime.ZONE).plusDays(3))).isEqualTo(3);
    }

    @Test
    void unknownPolicyReturns404() throws Exception {
        mockMvc.perform(get("/api/policies/test.nothing").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POLICY_NOT_FOUND"));
    }

    private ResultActions add(UUID officeId, String value, LocalDate validFrom) throws Exception {
        return add(KEY, officeId, value, validFrom);
    }

    private ResultActions add(String key, UUID officeId, String value, LocalDate validFrom) throws Exception {
        return add(hr, key, officeId, value, validFrom);
    }

    private static String valueId(ResultActions created) throws Exception {
        String body = created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private ResultActions add(String bearer, String key, UUID officeId, String value, LocalDate validFrom)
            throws Exception {
        String office = officeId == null ? "null" : "\"" + officeId + "\"";
        return mockMvc.perform(post("/api/policies/" + key + "/values")
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"officeId\":%s,\"value\":\"%s\",\"validFrom\":\"%s\"}".formatted(office, value, validFrom)));
    }
}
