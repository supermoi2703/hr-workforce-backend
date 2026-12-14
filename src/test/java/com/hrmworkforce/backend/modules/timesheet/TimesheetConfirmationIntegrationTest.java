package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.ConfirmationSummary;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.Dispute;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.MyConfirmationResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.RespondRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.ConfirmationKind;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetConfirmationService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodGuard;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Nhân viên xác nhận / thắc mắc bảng công tháng trước khi chốt. Viết từ docs/06 B5 bước 3 và TS-44, TS-46: sau khi tính
 lại, nhân viên xác nhận hoặc thắc mắc; HR xử lý; thắc mắc chưa trả lời chặn chốt văn phòng.
 Kỳ thử là tháng trước. HN: An, Cúc (nhân viên), Chi (HR); ĐN: Dũng (HR), Em; Lan là HR + HR_COMPANY.
 */
@Transactional
class TimesheetConfirmationIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final YearMonth YM = YearMonth.now(ZONE).minusMonths(1);
    private static final String MONTH = YM.toString();
    private static final String MINE = "/api/timesheet-days/periods/" + MONTH + "/my-confirmation";
    private static final String SUMMARY = "/api/timesheet-days/periods/" + MONTH + "/confirmations";

    @Autowired
    private TimesheetConfirmationService service;
    @Autowired
    private TimesheetPeriodService periodService;
    @Autowired
    private TimesheetPeriodGuard periodGuard;
    @Autowired
    private TimesheetService timesheetService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private OrgTestData org;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TimesheetOfficeClosingService officeClosings;
    @Autowired
    private JdbcTemplate jdbc;

    private User an;
    private User cuc;
    private User chi;
    private User dung;
    private User em;
    private User lan;
    private UUID hn;
    private UUID dn;
    private UUID officeWithoutHr;
    private boolean fixturesCommitted;
    private boolean periodExisted;
    private LocalDate t1;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        hn = org.office("H" + tag.toUpperCase());
        dn = org.office("D" + tag.toUpperCase());
        an = people.person("tc.an." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        cuc = people.person("tc.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        chi = people.person("tc.chi." + tag + "@test.com", RoleCodes.HR, hn);
        dung = people.person("tc.dung." + tag + "@test.com", RoleCodes.HR, dn);
        em = people.person("tc.em." + tag + "@test.com", RoleCodes.EMPLOYEE, dn);
        lan = people.person("tc.lan." + tag + "@test.com", RoleCodes.HR, hn);
        lan.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        lan = userRepository.saveAndFlush(lan);
        t1 = YM.atDay(8).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY));
    }

    @AfterEach
    void logout() {
        people.logout();
        if (fixturesCommitted) {
            cleanUpCommittedFixtures();
        }
    }

    // ===== nhân viên trả lời =====

    @Test
    void employeeConfirmsTheTimesheetOfAnEndedOpenMonth() {
        fullDay(an, t1);
        people.login(an);

        MyConfirmationResponse before = service.mine(MONTH);
        assertThat(before.canRespond()).isTrue();
        assertThat(before.confirmation()).isNull();

        MyConfirmationResponse after = service.respond(MONTH, new RespondRequest(ConfirmationKind.CONFIRM, null));

        assertThat(after.status()).isEqualTo(PeriodStatus.OPEN);
        assertThat(after.confirmation().kind()).isEqualTo(ConfirmationKind.CONFIRM);
        assertThat(after.confirmation().respondedPaidUnits()).isEqualByComparingTo(after.paidUnits());
        assertThat(after.changed()).isFalse();
    }

    @Test
    void disputeNeedsAReason() {
        people.login(an);

        assertError(() -> service.respond(MONTH, new RespondRequest(ConfirmationKind.DISPUTE, null)),
                ErrorCode.REASON_REQUIRED);
        assertError(() -> service.respond(MONTH, new RespondRequest(ConfirmationKind.DISPUTE, "   ")),
                ErrorCode.REASON_REQUIRED);
        assertThat(service.mine(MONTH).confirmation()).isNull();
    }

    @Test
    void theLatestAnswerReplacesTheEarlierOne() {
        people.login(an);
        service.respond(MONTH, new RespondRequest(ConfirmationKind.DISPUTE, "Thiếu công ngày 10"));
        UUID id = disputeId(an);
        people.login(chi);
        service.handle(id, "Đã bù công");
        people.login(an);

        MyConfirmationResponse r = service.respond(MONTH, new RespondRequest(ConfirmationKind.CONFIRM, null));

        assertThat(r.confirmation().kind()).isEqualTo(ConfirmationKind.CONFIRM);
        assertThat(r.confirmation().note()).isNull();
        assertThat(r.confirmation().handledAt()).isNull();
        assertThat(jdbc.queryForObject("select count(*) from timesheet_confirmations where employee_id = ?",
                Integer.class, an.getEmployeeId())).isEqualTo(1);
    }

    @Test
    void currentMonthCannotBeAnsweredYet() {
        people.login(an);
        String current = YearMonth.now(ZONE).toString();

        assertThat(service.mine(current).canRespond()).isFalse();
        assertError(() -> service.respond(current, new RespondRequest(ConfirmationKind.CONFIRM, null)),
                ErrorCode.PERIOD_NOT_ENDED);
    }

    @Test
    void lockedMonthKeepsTheAnswerButRefusesANewOne() {
        people.login(an);
        service.respond(MONTH, new RespondRequest(ConfirmationKind.CONFIRM, null));
        lockDirectly();

        MyConfirmationResponse r = service.mine(MONTH);
        assertThat(r.status()).isEqualTo(PeriodStatus.LOCKED);
        assertThat(r.canRespond()).isFalse();
        assertThat(r.confirmation().kind()).isEqualTo(ConfirmationKind.CONFIRM);
        assertError(() -> service.respond(MONTH, new RespondRequest(ConfirmationKind.DISPUTE, "Sai công")),
                ErrorCode.PERIOD_LOCKED);
    }

    @Test
    void someoneHiredAfterTheMonthHasNothingToConfirm() {
        jdbc.update("update employees set hire_date = ? where id = ?", YM.plusMonths(1).atDay(1), an.getEmployeeId());
        people.login(an);

        assertThat(service.mine(MONTH).canRespond()).isFalse();
        assertError(() -> service.respond(MONTH, new RespondRequest(ConfirmationKind.CONFIRM, null)),
                ErrorCode.INVALID_PERIOD);
    }

    @Test
    void unitsChangedAfterConfirmingAreFlagged() {
        people.login(an);
        service.respond(MONTH, new RespondRequest(ConfirmationKind.CONFIRM, null));
        assertThat(service.mine(MONTH).changed()).isFalse();

        fullDay(an, t1);

        assertThat(service.mine(MONTH).changed()).isTrue();
        people.login(chi);
        assertThat(service.summary(MONTH, null).changed()).isEqualTo(1);
    }

    // ===== HR xử lý =====

    @Test
    @DisplayName("P2-1 HR công ty thấy tên và đủ số thắc mắc của hai văn phòng dù danh sách bị giới hạn")
    void companyHrSeesOfficeCountsBeyondTheDisputeLimit() throws Exception {
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        answer(em, ConfirmationKind.DISPUTE, "Sai giờ ra");
        people.login(chi);
        service.handle(disputeId(cuc), "Đã xem");
        jdbc.update("""
                with new_employees as (
                    insert into employees (full_name, work_email, office_id, department_id, position_id,
                                           level, employment_type, status, hire_date)
                    select 'P2 employee', 'p2-bulk-' || n || '@test.com', office_id, department_id, position_id,
                           level, employment_type, status, hire_date
                    from employees cross join generate_series(1, 200) n where id = ?
                    returning id
                )
                insert into timesheet_confirmations (employee_id, period_month, kind, note, paid_units)
                select id, ?, 'DISPUTE', 'Sai công', 0 from new_employees
                """, cuc.getEmployeeId(), YM.atDay(1));

        mockMvc.perform(get(SUMMARY).header("Authorization", tokens.bearer(lan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.disputed").value(202))
                .andExpect(jsonPath("$.data.openDisputes").value(201))
                .andExpect(jsonPath("$.data.disputes.length()").value(200))
                .andExpect(jsonPath("$.data.offices.length()").value(2))
                .andExpect(jsonPath("$.data.offices[0].officeId").value(dn.toString()))
                .andExpect(jsonPath("$.data.offices[0].officeName").value(officeName(dn)))
                .andExpect(jsonPath("$.data.offices[0].disputed").value(1))
                .andExpect(jsonPath("$.data.offices[0].openDisputes").value(1))
                .andExpect(jsonPath("$.data.offices[1].officeId").value(hn.toString()))
                .andExpect(jsonPath("$.data.offices[1].officeName").value(officeName(hn)))
                .andExpect(jsonPath("$.data.offices[1].disputed").value(201))
                .andExpect(jsonPath("$.data.offices[1].openDisputes").value(200));
        mockMvc.perform(get(SUMMARY).param("officeId", dn.toString()).header("Authorization", tokens.bearer(lan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.disputes[0].officeId").value(dn.toString()))
                .andExpect(jsonPath("$.data.disputes[0].officeName").value(officeName(dn)));
    }

    @Test
    @DisplayName("P2-2 Bộ lọc văn phòng chỉ thu hẹp danh sách, giữ nguyên toàn bộ số đếm")
    void filterByOfficeLeavesAllCountsUnchanged() throws Exception {
        answer(an, ConfirmationKind.CONFIRM, null);
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công");
        answer(em, ConfirmationKind.DISPUTE, "Sai giờ ra");
        people.login(lan);
        ConfirmationSummary all = service.summary(MONTH, null);
        ConfirmationSummary filtered = service.summary(MONTH, dn);

        assertThat(filtered).usingRecursiveComparison().ignoringFields("disputes").isEqualTo(all);
        assertThat(filtered.disputes()).extracting(Dispute::employeeId).containsExactly(em.getEmployeeId());
        mockMvc.perform(get(SUMMARY).param("officeId", dn.toString()).header("Authorization", tokens.bearer(lan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.disputes.length()").value(1))
                .andExpect(jsonPath("$.data.disputes[0].employeeId").value(em.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.disputed").value(2))
                .andExpect(jsonPath("$.data.offices.length()").value(2));
    }

    @Test
    @DisplayName("P2-3 HR văn phòng chỉ thấy số liệu văn phòng mình, lọc văn phòng khác trả danh sách rỗng")
    void hrSeesCountsAndDisputesOfOwnOfficeOnly() throws Exception {
        answer(an, ConfirmationKind.CONFIRM, null);
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        answer(em, ConfirmationKind.DISPUTE, "Sai giờ ra");

        people.login(chi);
        ConfirmationSummary summary = service.summary(MONTH, null);
        assertThat(summary.employees()).isEqualTo(4);
        assertThat(summary.confirmed()).isEqualTo(1);
        assertThat(summary.disputed()).isEqualTo(1);
        assertThat(summary.openDisputes()).isEqualTo(1);
        assertThat(summary.disputes()).extracting(Dispute::employeeId).containsExactly(cuc.getEmployeeId());
        assertThat(summary.disputes().getFirst().note()).isEqualTo("Thiếu công ngày 10");
        mockMvc.perform(get(SUMMARY).param("officeId", dn.toString()).header("Authorization", tokens.bearer(chi)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.disputes").isEmpty())
                .andExpect(jsonPath("$.data.disputed").value(1))
                .andExpect(jsonPath("$.data.openDisputes").value(1))
                .andExpect(jsonPath("$.data.offices.length()").value(1))
                .andExpect(jsonPath("$.data.offices[0].officeId").value(hn.toString()))
                .andExpect(jsonPath("$.data.offices[0].disputed").value(1))
                .andExpect(jsonPath("$.data.offices[0].openDisputes").value(1));
    }

    @Test
    void hrHandlesADisputeOnceAndTheEmployeeSeesTheReply() {
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        UUID id = disputeId(cuc);
        people.login(chi);

        assertError(() -> service.handle(id, " "), ErrorCode.REASON_REQUIRED);
        service.handle(id, "Đã bù công ngày 10");

        ConfirmationSummary summary = service.summary(MONTH, null);
        assertThat(summary.disputed()).isEqualTo(1);
        assertThat(summary.openDisputes()).isZero();
        assertError(() -> service.handle(id, "Lần hai"), ErrorCode.TIMESHEET_DISPUTE_HANDLED);
        people.login(cuc);
        assertThat(service.mine(MONTH).confirmation().handledNote()).isEqualTo("Đã bù công ngày 10");
    }

    @Test
    void hrCannotHandleOwnDisputeOrAnotherOffice() {
        answer(chi, ConfirmationKind.DISPUTE, "Công của tôi sai");
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công");

        people.login(chi);
        assertError(() -> service.handle(disputeId(chi), "Tự xử lý"), ErrorCode.SELF_ADJUST_FORBIDDEN);
        people.login(dung);
        assertError(() -> service.handle(disputeId(cuc), "Khác văn phòng"), ErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> service.handle(UUID.randomUUID(), "Không có"), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void answeredDisputeAllowsLocking() {
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        people.login(lan);

        assertError(() -> TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH), ErrorCode.OFFICE_CLOSE_BLOCKED);
        service.handle(disputeId(cuc), "Đã đối chiếu công ngày 10");
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH);
        assertThat(periodService.lock(MONTH).status()).isEqualTo(PeriodStatus.LOCKED);
    }

    // ===== thông báo sau commit =====

    @Test
    @DisplayName("P2-4 Chỉ HR cùng văn phòng nhận thắc mắc, trừ người gửi. Xác nhận không gửi thông báo")
    void sendingNotifiesOnlyOtherLocalHrAndConfirmNotifiesNobody() {
        an.addRole(roleRepository.findByCode(RoleCodes.HR).orElseThrow());
        an = userRepository.saveAndFlush(an);
        jdbc.update("update employees set office_id = ? where id = ?", dn, lan.getEmployeeId());
        commitNotificationFixtures();

        answer(an, ConfirmationKind.DISPUTE, "Thiếu công");
        assertThat(disputeNotifications(chi)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("type", "TIMESHEET_DISPUTE_SENT")
                .containsEntry("employee_name", employeeName(an))
                .containsEntry("month", MONTH)
                .containsEntry("link", "/timesheets/periods?month=" + MONTH));
        assertThat(disputeNotifications(dung)).isEmpty();
        assertThat(disputeNotifications(lan)).isEmpty();
        assertThat(disputeNotifications(an)).isEmpty();

        answer(cuc, ConfirmationKind.CONFIRM, null);
        assertThat(jdbc.queryForObject("select count(*) from notifications where dedup_key like ?", Long.class,
                "timesheet-dispute-%:" + disputeId(cuc) + ":%")).isZero();
        assertThat(disputeNotifications(chi)).hasSize(1);
        assertThat(disputeNotifications(cuc)).isEmpty();
        assertThat(disputeNotifications(lan)).isEmpty();
    }

    @Test
    @DisplayName("P2-5 Văn phòng không có HR thì thông báo chuyển đến HR công ty")
    void sendingFallsBackToCompanyHrWhenNoLocalHrExists() {
        officeWithoutHr = org.office("P2" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        jdbc.update("update employees set office_id = ? where id = ?", officeWithoutHr, an.getEmployeeId());
        commitNotificationFixtures();

        answer(an, ConfirmationKind.DISPUTE, "Sai giờ ra");

        assertThat(disputeNotifications(lan)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("type", "TIMESHEET_DISPUTE_SENT")
                .containsEntry("employee_name", employeeName(an))
                .containsEntry("month", MONTH));
        assertThat(disputeNotifications(chi)).isEmpty();
        assertThat(disputeNotifications(dung)).isEmpty();
        assertThat(disputeNotifications(an)).isEmpty();
    }

    @Test
    @DisplayName("P2-6 HR trả lời thì nhân viên nhận thông báo. Gửi lại thắc mắc thì HR nhận thêm")
    void handlingNotifiesEmployeeAndResendingNotifiesHrAgain() throws Exception {
        commitNotificationFixtures();
        answer(em, ConfirmationKind.DISPUTE, "Sai giờ ra");
        UUID id = disputeId(em);
        assertThat(disputeNotifications(dung)).hasSize(1);

        people.login(dung);
        service.handle(id, "Đã kiểm tra");
        assertThat(disputeNotifications(em)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("type", "TIMESHEET_DISPUTE_HANDLED")
                .containsEntry("month", MONTH)
                .containsEntry("link", "/timesheets?month=" + MONTH));
        mockMvc.perform(get(SUMMARY).header("Authorization", tokens.bearer(dung)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.offices[0].openDisputes").value(0));

        answer(em, ConfirmationKind.DISPUTE, "Vẫn còn thiếu công");
        assertThat(disputeId(em)).isEqualTo(id);
        assertThat(disputeNotifications(dung)).hasSize(2)
                .allSatisfy(row -> assertThat(row).containsEntry("type", "TIMESHEET_DISPUTE_SENT"))
                .extracting(row -> row.get("dedup_key")).doesNotHaveDuplicates();
        people.login(dung);
        service.handle(id, "Đã bổ sung công");
        assertThat(disputeNotifications(em)).hasSize(2)
                .allSatisfy(row -> assertThat(row).containsEntry("type", "TIMESHEET_DISPUTE_HANDLED"))
                .extracting(row -> row.get("dedup_key")).doesNotHaveDuplicates();
    }

    // ===== quyền qua HTTP =====

    @Test
    void endpointsFollowPermissions() throws Exception {
        mockMvc.perform(get(MINE)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(MINE).header("Authorization", tokens.bearer(an)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"DISPUTE\",\"note\":\"Thiếu công\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.confirmation.kind").value("DISPUTE"));
        mockMvc.perform(post(MINE).header("Authorization", tokens.bearer(an)).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());

        String list = "/api/timesheet-days/periods/" + MONTH + "/confirmations";
        String handle = "/api/timesheet-days/confirmations/" + disputeId(an) + "/handle";
        mockMvc.perform(get(list).header("Authorization", tokens.bearer(an))).andExpect(status().isForbidden());
        mockMvc.perform(post(handle).header("Authorization", tokens.bearer(an))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(list).header("Authorization", tokens.bearer(chi)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.openDisputes").value(1));
        mockMvc.perform(post(handle).header("Authorization", tokens.bearer(chi))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Đã xem\"}"))
                .andExpect(status().isOk());
    }

    // ===== hỗ trợ =====

    private void answer(User user, ConfirmationKind kind, String note) {
        people.login(user);
        service.respond(MONTH, new RespondRequest(kind, note));
    }

    private String officeName(UUID officeId) {
        return jdbc.queryForObject("select name from offices where id = ?", String.class, officeId);
    }

    private String employeeName(User user) {
        return jdbc.queryForObject("select full_name from employees where id = ?", String.class, user.getEmployeeId());
    }

    private List<Map<String, Object>> disputeNotifications(User recipient) {
        return jdbc.queryForList("""
                select type, link, dedup_key, params->>'month' as month, params->>'employeeName' as employee_name
                from notifications where recipient_user_id = ?
                  and type in ('TIMESHEET_DISPUTE_SENT', 'TIMESHEET_DISPUTE_HANDLED')
                """, recipient.getId());
    }

    private void commitNotificationFixtures() {
        periodExisted = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from timesheet_periods where period_month = ?)", Boolean.class, YM.atDay(1)));
        TestTransaction.flagForCommit();
        TestTransaction.end();
        fixturesCommitted = true;
    }

    private void cleanUpCommittedFixtures() {
        TestTransaction.start();
        List<User> fixtures = List.of(an, cuc, chi, dung, em, lan);
        for (User user : fixtures) {
            UUID employeeId = user.getEmployeeId();
            jdbc.update("""
                    delete from notifications n using timesheet_confirmations c
                    where c.employee_id = ? and n.dedup_key like 'timesheet-dispute-%:' || c.id || ':%'
                    """, employeeId);
            jdbc.update("delete from timesheet_confirmations where employee_id = ?", employeeId);
            jdbc.update("delete from timesheet_days where employee_id = ?", employeeId);
        }
        for (User user : fixtures) {
            UUID employeeId = user.getEmployeeId();
            Map<String, Object> orgUnits = jdbc.queryForMap(
                    "select department_id, position_id from employees where id = ?", employeeId);
            jdbc.update("delete from users where id = ?", user.getId());
            jdbc.update("delete from employees where id = ?", employeeId);
            jdbc.update("delete from departments where id = ?", orgUnits.get("department_id"));
            jdbc.update("delete from positions where id = ?", orgUnits.get("position_id"));
        }
        jdbc.update("delete from offices where id in (?, ?, ?)", hn, dn, officeWithoutHr);
        if (!periodExisted) {
            jdbc.update("delete from timesheet_periods where period_month = ?", YM.atDay(1));
        }
        TestTransaction.flagForCommit();
        TestTransaction.end();
    }

    private UUID disputeId(User user) {
        return jdbc.queryForObject("select id from timesheet_confirmations where employee_id = ?", UUID.class,
                user.getEmployeeId());
    }

    private void fullDay(User user, LocalDate day) {
        UUID office = jdbc.queryForObject("select office_id from employees where id = ?", UUID.class,
                user.getEmployeeId());
        for (String time : new String[]{"08:30", "17:30"}) {
            jdbc.update("""
                    insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                    values (?, ?, ?, ?, 'KIOSK')""", user.getEmployeeId(), office, day,
                    Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()));
        }
        timesheetService.recompute(user.getEmployeeId(), day);
    }

    private void lockDirectly() {
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                on conflict (period_month) do update set status = 'LOCKED', locked_at = now(), locked_by = ?
                """, YM.atDay(1), YM.atDay(1), YM.atEndOfMonth(), lan.getId(), lan.getId());
        periodGuard.forget(YM.atDay(1));
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
}
