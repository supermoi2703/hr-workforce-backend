package com.hrmworkforce.backend.modules.leave;

import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// API đơn làm từ xa qua HTTP: gửi, mã lỗi, kiểm tra dữ liệu vào, quyền.
@Transactional
class RemoteWorkControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private OrgTestData org;

    private String anToken;
    private String outsiderToken;
    private LocalDate monday;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        var office = org.office("RC-HN");
        anToken = tokens.bearer(people.person("rc.an@test.com", RoleCodes.EMPLOYEE, office));
        people.person("rc.hr@test.com", RoleCodes.HR, office);
        outsiderToken = tokens.bearer(people.person("rc.out@test.com", RoleCodes.EMPLOYEE, office));
        monday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusMonths(1).withDayOfMonth(1)
                .with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY));
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void previewSendListAndWithdraw() throws Exception {
        mockMvc.perform(post("/api/remote-work-requests/preview").header("Authorization", anToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("FULL_DAY", "HEALTH", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days").value(1))
                .andExpect(jsonPath("$.data.personal").value(true))
                .andExpect(jsonPath("$.data.usage.maxPersonalMonth").value(2))
                .andExpect(jsonPath("$.data.problem").doesNotExist());

        String response = send("FULL_DAY", "HEALTH", "Đau lưng, vẫn làm được").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(response, "$.data.id");

        mockMvc.perform(get("/api/remote-work-requests/me").header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].reason").value("HEALTH"));
        mockMvc.perform(get("/api/remote-work-requests/{id}", id).header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approval.type").value("WFH"));
        mockMvc.perform(get("/api/remote-work-requests/{id}", id).header("Authorization", outsiderToken))
                .andExpect(status().isNotFound());

        send("MORNING", "DISASTER", "Ngập đường").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REMOTE_OVERLAP"));

        mockMvc.perform(post("/api/remote-work-requests/{id}/withdraw", id).header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
    }

    @Test
    void reasonAndDetailAreRequired() throws Exception {
        send("FULL_DAY", "HEALTH", " ").andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/remote-work-requests").header("Authorization", anToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("FULL_DAY", "NOT_A_REASON", "Chi tiết")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void needsLogin() throws Exception {
        mockMvc.perform(get("/api/remote-work-requests/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/remote-work-requests").contentType(MediaType.APPLICATION_JSON)
                        .content(body("FULL_DAY", "HEALTH", "Chi tiết")))
                .andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions send(String part, String reason, String detail)
            throws Exception {
        return mockMvc.perform(post("/api/remote-work-requests").header("Authorization", anToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(part, reason, detail)));
    }

    private String body(String part, String reason, String detail) {
        String detailField = detail == null ? "" : ",\"detail\":\"%s\"".formatted(detail);
        return "{\"workDate\":\"%s\",\"part\":\"%s\",\"reason\":\"%s\"%s}".formatted(monday, part, reason, detailField);
    }
}
