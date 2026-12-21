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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// API đơn nghỉ qua HTTP: mã lỗi, kiểm tra dữ liệu vào, người khác không xem được; rút đơn đăng ký giờ.
@Transactional
class LeaveControllerIntegrationTest extends AbstractIntegrationTest {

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
    private LocalDate leaveDay;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        var office = org.office("LC-HN");
        anToken = tokens.bearer(people.person("lc.an@test.com", RoleCodes.EMPLOYEE, office));
        people.person("lc.hr@test.com", RoleCodes.HR, office);
        outsiderToken = tokens.bearer(people.person("lc.out@test.com", RoleCodes.EMPLOYEE, office));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        leaveDay = today.plusDays(14).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        if (leaveDay.getYear() != today.getYear()) {
            // Cuối tháng 12: phép năm trừ vào quỹ của năm chứa ngày nghỉ, quỹ năm sau chưa được cộng.
            // Chọn ngày thường còn lại trong năm nay; không còn thì lấy hôm nay (không tính là ngày đã qua).
            leaveDay = today.plusDays(1);
            while (leaveDay.getYear() == today.getYear() && isWeekend(leaveDay)) {
                leaveDay = leaveDay.plusDays(1);
            }
            if (leaveDay.getYear() != today.getYear()) {
                leaveDay = today;
            }
        }
    }

    private static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void sendListAndWithdraw() throws Exception {
        mockMvc.perform(get("/api/leave-types").header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code").value(hasItem("ANNUAL")));

        mockMvc.perform(post("/api/leave-requests/preview").header("Authorization", anToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ANNUAL", leaveDay, leaveDay, "FULL_DAY", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days").value(1))
                .andExpect(jsonPath("$.data.problem").doesNotExist());

        String id = JsonPath.read(send(body("ANNUAL", leaveDay, leaveDay, "MORNING", "Đi khám"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.days").value(0.5))
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        send(body("ANNUAL", leaveDay, leaveDay, "FULL_DAY", "Trùng"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LEAVE_OVERLAP"));

        mockMvc.perform(get("/api/leave-requests/me").header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get("/api/leave-requests/" + id).header("Authorization", outsiderToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/leave-requests/" + id).header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approval.status").value("PENDING"));

        mockMvc.perform(post("/api/leave-requests/" + id + "/withdraw").header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
        mockMvc.perform(get("/api/leave-balances/me").header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.held").value(0));
    }

    @Test
    void reasonIsRequiredAndBadDatesAreRejected() throws Exception {
        send(body("ANNUAL", leaveDay, leaveDay, "FULL_DAY", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        send(body("ANNUAL", leaveDay.plusDays(1), leaveDay, "FULL_DAY", "Ngược ngày"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("LEAVE_INVALID_RANGE"));
    }

    @Test
    void scheduleRequestCanBeWithdrawnByItsSenderOnly() throws Exception {
        String id = JsonPath.read(mockMvc.perform(post("/api/shift-change-requests")
                        .header("Authorization", anToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startTime\":\"09:00\",\"reason\":\"Đưa con đi học\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(post("/api/shift-change-requests/" + id + "/withdraw").header("Authorization", outsiderToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/shift-change-requests/" + id + "/withdraw").header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
        mockMvc.perform(post("/api/shift-change-requests/" + id + "/withdraw").header("Authorization", anToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPROVAL_NOT_PENDING"));
    }

    private ResultActions send(String json) throws Exception {
        return mockMvc.perform(post("/api/leave-requests").header("Authorization", anToken)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String body(String type, LocalDate from, LocalDate to, String part, String reason) {
        return """
                {"leaveType":"%s","startDate":"%s","endDate":"%s","part":"%s"%s}"""
                .formatted(type, from, to, part, reason == null ? "" : ",\"reason\":\"" + reason + "\"");
    }
}
