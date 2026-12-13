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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Nhân viên xác nhận / thắc mắc bảng công tháng trước khi chốt. Viết từ docs/06 B5 bước 3 và TS-44, TS-46: sau khi tính
 lại, nhân viên xác nhận hoặc thắc mắc; HR xử lý; thắc mắc không chặn chốt; chốt rồi thì không trả lời được nữa.
 Kỳ thử là tháng trước. HN: An, Cúc (nhân viên), Chi (HR); ĐN: Dũng (HR), Em; Lan là HR + HR_COMPANY.
 */
@Transactional
class TimesheetConfirmationIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final YearMonth YM = YearMonth.now(ZONE).minusMonths(1);
    private static final String MONTH = YM.toString();
    private static final String MINE = "/api/timesheet-days/periods/" + MONTH + "/my-confirmation";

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
    private JdbcTemplate jdbc;

    private User an;
    private User cuc;
    private User chi;
    private User dung;
    private User em;
    private User lan;
    private LocalDate t1;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID hn = org.office("H" + tag.toUpperCase());
        UUID dn = org.office("D" + tag.toUpperCase());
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
        assertThat(service.summary(MONTH).changed()).isEqualTo(1);
    }

    // ===== HR xử lý =====

    @Test
    void hrSeesCountsAndDisputesOfOwnOfficeOnly() {
        answer(an, ConfirmationKind.CONFIRM, null);
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        answer(em, ConfirmationKind.DISPUTE, "Sai giờ ra");

        people.login(chi);
        ConfirmationSummary hn = service.summary(MONTH);
        assertThat(hn.employees()).isEqualTo(4);
        assertThat(hn.confirmed()).isEqualTo(1);
        assertThat(hn.disputed()).isEqualTo(1);
        assertThat(hn.openDisputes()).isEqualTo(1);
        assertThat(hn.disputes()).extracting(Dispute::employeeId).containsExactly(cuc.getEmployeeId());
        assertThat(hn.disputes().getFirst().note()).isEqualTo("Thiếu công ngày 10");

        people.login(lan);
        assertThat(service.summary(MONTH).disputes()).extracting(Dispute::employeeId)
                .contains(cuc.getEmployeeId(), em.getEmployeeId());
    }

    @Test
    void hrHandlesADisputeOnceAndTheEmployeeSeesTheReply() {
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        UUID id = disputeId(cuc);
        people.login(chi);

        assertError(() -> service.handle(id, " "), ErrorCode.REASON_REQUIRED);
        service.handle(id, "Đã bù công ngày 10");

        ConfirmationSummary summary = service.summary(MONTH);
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
    void openDisputeDoesNotBlockLocking() {
        answer(cuc, ConfirmationKind.DISPUTE, "Thiếu công ngày 10");
        people.login(lan);

        assertThat(periodService.lock(MONTH).status()).isEqualTo(PeriodStatus.LOCKED);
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
