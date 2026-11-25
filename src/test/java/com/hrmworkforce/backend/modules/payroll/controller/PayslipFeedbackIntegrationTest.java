package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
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

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ đặc tả lương v1 (mục 5 PR-30..33, mục 6 quyền) và thiết kế giao diện M-L6, M-L7. Ca:
  PF-01 phiếu của tôi: kỳ CALCULATED, APPROVED là 404; PUBLISHED là 200 chỉ phiếu của mình, no-store; me/periods không
        liệt kê kỳ chưa phát hành; người không có phiếu 404; nhân viên gọi D1 payslips/{employeeId} là 403
  PF-02 phản hồi: CONFIRM được rồi gửi lần hai 409 FEEDBACK_ALREADY_SENT; DISPUTE thiếu note hoặc dưới 10 ký tự 400;
        sau hạn 409 FEEDBACK_EXPIRED; kỳ CLOSED 409 FEEDBACK_EXPIRED; kỳ chưa phát hành 404
  PF-03 EMPLOYEE, HR văn phòng, MANAGER, ADMIN gọi complaints và resolve: 403
  PF-04 xử lý: từ chối thiếu lý do 400, đủ lý do RESOLVED, xử lý lần hai 409; chấp nhận tạo ADJUST đúng số ở kỳ đích (xem
        qua API khoản nhập) và lưu adjust_input_id; kỳ đích APPROVED 409 và thắc mắc vẫn OPEN; id của CONFIRM là 404
  PF-05 đóng kỳ: còn hạn 409; hết hạn còn thắc mắc OPEN 409; hết hạn không còn thắc mắc mở (người không phản hồi không
        chặn) thì CLOSED; EMPLOYEE, HR đóng kỳ 403
  PF-06 audit xử lý thắc mắc không chứa số tiền
 Test chạy trong giao dịch (rollback), nên không để lại tài khoản HR_COMPANY. Hạn thắc mắc đặt bằng SQL thay vì dịch Clock.
 */
@Transactional
class PayslipFeedbackIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final YearMonth TARGET = YearMonth.of(2026, 11);
    private static final YearMonth APPROVED_TARGET = YearMonth.of(2026, 12);
    private static final String BASE = "/api/payroll";
    private static final String REASON = "Da doi chieu lai bang cong thang 10";
    private static final String NOTE = "Toi thay so ngay cong chua dung";

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper json;
    @PersistenceContext
    private EntityManager entityManager;

    private String tag;
    private UUID office;
    private User emp;
    private User other;
    private User outsider;
    private User mgr;
    private User admin;
    private User hrA;
    private User hrc;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        office = UUID.randomUUID();
        emp = people.person("pf.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        other = people.person("pf.other." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        outsider = people.person("pf.out." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        mgr = people.person("pf.mgr." + tag + "@test.com", RoleCodes.MANAGER, office);
        admin = people.person("pf.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("pf.hr." + tag + "@test.com", RoleCodes.HR, office);
        hrc = people.person("pf.hrc." + tag + "@test.com", RoleCodes.HR, office);
        hrc.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        hrc = userRepository.saveAndFlush(hrc);
        period(MONTH, "PUBLISHED", LocalDate.now().plusDays(3));
        period(TARGET, "OPEN", null);
        period(APPROVED_TARGET, "APPROVED", null);
        payslip(emp.getEmployeeId());
        payslip(other.getEmployeeId());
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    @DisplayName("W10-01 owner can see published payslip and cannot see someone else's")
    void pf01_myPayslipRules() throws Exception {
        for (String state : List.of("CALCULATED", "APPROVED")) {
            setStatus(MONTH, state, null);
            as(emp, get(BASE + "/me/payslips/2026-10")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PAYSLIP_NOT_FOUND"));
            as(emp, get(BASE + "/me/periods")).andExpect(jsonPath("$.data.length()").value(0));
        }
        setStatus(MONTH, "PUBLISHED", LocalDate.now().plusDays(3));

        as(emp, get(BASE + "/me/payslips/2026-10")).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.payslip.employeeId").value(emp.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.payslip.lines.length()").value(2))
                .andExpect(jsonPath("$.data.canRespond").value(true))
                .andExpect(jsonPath("$.data.ackStatus").value("PENDING"));
        as(emp, get(BASE + "/me/periods")).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].month").value("2026-10"));
        as(outsider, get(BASE + "/me/payslips/2026-10")).andExpect(status().isNotFound());
        as(emp, get(BASE + "/me/payslips/2026-01")).andExpect(status().isNotFound());
        as(emp, get(BASE + "/periods/2026-10/payslips/" + other.getEmployeeId())).andExpect(status().isForbidden());
    }

    @Test
    void pf02_feedbackRules() throws Exception {
        as(emp, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"));
        as(emp, get(BASE + "/me/payslips/2026-10")).andExpect(jsonPath("$.data.ackStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.canRespond").value(false));
        as(emp, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FEEDBACK_ALREADY_SENT"));

        as(other, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"DISPUTE\"}")).andExpect(status().isBadRequest());
        as(other, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"DISPUTE\",\"note\":\"ngan\"}")).andExpect(status().isBadRequest());
        as(other, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"DISPUTE\",\"note\":\"" + NOTE + "\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("OPEN"));
        as(other, get(BASE + "/me/payslips/2026-10")).andExpect(jsonPath("$.data.ackStatus").value("DISPUTED"));

        // Sau hạn và kỳ CLOSED: hết hạn. Người chưa phản hồi chỉ là không thắc mắc.
        payslip(outsider.getEmployeeId());
        setStatus(MONTH, "PUBLISHED", LocalDate.now().minusDays(1));
        as(outsider, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FEEDBACK_EXPIRED"));
        setStatus(MONTH, "CLOSED", LocalDate.now().plusDays(3));
        as(outsider, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FEEDBACK_EXPIRED"));
        setStatus(MONTH, "APPROVED", null);
        as(outsider, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("W10-07 only the owner through me and company HR through complaints")
    void pf03_complaintsNeedManage() throws Exception {
        UUID id = dispute(emp);
        as(emp, get(BASE + "/me/payslips/2026-10"))
                .andExpect(jsonPath("$.data.feedback.note").value(NOTE));
        as(other, get(BASE + "/me/payslips/2026-10"))
                .andExpect(jsonPath("$.data.feedback").doesNotExist());
        as(outsider, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isNotFound());
        for (User user : List.of(emp, other, hrA, mgr, admin)) {
            as(user, get(BASE + "/complaints").param("month", "2026-10")).andExpect(status().isForbidden());
            as(user, get(BASE + "/complaints/" + id)).andExpect(status().isForbidden());
            as(user, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"decision\":\"REJECTED\",\"reason\":\"" + REASON + "\"}"))
                    .andExpect(status().isForbidden());
        }
        as(hrc, get(BASE + "/complaints/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.note").value(NOTE));
        jdbc.update("""
                insert into role_permissions (role_id, permission_id)
                select r.id, p.id from roles r cross join permissions p
                where r.code = 'ADMIN' and p.code = 'payroll:manage'
                """);
        entityManager.flush();
        entityManager.clear();
        rolePermissionService.evictAll();
        as(admin, get(BASE + "/complaints/" + id)).andExpect(status().isForbidden());
    }

    @Test
    void pf04_resolveRules() throws Exception {
        UUID id = dispute(emp);

        as(hrc, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"REJECTED\",\"reason\":\"short\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        // Chấp nhận vào kỳ đích đã APPROVED: 409, quyết định không lưu.
        as(hrc, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content(accept("2026-12", 500000))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_PERIOD_LOCKED_FOR_INPUT"));
        as(hrc, get(BASE + "/complaints/" + id)).andExpect(jsonPath("$.data.status").value("OPEN"));

        as(hrc, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content(accept("2026-11", 500000))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.decision").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.adjustInputId").isString());
        as(hrc, get(BASE + "/periods/2026-11/inputs").param("employeeId", emp.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("ADJUST"))
                .andExpect(jsonPath("$.data[0].amount").value(500000))
                .andExpect(jsonPath("$.data[0].adjustSourceMonth").value("2026-10"));
        entityManager.flush();
        assertThat(jdbc.queryForObject("select adjust_input_id is not null from payslip_feedback where id = ?",
                Boolean.class, id)).isTrue();

        as(hrc, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"REJECTED\",\"reason\":\"" + REASON + "\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMPLAINT_ALREADY_RESOLVED"));

        UUID second = dispute(other);
        as(hrc, post(BASE + "/complaints/" + second + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"REJECTED\",\"reason\":\"" + REASON + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.decision").value("REJECTED"));
    }

    @Test
    void pf04b_confirmIsNotAComplaint() throws Exception {
        as(emp, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CONFIRM\"}")).andExpect(status().isCreated());
        entityManager.flush();
        UUID confirmId = jdbc.queryForObject("select id from payslip_feedback limit 1", UUID.class);

        as(hrc, get(BASE + "/complaints/" + confirmId)).andExpect(status().isNotFound());
        as(hrc, post(BASE + "/complaints/" + confirmId + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"REJECTED\",\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void pf05_closeNeedsDeadlineAndNoOpenComplaints() throws Exception {
        UUID id = dispute(emp);

        as(hrc, post(BASE + "/periods/2026-10/close")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_CLOSE_BLOCKED"));
        setStatus(MONTH, "PUBLISHED", LocalDate.now().minusDays(1));
        as(hrc, post(BASE + "/periods/2026-10/close")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_CLOSE_BLOCKED"));
        as(emp, post(BASE + "/periods/2026-10/close")).andExpect(status().isForbidden());
        as(hrA, post(BASE + "/periods/2026-10/close")).andExpect(status().isForbidden());

        as(hrc, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"REJECTED\",\"reason\":\"" + REASON + "\"}")).andExpect(status().isOk());
        // other chưa từng phản hồi: không chặn đóng kỳ.
        as(hrc, post(BASE + "/periods/2026-10/close")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    void pf06_resolveAuditHasNoAmounts() throws Exception {
        UUID id = dispute(emp);
        as(hrc, post(BASE + "/complaints/" + id + "/resolve").contentType(MediaType.APPLICATION_JSON)
                .content(accept("2026-11", 7654321))).andExpect(status().isOk());
        entityManager.flush();

        List<String> meta = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_COMPLAINT_RESOLVED'", String.class);
        assertThat(meta).hasSize(1).allSatisfy(m -> assertThat(m).doesNotContain("7654321"));
    }

    // ===== hỗ trợ =====

    private static String accept(String targetMonth, long amount) {
        return "{\"decision\":\"ACCEPTED\",\"reason\":\"" + REASON + "\",\"adjustAmount\":" + amount
                + ",\"targetMonth\":\"" + targetMonth + "\"}";
    }

    // Nhân viên gửi thắc mắc, trả id thắc mắc (lấy qua danh sách của HR).
    private UUID dispute(User user) throws Exception {
        as(user, post(BASE + "/me/payslips/2026-10/feedback").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"DISPUTE\",\"note\":\"" + NOTE + "\"}")).andExpect(status().isCreated());
        String body = as(hrc, get(BASE + "/complaints").param("month", "2026-10").param("status", "OPEN"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (tools.jackson.databind.JsonNode row : json.readTree(body).get("data").get("content")) {
            if (row.get("employeeId").asString().equals(user.getEmployeeId().toString())) {
                return UUID.fromString(row.get("id").asString());
            }
        }
        throw new AssertionError("complaint not listed");
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private void period(YearMonth month, String state, LocalDate deadline) {
        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'OPEN', now(), ?)
                """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), hrc.getId());
        setStatus(month, state, deadline);
    }

    // Đặt trạng thái kỳ kèm các cột mà ràng buộc của bảng đòi theo trạng thái.
    private void setStatus(YearMonth month, String state, LocalDate deadline) {
        boolean calculated = !state.equals("OPEN") && !state.equals("LOCKED");
        boolean approved = List.of("APPROVED", "PUBLISHED", "CLOSED").contains(state);
        boolean published = List.of("PUBLISHED", "CLOSED").contains(state);
        String user = hrc.getId().toString();
        jdbc.update("""
                update payroll_periods set status = ?,
                    calculated_at = case when ? then now() end, calculated_by = case when ? then cast(? as uuid) end,
                    approved_at = case when ? then now() end, approved_by = case when ? then cast(? as uuid) end,
                    published_at = case when ? then now() end, published_by = case when ? then cast(? as uuid) end,
                    complaint_deadline = ?,
                    closed_at = case when ? = 'CLOSED' then now() end,
                    closed_by = case when ? = 'CLOSED' then cast(? as uuid) end
                where period_month = ?
                """, state, calculated, calculated, user, approved, approved, user, published, published, user,
                deadline, state, state, user, month.atDay(1));
        entityManager.clear();
    }

    private void payslip(UUID employeeId) {
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                MONTH.atDay(1));
        UUID slip = jdbc.queryForObject("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net,
                    calculated_at) values (?, ?, ?, 22, 22, 20000000, 18000000, now()) returning id
                """, UUID.class, periodId, employeeId, office);
        jdbc.update("""
                insert into payslip_lines (payslip_id, line_code, line_group, name, amount, sort_order)
                values (?, 'BASIC', 'INCOME_A', 'Luong co ban', 20000000, 1),
                       (?, 'SI_EMP', 'DEDUCTION', 'BHXH', 2000000, 2)
                """, slip, slip);
    }
}
