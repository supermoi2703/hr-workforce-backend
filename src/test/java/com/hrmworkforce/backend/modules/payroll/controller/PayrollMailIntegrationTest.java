package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.modules.payroll.service.PayslipMailSender;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ đặc tả lương (thiết kế giao diện M-L8, quyết định "mail chỉ thông báo kèm link, không có số tiền").
  ML-01 kỳ CALCULATED, APPROVED, CLOSED: gửi, gửi lại, xem trước 409 PERIOD_NOT_PUBLISHED (chỉ PUBLISHED được gửi)
  ML-02 kỳ PUBLISHED, ALL: 202, đủ dòng log, mail đúng người, nội dung không có Net/Gross, có link và hạn
  ML-03 một người lỗi: FAILED (mã lỗi ngắn), người khác SENT
  ML-04 ALL lần hai không gửi lại người SENT; IDS chỉ lấy người có phiếu
  ML-05 retry chỉ gửi dòng FAILED
  ML-06 nhân viên không có email: FAILED NO_EMAIL, không gọi MailService
  ML-07 EMPLOYEE, MANAGER, ADMIN, HR văn phòng gọi gửi, gửi lại, xem trạng thái: 403
  ML-08 trạng thái: trang, email đã che, đếm theo trạng thái
  ML-09 audit không chứa số tiền và không chứa lời nhắn
  ML-10 lời nhắn đầu mail: chèn vào nội dung, HTML bị escape, quá 300 ký tự 400, cắt khoảng trắng
  ML-11 xem trước: có tên mẫu, lời nhắn, không có số tiền, không tạo dòng log, không gửi; EMPLOYEE, HR văn phòng 403
 Giả định: test chạy trong giao dịch (rollback) nên bộ nghe AFTER_COMMIT không bắn; sau mỗi POST test gọi thẳng
 PayslipMailSender.sendPending (phần việc mà bộ nghe sẽ làm sau commit). Phần nối sự kiện sang bộ nghe không có test riêng.
 */
@Transactional
class PayrollMailIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final String BASE = "/api/payroll/periods/2026-10";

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
    private PayslipMailSender sender;
    @Autowired
    private org.thymeleaf.spring6.SpringTemplateEngine templateEngine;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager entityManager;

    private String tag;
    private UUID office;
    private UUID periodId;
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
        emp = people.person("ml.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        other = people.person("ml.other." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        outsider = people.person("ml.out." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        mgr = people.person("ml.mgr." + tag + "@test.com", RoleCodes.MANAGER, office);
        admin = people.person("ml.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("ml.hr." + tag + "@test.com", RoleCodes.HR, office);
        hrc = people.person("ml.hrc." + tag + "@test.com", RoleCodes.HR, office);
        hrc.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        hrc = userRepository.saveAndFlush(hrc);
        periodId = period(MONTH, "PUBLISHED", LocalDate.now().plusDays(3));
        payslip(emp.getEmployeeId());
        payslip(other.getEmployeeId());
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void ml01_onlyPublishedOrClosedPeriods() throws Exception {
        for (String state : List.of("CALCULATED", "APPROVED", "CLOSED")) {
            setStatus(MONTH, state, state.equals("CLOSED") ? LocalDate.now().minusDays(1) : null);
            as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON).content("{\"scope\":\"ALL\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PERIOD_NOT_PUBLISHED"));
            as(hrc, post(BASE + "/mail/retry")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PERIOD_NOT_PUBLISHED"));
            as(hrc, get(BASE + "/mail/preview")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PERIOD_NOT_PUBLISHED"));
        }
        as(hrc, post("/api/payroll/periods/2026-01/mail").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"ALL\"}")).andExpect(status().isNotFound());
        assertThat(logRows()).isEmpty();
        verify(mailService, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("W10-05 payslip email contains its protected link and omits amounts")
    void ml02_publishedSendsToEveryoneWithoutAmounts() throws Exception {
        sendAll(hrc).andExpect(status().isAccepted()).andExpect(jsonPath("$.data.queued").value(2));
        assertThat(logRows()).hasSize(2).allSatisfy(r -> assertThat(r.get("status")).isEqualTo("PENDING"));

        sender.sendPending(periodId);

        assertThat(logRows()).hasSize(2).allSatisfy(r -> {
            assertThat(r.get("status")).isEqualTo("SENT");
            assertThat(r.get("attempts")).isEqualTo(1);
            assertThat(r.get("sent_at")).isNotNull();
        });
        verify(mailService, times(1)).send(eq(emp.getEmail()), anyString(), eq("mail/payslip-published"), any(),
                anyString());
        verify(mailService, times(1)).send(eq(other.getEmail()), anyString(), eq("mail/payslip-published"), any(),
                anyString());
        verify(mailService, never()).send(eq(outsider.getEmail()), any(), any(), any(), any());

        String content = Mockito.mockingDetails(mailService).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("send"))
                .flatMap(i -> java.util.Arrays.stream(i.getArguments()).skip(1))
                .map(String::valueOf).collect(Collectors.joining("\n"));
        assertThat(content).contains("10/2026").contains("/payslips")
                .contains(LocalDate.now().plusDays(3).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        assertThat(content).doesNotContain("20000000").doesNotContain("18000000").doesNotContain("20.000.000")
                .doesNotContain("18.000.000");
        // Ở log chỉ có email đã che.
        assertThat(jdbc.queryForList("select masked_email from payslip_mail_logs", String.class))
                .allSatisfy(m -> assertThat(m).contains("***").doesNotContain(tag));
        as(emp, get("/api/payroll/me/payslips/2026-10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslip.employeeId").value(emp.getEmployeeId().toString()));
        as(outsider, get("/api/payroll/me/payslips/2026-10")).andExpect(status().isNotFound());
    }

    @Test
    void ml03_oneFailureDoesNotStopTheBatch() throws Exception {
        doThrow(new MailSendException("smtp down")).when(mailService)
                .send(eq(other.getEmail()), any(), any(), any(), any());
        sendAll(hrc).andExpect(status().isAccepted());

        sender.sendPending(periodId);

        assertThat(statusOf(emp)).isEqualTo("SENT");
        assertThat(statusOf(other)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select last_error from payslip_mail_logs where employee_id = ?", String.class,
                other.getEmployeeId())).isEqualTo("MailSendException");
        as(hrc, get(BASE + "/mail/status")).andExpect(jsonPath("$.data.counts.SENT").value(1))
                .andExpect(jsonPath("$.data.counts.FAILED").value(1))
                .andExpect(jsonPath("$.data.counts.PENDING").value(0));
    }

    @Test
    void ml04_secondSendSkipsSentPeople() throws Exception {
        sendAll(hrc).andExpect(jsonPath("$.data.queued").value(2));
        sender.sendPending(periodId);

        sendAll(hrc).andExpect(status().isAccepted()).andExpect(jsonPath("$.data.queued").value(0));
        sender.sendPending(periodId);
        verify(mailService, times(2)).send(any(), any(), any(), any(), any());

        // IDS: chỉ người có phiếu; người đã chọn rõ thì gửi lại được.
        payslipOutsiderMissing();
        as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"IDS\",\"employeeIds\":[\"" + emp.getEmployeeId() + "\",\""
                        + outsider.getEmployeeId() + "\"]}")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(1));
        sender.sendPending(periodId);
        verify(mailService, times(2)).send(eq(emp.getEmail()), any(), any(), any(), any());
        as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON).content("{\"scope\":\"IDS\"}"))
                .andExpect(status().isBadRequest());
        as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ml05_retryOnlyFailedRows() throws Exception {
        doThrow(new MailSendException("smtp down")).when(mailService)
                .send(eq(other.getEmail()), any(), any(), any(), any());
        sendAll(hrc);
        sender.sendPending(periodId);
        doNothing().when(mailService).send(eq(other.getEmail()), any(), any(), any(), any());

        // Danh sách chỉ có người đã SENT: không có gì để gửi lại.
        as(hrc, post(BASE + "/mail/retry").contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeIds\":[\"" + emp.getEmployeeId() + "\"]}")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(0));
        as(hrc, post(BASE + "/mail/retry")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(1));
        sender.sendPending(periodId);

        assertThat(statusOf(other)).isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select attempts from payslip_mail_logs where employee_id = ?", Integer.class,
                other.getEmployeeId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select attempts from payslip_mail_logs where employee_id = ?", Integer.class,
                emp.getEmployeeId())).isEqualTo(1);
        verify(mailService, times(1)).send(eq(emp.getEmail()), any(), any(), any(), any());
        verify(mailService, times(2)).send(eq(other.getEmail()), any(), any(), any(), any());
    }

    @Test
    void ml06_noEmailIsFailedNoEmail() throws Exception {
        jdbc.update("update employees set work_email = ' ' where id = ?", other.getEmployeeId());
        entityManager.clear();

        sendAll(hrc).andExpect(jsonPath("$.data.queued").value(2));
        sender.sendPending(periodId);

        assertThat(statusOf(other)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select last_error from payslip_mail_logs where employee_id = ?", String.class,
                other.getEmployeeId())).isEqualTo("NO_EMAIL");
        assertThat(statusOf(emp)).isEqualTo("SENT");
        verify(mailService, times(1)).send(any(), any(), any(), any(), any());
    }

    @Test
    void ml07_onlyCompanyHrCanSendAndSeeStatus() throws Exception {
        for (User user : List.of(emp, mgr, admin, hrA)) {
            as(user, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON).content("{\"scope\":\"ALL\"}"))
                    .andExpect(status().isForbidden());
            as(user, post(BASE + "/mail/retry")).andExpect(status().isForbidden());
        }
        for (User user : List.of(emp, mgr, admin)) {
            as(user, get(BASE + "/mail/status")).andExpect(status().isForbidden());
        }
        assertThat(logRows()).isEmpty();
        verify(mailService, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void ml08_statusPageMasksEmail() throws Exception {
        sendAll(hrc);
        sender.sendPending(periodId);

        as(hrc, get(BASE + "/mail/status").param("page", "0").param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows.content.length()").value(1))
                .andExpect(jsonPath("$.data.rows.totalElements").value(2))
                .andExpect(jsonPath("$.data.rows.content[0].status").value("SENT"))
                .andExpect(jsonPath("$.data.rows.content[0].maskedEmail").value(org.hamcrest.Matchers.containsString("***")))
                .andExpect(jsonPath("$.data.rows.content[0].attempts").value(1))
                .andExpect(jsonPath("$.data.rows.content[0].employeeCode").isString())
                .andExpect(jsonPath("$.data.counts.SENT").value(2));
        String body = as(hrc, get(BASE + "/mail/status")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("\"maskedEmail\":\"" + emp.getEmail())
                .doesNotContain("\"maskedEmail\":\"" + other.getEmail());
    }

    @Test
    void ml09_auditHasNoAmounts() throws Exception {
        sendAll(hrc).andExpect(status().isAccepted());
        entityManager.flush();

        List<String> meta = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_MAIL_QUEUED'", String.class);
        assertThat(meta).hasSize(1).allSatisfy(m -> assertThat(m).contains("2026-10").contains("\"queued\"")
                .doesNotContain("20000000").doesNotContain("18000000").doesNotContain(emp.getEmail())
                .doesNotContain("Loi nhan rieng"));
    }

    @Test
    void ml10_introIsInsertedAndEscaped() throws Exception {
        as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"IDS\",\"employeeIds\":[\"" + emp.getEmployeeId()
                        + "\"],\"intro\":\"  Loi nhan rieng <b>x</b>  \"}")).andExpect(status().isAccepted());
        entityManager.flush();
        sender.sendPending(periodId, "Loi nhan rieng <b>x</b>");

        org.mockito.ArgumentCaptor<Map<String, Object>> vars = org.mockito.ArgumentCaptor.forClass(Map.class);
        org.mockito.ArgumentCaptor<String> plain = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(mailService).send(eq(emp.getEmail()), anyString(), eq("mail/payslip-published"), vars.capture(),
                plain.capture());
        assertThat(plain.getValue()).contains("Loi nhan rieng <b>x</b>");
        assertThat(vars.getValue().get("intro")).isEqualTo("Loi nhan rieng <b>x</b>");
        // Template: chữ trong th:text bị escape, không thành thẻ HTML.
        String html = templateEngine.process("mail/payslip-published",
                new org.thymeleaf.context.Context(java.util.Locale.ENGLISH, vars.getValue()));
        assertThat(html).contains("Loi nhan rieng &lt;b&gt;x&lt;/b&gt;").doesNotContain("<b>x</b>");

        // Quá 300 ký tự: 400, không xếp hàng; đúng 300 (sau khi cắt khoảng trắng) thì được.
        as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"ALL\",\"intro\":\"" + "a".repeat(301) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        as(hrc, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"ALL\",\"intro\":\" " + "a".repeat(300) + " \"}"))
                .andExpect(status().isAccepted());
    }

    @Test
    void ml11_previewSendsNothingAndHasNoAmounts() throws Exception {
        String body = as(hrc, get(BASE + "/mail/preview").param("intro", "  Loi nhan rieng  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subject").value(org.hamcrest.Matchers.containsString("10/2026")))
                .andExpect(jsonPath("$.data.body").value(org.hamcrest.Matchers.containsString("Nguyễn Văn A")))
                .andExpect(jsonPath("$.data.body").value(org.hamcrest.Matchers.containsString("Loi nhan rieng")))
                .andExpect(jsonPath("$.data.body").value(org.hamcrest.Matchers.containsString("/payslips")))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("20000000").doesNotContain("18000000");
        as(hrc, get(BASE + "/mail/preview").param("intro", "a".repeat(301))).andExpect(status().isBadRequest());
        as(emp, get(BASE + "/mail/preview")).andExpect(status().isForbidden());
        as(hrA, get(BASE + "/mail/preview")).andExpect(status().isForbidden());

        assertThat(logRows()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'PAYROLL_MAIL_QUEUED'",
                Integer.class)).isZero();
        verify(mailService, never()).send(any(), any(), any(), any(), any());
    }

    // ===== hỗ trợ =====

    private ResultActions sendAll(User user) throws Exception {
        return as(user, post(BASE + "/mail").contentType(MediaType.APPLICATION_JSON).content("{\"scope\":\"ALL\"}"));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private List<Map<String, Object>> logRows() {
        entityManager.flush();
        return jdbc.queryForList("select * from payslip_mail_logs where period_id = ?", periodId);
    }

    private String statusOf(User user) {
        entityManager.flush();
        return jdbc.queryForObject("select status from payslip_mail_logs where employee_id = ?", String.class,
                user.getEmployeeId());
    }

    // outsider không có phiếu trong kỳ (đã không tạo ở setUp); hàm này chỉ ghi rõ ý của ca.
    private void payslipOutsiderMissing() {
        assertThat(jdbc.queryForObject("select count(*) from payslips where employee_id = ?", Integer.class,
                outsider.getEmployeeId())).isZero();
    }

    private UUID period(YearMonth month, String state, LocalDate deadline) {
        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'OPEN', now(), ?)
                """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), hrc.getId());
        setStatus(month, state, deadline);
        return jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                month.atDay(1));
    }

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
        jdbc.update("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net,
                    calculated_at) values (?, ?, ?, 22, 22, 20000000, 18000000, now())
                """, periodId, employeeId, office);
    }
}
