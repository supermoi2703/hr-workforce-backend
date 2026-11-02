package com.hrmworkforce.backend.modules.organization.controller;

import com.jayway.jsonpath.JsonPath;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.entity.OrgUnitHeadHistory;
import com.hrmworkforce.backend.modules.organization.enums.OrgUnitType;
import com.hrmworkforce.backend.modules.organization.event.OrgUnitHeadChangedEvent;
import com.hrmworkforce.backend.modules.organization.repository.OrgUnitHeadHistoryRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gán trưởng phòng / trưởng team (lịch sử, audit, event), Ban Giám đốc, và luật "đơn vị còn người thì không ngừng
 * dùng được".
 */
@Transactional
@RecordApplicationEvents
class OrgLeadershipIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private OrgUnitHeadHistoryRepository historyRepository;
    @Autowired
    private ApplicationEvents events;

    private final LocalDate today = LocalDate.now(OrgConstants.BUSINESS_ZONE);

    private String hr;
    private String employeeToken;
    private UUID hn;
    private UUID ptpm;
    private UUID backend;
    private UUID chi;
    private UUID binh;
    private UUID an;
    private UUID onLeave;

    @BeforeEach
    void setUp() {
        hr = tokens.bearer(users.create("lead.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR));
        employeeToken = tokens.bearer(users.create("lead.employee@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE));
        hn = org.office("HN");
        ptpm = org.department("PTPM", false);
        backend = org.team("BACKEND", ptpm);
        chi = org.employee("Chi", hn, ptpm, null);
        binh = org.employee("Binh", hn, ptpm, backend);
        an = org.employee("An", hn, ptpm, backend);
        onLeave = org.employee("Nghi Dai", hn, ptpm, null, EmployeeStatus.ON_LEAVE);
    }

    // ===== Gán trưởng đơn vị =====

    @Test
    void assigningADepartmentHeadRecordsHistoryAuditAndEvent() throws Exception {
        send(put("/api/departments/" + ptpm + "/head"), hr, employeeJson(chi))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.headEmployeeId").value(chi.toString()));

        mockMvc.perform(get("/api/departments/" + ptpm + "/head-history").header(HttpHeaders.AUTHORIZATION, employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].employeeId").value(chi.toString()))
                .andExpect(jsonPath("$.data[0].fullName").value("Chi"))
                .andExpect(jsonPath("$.data[0].validFrom").value(today.toString()))
                .andExpect(jsonPath("$.data[0].validTo").value(nullValue()));

        assertThat(events.stream(OrgUnitHeadChangedEvent.class))
                .containsExactly(new OrgUnitHeadChangedEvent(OrgUnitType.DEPARTMENT, ptpm, null, chi, today));
        assertThat(audit().queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE action = 'ORG_UNIT_HEAD_CHANGED' AND target_id = ? AND metadata->>'after' = ?
                  AND metadata->>'kind' = 'DEPARTMENT'
                """, Integer.class, ptpm.toString(), chi.toString())).isEqualTo(1);

        // Gán lại đúng người đang giữ: không ghi gì thêm
        send(put("/api/departments/" + ptpm + "/head"), hr, employeeJson(chi)).andExpect(status().isOk());
        assertThat(events.stream(OrgUnitHeadChangedEvent.class)).hasSize(1);
    }

    @Test
    void changingTheHeadClosesThePreviousPeriodAndSameDayChangesReplaceIt() throws Exception {
        org.head(ptpm, chi);
        OrgUnitHeadHistory chiPeriod = new OrgUnitHeadHistory();
        chiPeriod.setUnitType(OrgUnitType.DEPARTMENT);
        chiPeriod.setUnitId(ptpm);
        chiPeriod.setEmployeeId(chi);
        chiPeriod.setValidFrom(today.minusDays(10));
        historyRepository.saveAndFlush(chiPeriod);

        send(put("/api/departments/" + ptpm + "/head"), hr, employeeJson(binh)).andExpect(status().isOk());
        List<OrgUnitHeadHistory> history = historyRepository
                .findAllByUnitTypeAndUnitIdOrderByValidFromDesc(OrgUnitType.DEPARTMENT, ptpm);
        assertThat(history).extracting(OrgUnitHeadHistory::getEmployeeId).containsExactly(binh, chi);
        assertThat(history.get(0).getValidTo()).isNull();
        assertThat(history.get(1).getValidTo()).isEqualTo(today.minusDays(1));

        // Bỏ trống ngay trong ngày: khoảng của Bình (mở hôm nay) bị xóa, không giữ khoảng 0 ngày
        send(put("/api/departments/" + ptpm + "/head"), hr, "{\"employeeId\": null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.headEmployeeId").value(nullValue()));
        assertThat(historyRepository.findAllByUnitTypeAndUnitIdOrderByValidFromDesc(OrgUnitType.DEPARTMENT, ptpm))
                .extracting(OrgUnitHeadHistory::getEmployeeId).containsExactly(chi);
        assertThat(events.stream(OrgUnitHeadChangedEvent.class))
                .extracting(OrgUnitHeadChangedEvent::previousHeadId, OrgUnitHeadChangedEvent::newHeadId)
                .containsExactly(tuple(chi, binh), tuple(binh, null));
    }

    @Test
    void headsMustBeActiveMembersOfTheirUnit() throws Exception {
        UUID ns = org.department("NS", false);
        UUID hrPerson = org.employee("Ha", hn, ns, null);

        send(put("/api/departments/" + ptpm + "/head"), hr, employeeJson(onLeave))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_HEAD_NOT_ACTIVE"));
        send(put("/api/departments/" + ptpm + "/head"), hr, employeeJson(hrPerson))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_HEAD_NOT_MEMBER"));
        send(put("/api/departments/" + ptpm + "/head"), hr, employeeJson(UUID.randomUUID()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORG_HEAD_NOT_FOUND"));
        send(put("/api/teams/" + backend + "/lead"), hr, employeeJson(chi))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_HEAD_NOT_MEMBER"));
        send(put("/api/teams/" + backend + "/lead"), employeeToken, employeeJson(binh))
                .andExpect(status().isForbidden());

        send(put("/api/teams/" + backend + "/lead"), hr, employeeJson(binh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.leadEmployeeId").value(binh.toString()));
        mockMvc.perform(get("/api/teams/" + backend + "/lead-history").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(jsonPath("$.data[0].employeeId").value(binh.toString()));

        UUID emptyDepartment = org.department("EMPTY", false);
        mockMvc.perform(post("/api/departments/" + emptyDepartment + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk());
        send(put("/api/departments/" + emptyDepartment + "/head"), hr, employeeJson(chi))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_INACTIVE"));
    }

    // ===== Ban Giám đốc =====

    @Test
    void thereIsAtMostOneExecutiveBoardAndItCannotBeDeactivated() throws Exception {
        UUID bgd = idOf(send(post("/api/departments"), hr, departmentJson("BGD", "Ban Giám đốc", true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.executive").value(true)));

        send(post("/api/departments"), hr, departmentJson("BGD2", "Ban Giám đốc 2", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXECUTIVE_DEPARTMENT_EXISTS"));
        send(put("/api/departments/" + ptpm), hr, departmentJson("PTPM", "Phát triển phần mềm", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXECUTIVE_DEPARTMENT_EXISTS"));
        mockMvc.perform(post("/api/departments/" + bgd + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXECUTIVE_DEPARTMENT_IN_USE"));

        // Không gửi "executive" khi sửa: giữ nguyên
        send(put("/api/departments/" + bgd), hr, "{\"code\": \"BGD\", \"name\": \"Ban Giám đốc công ty\"}")
                .andExpect(jsonPath("$.data.executive").value(true));
        send(put("/api/departments/" + bgd), hr, departmentJson("BGD", "Ban Giám đốc", false))
                .andExpect(jsonPath("$.data.executive").value(false));
        send(put("/api/departments/" + ptpm), hr, departmentJson("PTPM", "Phát triển phần mềm", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.executive").value(true));
    }

    // ===== Đơn vị còn nhân viên đang làm việc =====

    @Test
    void unitsWithWorkingEmployeesCannotBeDeactivated() throws Exception {
        deactivate("/api/offices/" + hn).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_UNIT_HAS_EMPLOYEES"));
        deactivate("/api/teams/" + backend).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_UNIT_HAS_EMPLOYEES"));

        UUID sales = org.department("SALES", false);
        org.employee("Sale", hn, sales, null);
        deactivate("/api/departments/" + sales).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_UNIT_HAS_EMPLOYEES"));

        UUID developer = idOf(send(post("/api/positions"), hr, "{\"code\": \"DEV\", \"name\": \"Developer\"}"));
        org.position(an, developer);
        deactivate("/api/positions/" + developer).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_UNIT_HAS_EMPLOYEES"));
    }

    @Test
    void formerEmployeesDoNotBlockDeactivation() throws Exception {
        UUID oldTeam = org.team("OLD", ptpm);
        org.employee("Da Nghi", hn, ptpm, oldTeam, EmployeeStatus.TERMINATED);

        deactivate("/api/teams/" + oldTeam).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
    }

    // ===== Helpers =====

    private ResultActions deactivate(String path) throws Exception {
        return mockMvc.perform(post(path + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String employeeJson(UUID employeeId) {
        return "{\"employeeId\": \"" + employeeId + "\"}";
    }

    private static String departmentJson(String code, String name, boolean executive) {
        return "{\"code\": \"" + code + "\", \"name\": \"" + name + "\", \"executive\": " + executive + "}";
    }

    /** Audit ghi qua JPA trong transaction của test: flush trước khi đọc bằng JDBC. */
    private JdbcTemplate audit() {
        entityManager.flush();
        return jdbcTemplate;
    }

    private UUID idOf(ResultActions result) throws Exception {
        String id = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.data.id");
        return UUID.fromString(id);
    }
}
