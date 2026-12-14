package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.AssignRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimRequest;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeService;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.SubmitRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.RespondRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeClosingRow;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeRef;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeStatus;
import com.hrmworkforce.backend.modules.timesheet.enums.ConfirmationKind;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceExplanationService;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceIncidentService;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetAdjustmentService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetConfirmationService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "timesheet.office.closing.test.isolated=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class TimesheetOfficeClosingIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2025, 7);
    private static final LocalDate DAY = MONTH.atDay(7);
    private static final LocalDate START = MONTH.atDay(1);
    private static final LocalDate END = MONTH.atEndOfMonth();
    private static final String MONTH_KEY = MONTH.toString();
    private static final String OFFICES = "/api/timesheet-days/periods/" + MONTH + "/offices";

    @Autowired private TimesheetOfficeClosingService closing;
    @Autowired private TimesheetPeriodService periods;
    @Autowired private TimesheetService sheets;
    @Autowired private TimesheetAdjustmentService adjustments;
    @Autowired private MissingOutDecisionService decisions;
    @Autowired private AttendanceExplanationService explanations;
    @Autowired private AttendanceIncidentService incidents;
    @Autowired private TimesheetConfirmationService confirmations;
    @Autowired private OvertimeService overtime;
    @Autowired private ApprovalService approvals;
    @Autowired private EmployeeQueryService employees;
    @Autowired private OrgTestData org;
    @Autowired private TestApprovalPeople people;
    @Autowired private TestTokens tokens;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @PersistenceContext private EntityManager entities;

    private UUID hn;
    private UUID dn;
    private User hr;
    private User company;
    private User an;
    private User binh;
    private String tag;

    @BeforeEach
    void setup() {
        tag = UUID.randomUUID().toString().substring(0, 8);
        hn = org.office("HN" + tag.toUpperCase(java.util.Locale.ROOT));
        dn = org.office("DN" + tag.toUpperCase(java.util.Locale.ROOT));
        hr = person("hr", RoleCodes.HR, hn, START);
        company = person("company", "HR_COMPANY", null, START);
        an = person("an", RoleCodes.EMPLOYEE, hn, START);
        binh = person("binh", RoleCodes.EMPLOYEE, dn, START);
        if (entities.isJoinedToTransaction()) {
            entities.clear();
        }
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    @Test
    @DisplayName("H-1 Phạm vi chốt và xem của HR Hà Nội, Đà Nẵng vẫn sửa công được")
    void officeHrCanCloseAndSeeOnlyOwnOffice() throws Exception {
        mockMvc.perform(post(OFFICES + "/" + hn + "/close").header("Authorization", tokens.bearer(an)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(OFFICES + "/" + dn + "/close").header("Authorization", tokens.bearer(hr)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(OFFICES + "/" + hn + "/close").header("Authorization", tokens.bearer(hr)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.closedEmployees").value(2));
        mockMvc.perform(get(OFFICES).header("Authorization", tokens.bearer(hr)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].officeId").value(hn.toString()));
        people.login(company);
        assertThat(adjustments.adjust(adjust(binh)).day().paidUnits()).isEqualByComparingTo("0.5");
        expect(ErrorCode.OFFICE_ALREADY_CLOSED, () -> closing.close(MONTH_KEY, hn));
    }

    private enum Blocker { MISSING_OUT, OVERTIME, DISPUTE }

    @ParameterizedTest
    @EnumSource(Blocker.class)
    @DisplayName("H-2 Từng mục chặn độc lập")
    void eachItemPreventsClosing(Blocker blocker) {
        switch (blocker) {
            case MISSING_OUT -> {
                punch(an, 8);
                sheets.recompute(an.getEmployeeId(), DAY);
            }
            case OVERTIME -> pendingOvertime();
            case DISPUTE -> respond(ConfirmationKind.DISPUTE);
        }
        people.login(hr);
        OfficeClosingRow row = office(hn);
        assertThat(row.missingOut() + row.pendingOvertime() + row.openDisputes()).isEqualTo(1);
        assertThat(row.canClose()).isFalse();
        expect(ErrorCode.OFFICE_CLOSE_BLOCKED, () -> closing.close(MONTH_KEY, hn));
        assertThat(office(hn).closedEmployees()).isZero();
    }

    @Test
    @DisplayName("H-2 Chưa phản hồi chỉ cảnh báo, tháng đang chạy chưa chốt được")
    void responseIsOptionalAndMonthMustEnd() {
        people.login(hr);
        assertThat(office(hn).notResponded()).isEqualTo(2);
        assertThat(closing.close(MONTH_KEY, hn).status()).isEqualTo(OfficeStatus.CLOSED);
        expect(ErrorCode.PERIOD_NOT_ENDED, () -> closing.close(YearMonth.now(ZoneOffset.ofHours(7)).toString(), hn));
    }

    private enum Write {
        ADJUST, DECIDE, DECIDE_BATCH, EXPLAIN, APPROVE_HR, APPROVE_MANAGER, CONFIRM, DISPUTE,
        INCIDENT_CREATE, INCIDENT_CANCEL, OT_CLAIM, OT_ASSIGN, LEAVE, LEAVE_CANCEL, WFH, WFH_CANCEL
    }

    @ParameterizedTest
    @EnumSource(Write.class)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("H-3 Đường ghi bị chặn và giao dịch quay lại")
    void frozenWriteRollsBack(Write write) {
        try {
            Runnable action = action(write);
            people.login(hr);
            closing.close(MONTH_KEY, hn);
            List<String> before = snapshot();
            if (write == Write.DECIDE_BATCH) {
                action.run();
            } else {
                expect(ErrorCode.OFFICE_TIMESHEET_CLOSED, action);
            }
            assertThat(snapshot()).containsExactlyElementsOf(before);
        } finally {
            cleanupCommittedFixtures();
        }
    }

    @Test
    @DisplayName("H-4 Đọc, recompute và recomputeBatch giữ nguyên ngày đã chốt")
    void readsAndRecomputeUseStoredDay() {
        punch(an, 8);
        punch(an, 18);
        people.login(hr);
        closing.close(MONTH_KEY, hn);
        var before = day();
        jdbc.update("delete from attendance_punches where employee_id = ?", an.getEmployeeId());
        sheets.recompute(an.getEmployeeId(), DAY);
        var rows = sheets.recomputeBatch(List.of(employees.findById(an.getEmployeeId()).orElseThrow()), DAY, DAY);
        assertThat(rows.getFirst().days().getFirst().paidUnits()).isEqualByComparingTo("1");
        people.login(an);
        assertThat(sheets.of(null, DAY, DAY).days().getFirst().paidUnits()).isEqualByComparingTo("1");
        assertThat(confirmations.mine(MONTH_KEY).canRespond()).isFalse();
        assertThat(day()).isEqualTo(before);
    }

    @Test
    @DisplayName("H-5 Trả lại có lý do, thông báo và cho sửa rồi chốt lại")
    void returnOfficeAndCloseAgain() throws Exception {
        people.login(hr);
        closing.close(MONTH_KEY, hn);
        expect(ErrorCode.PERIOD_LOCK_SCOPE, () -> closing.reopen(MONTH_KEY, hn, "Cần sửa"));
        mockMvc.perform(post(OFFICES + "/" + hn + "/reopen").header("Authorization", tokens.bearer(company))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        people.login(company);
        var reopened = closing.reopen(MONTH_KEY, hn, "Cần sửa");
        assertThat(reopened.status()).isEqualTo(OfficeStatus.OPEN);
        assertThat(reopened.reopenReason()).isEqualTo("Cần sửa");
        assertThat(office(hn).reopenedByName()).isEqualTo(company.getEmail());
        assertThat(jdbc.queryForMap("""
                select params->>'reason' as reason, link from notifications where recipient_user_id = ?
                and type = 'TIMESHEET_OFFICE_REOPENED'
                """, hr.getId())).containsEntry("reason", "Cần sửa").containsEntry("link", noticeLink());
        assertThat(adjustments.adjust(adjust(an)).day().paidUnits()).isEqualByComparingTo("0.5");
        var closed = closing.close(MONTH_KEY, hn);
        assertThat(closed.status()).isEqualTo(OfficeStatus.CLOSED);
        assertThat(closed.reopenReason()).isNull();
        assertThat(count("select count(*) from timesheet_office_closings where office_id = ?", hn)).isEqualTo(2);
    }

    @Test
    @DisplayName("H-6 Thiếu văn phòng không chốt kỳ, đủ thì khóa kỳ vĩnh viễn")
    void companyRequiresAllOfficesAndCannotReturnAfterLocking() {
        people.login(company);
        closing.close(MONTH_KEY, hn);
        assertThat(periods.lockCheck(MONTH_KEY).unclosedOffices()).extracting(OfficeRef::officeId).containsExactly(dn);
        expect(ErrorCode.OFFICES_NOT_CLOSED, () -> periods.lock(MONTH_KEY));
        closing.close(MONTH_KEY, dn);
        assertThat(periods.lockCheck(MONTH_KEY).canLock()).isTrue();
        assertThat(periods.lock(MONTH_KEY).status()).isEqualTo(PeriodStatus.LOCKED);
        expect(ErrorCode.PERIOD_LOCKED, () -> closing.reopen(MONTH_KEY, hn, "Cần thử lại"));
    }

    @Test
    @DisplayName("H-7 Điều chuyển, chốt bổ sung và phạm vi ngày làm việc trong tháng")
    void transferPreservesFrozenOwnershipAndAddsUnfrozenArrival() {
        var starts = person("starts", RoleCodes.EMPLOYEE, hn, DAY);
        var ends = person("ends", RoleCodes.EMPLOYEE, hn, START);
        person("future", RoleCodes.EMPLOYEE, hn, END.plusDays(1));
        var gone = person("gone", RoleCodes.EMPLOYEE, hn, START.minusMonths(1));
        jdbc.update("update employees set termination_date = ? where id = ?", DAY, ends.getEmployeeId());
        jdbc.update("update employees set termination_date = ? where id = ?", START.minusDays(1), gone.getEmployeeId());
        entities.clear();
        people.login(company);
        assertThat(closing.close(MONTH_KEY, hn).closedEmployees()).isEqualTo(4);
        assertThat(count("select count(*) from timesheet_days where employee_id = ? and work_date < ?",
                starts.getEmployeeId(), DAY)).isZero();
        assertThat(count("select count(*) from timesheet_days where employee_id = ? and work_date > ?",
                ends.getEmployeeId(), DAY)).isZero();
        assertThat(count("select count(*) from timesheet_days where employee_id = ?", ends.getEmployeeId()))
                .isEqualTo(DAY.getDayOfMonth());
        assertThat(count("select count(*) from timesheet_days where employee_id = ?", starts.getEmployeeId()))
                .isEqualTo(END.getDayOfMonth() - DAY.getDayOfMonth() + 1);
        move(an, dn);
        assertThat(office(hn).employees()).isEqualTo(4);
        assertThat(office(dn).employees()).isEqualTo(1);
        move(binh, hn);
        assertThat(office(hn).status()).isEqualTo(OfficeStatus.PARTIAL);
        expect(ErrorCode.OFFICES_NOT_CLOSED, () -> periods.lock(MONTH_KEY));
        assertThat(closing.close(MONTH_KEY, hn).closedEmployees()).isEqualTo(5);
        assertThat(count("select count(*) from timesheet_office_closings where office_id = ?", hn)).isEqualTo(1);
        assertThat(periods.lock(MONTH_KEY).status()).isEqualTo(PeriodStatus.LOCKED);
    }

    private enum ConcurrentWrite { ADJUST, LEAVE, RECOMPUTE }

    @ParameterizedTest
    @EnumSource(ConcurrentWrite.class)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("H-8 Chốt và đường ghi đồng thời có timeout, công không đổi sau khi chốt")
    void parallelWriterWaitsForClose(ConcurrentWrite writer) throws Exception {
        try {
            sheets.recompute(an.getEmployeeId(), DAY);
            Runnable action = switch (writer) {
                case ADJUST -> () -> adjustments.adjust(adjust(an));
                case LEAVE -> approvalAction(ApprovalType.LEAVE);
                case RECOMPUTE -> () -> sheets.recompute(an.getEmployeeId(), DAY);
            };
            Map<String, Object> before = day();
            CountDownLatch locked = new CountDownLatch(1);
            CountDownLatch finish = new CountDownLatch(1);
            record Closed(OfficeClosingRow office, Map<String, Object> day) {}
            try (var pool = Executors.newFixedThreadPool(2)) {
                var opened = pool.submit(() -> {
                    people.login(hr);
                    try {
                        return new TransactionTemplate(transactions).execute(tx -> {
                            jdbc.queryForObject("select status from timesheet_periods where period_month = ? for update",
                                    String.class, START);
                            locked.countDown();
                            await(finish);
                            OfficeClosingRow office = closing.close(MONTH_KEY, hn);
                            return new Closed(office, day());
                        });
                    } finally {
                        people.logout();
                    }
                });
                try {
                    await(locked);
                    var finished = pool.submit(() -> {
                        people.login(hr);
                        try {
                            action.run();
                            return "OK";
                        } catch (BusinessException e) {
                            return e.getErrorCode().getCode();
                        } finally {
                            people.logout();
                        }
                    });
                    assertWriterIsWaiting();
                    finish.countDown();
                    Closed closed = opened.get(10, TimeUnit.SECONDS);
                    assertThat(closed.office().status()).isEqualTo(OfficeStatus.CLOSED);
                    assertThat(finished.get(10, TimeUnit.SECONDS)).isEqualTo(writer == ConcurrentWrite.RECOMPUTE
                            ? "OK" : ErrorCode.OFFICE_TIMESHEET_CLOSED.getCode());
                    assertThat(day()).isEqualTo(closed.day())
                            .containsEntry("paid_units", before.get("paid_units")).containsEntry("status", before.get("status"));
                    assertThat(count("select count(*) from timesheet_manual_adjustments where employee_id = ?",
                            an.getEmployeeId())).isZero();
                    assertThat(count("select count(*) from leave_requests where employee_id = ? and status = 'APPROVED'",
                            an.getEmployeeId())).isZero();
                } finally {
                    finish.countDown();
                }
            }
        } finally {
            cleanupCommittedFixtures();
        }
    }

    @Test
    @DisplayName("H-9 Chốt văn phòng cuối cùng gửi thông báo cho HR toàn công ty")
    void notifyCompanyHrAfterLastOfficeCloses() {
        people.login(hr);
        closing.close(MONTH_KEY, hn);
        assertThat(count("select count(*) from notifications where recipient_user_id = ?", company.getId())).isZero();
        people.login(company);
        closing.close(MONTH_KEY, dn);
        assertThat(jdbc.queryForMap("""
                select params->>'month' as month, link from notifications where recipient_user_id = ?
                and type = 'TIMESHEET_OFFICES_CLOSED'
                """, company.getId())).containsEntry("month", MONTH_KEY).containsEntry("link", noticeLink());
        assertThat(count("select count(*) from notifications where recipient_user_id = ? and type = 'TIMESHEET_OFFICES_CLOSED'",
                hr.getId())).isZero();
    }

    private Runnable action(Write write) {
        return switch (write) {
            case ADJUST -> () -> adjustments.adjust(adjust(an));
            case DECIDE -> () -> decisions.decide(decision());
            case DECIDE_BATCH -> () -> assertThat(decisions.decideBatch(List.of(decision())).getFirst().errorCode())
                    .isEqualTo(ErrorCode.OFFICE_TIMESHEET_CLOSED.getCode());
            case EXPLAIN -> () -> {
                people.login(an);
                explanations.submit(new SubmitRequest(DAY, at(8).toInstant(), at(17).toInstant(), "Thiếu lượt chấm", null));
            };
            case APPROVE_HR -> {
                UUID id = explanation();
                yield () -> explanations.hrApprove(id, "Đã đối chiếu");
            }
            case APPROVE_MANAGER -> {
                UUID id = explanation();
                UUID approval = submitApproval(ApprovalType.ATTENDANCE_EXPLANATION, id);
                jdbc.update("update attendance_explanations set approval_request_id = ? where id = ?", approval, id);
                yield () -> approvals.approve(approval, null);
            }
            case CONFIRM -> () -> respond(ConfirmationKind.CONFIRM);
            case DISPUTE -> () -> respond(ConfirmationKind.DISPUTE);
            case INCIDENT_CREATE -> () -> incidents.create(incident());
            case INCIDENT_CANCEL -> {
                people.login(hr);
                UUID id = incidents.create(incident()).id();
                yield () -> incidents.cancel(id, "Đã sửa thiết bị");
            }
            case OT_CLAIM -> {
                UUID task = overtimeTask();
                yield () -> {
                    people.login(an);
                    overtime.claim(new ClaimRequest(task, DAY, LocalTime.of(18, 0), LocalTime.of(20, 0), "OT"));
                };
            }
            case OT_ASSIGN -> {
                UUID task = overtimeTask();
                yield () -> overtime.assign(new AssignRequest(an.getEmployeeId(), task, DAY,
                        LocalTime.of(18, 0), LocalTime.of(20, 0), "OT"));
            }
            case LEAVE -> approvalAction(ApprovalType.LEAVE);
            case LEAVE_CANCEL -> approvalAction(ApprovalType.LEAVE_CANCEL);
            case WFH -> approvalAction(ApprovalType.WFH);
            case WFH_CANCEL -> approvalAction(ApprovalType.WFH_CANCEL);
        };
    }

    private Runnable approvalAction(ApprovalType type) {
        boolean cancel = type == ApprovalType.LEAVE_CANCEL || type == ApprovalType.WFH_CANCEL;
        String status = cancel ? "APPROVED" : "PENDING";
        String cancelStatus = cancel ? "PENDING" : null;
        UUID ref;
        if (type == ApprovalType.LEAVE || type == ApprovalType.LEAVE_CANCEL) {
            ref = jdbc.queryForObject("""
                    insert into leave_requests
                        (employee_id, leave_type_code, start_date, end_date, part, days, reason, status, cancel_status)
                    values (?, 'ANNUAL', ?, ?, 'FULL_DAY', 2, 'Nghỉ hai ngày', ?, ?) returning id
                    """, UUID.class, an.getEmployeeId(), END, END.plusDays(1), status, cancelStatus);
            jdbc.update("""
                    insert into leave_balance_entries (employee_id, leave_year, kind, days, request_id)
                    values (?, ?, ?, -2, ?)
                    """, an.getEmployeeId(), END.getYear(), cancel ? "DEDUCT" : "HOLD", ref);
        } else {
            ref = jdbc.queryForObject("""
                    insert into remote_work_requests (employee_id, work_date, part, reason_code, detail, status, cancel_status)
                    values (?, ?, 'FULL_DAY', 'WORK_REQUIRED', 'Làm việc tại nhà', ?, ?) returning id
                    """, UUID.class, an.getEmployeeId(), DAY, status, cancelStatus);
        }
        UUID id = submitApproval(type, ref);
        return () -> approvals.approve(id, null);
    }

    private UUID submitApproval(ApprovalType type, UUID ref) {
        people.login(an);
        return new TransactionTemplate(transactions).execute(tx ->
                approvals.submit(new SubmitApproval(type, ref, "Đơn kiểm tra", null,
                        List.of(StepSpec.specific("Người duyệt", ApprovalMode.ANY, List.of(hr.getEmployeeId()))),
                        List.of())).id());
    }

    private List<String> snapshot() {
        return jdbc.queryForList("""
                select to_jsonb(t)::text from timesheet_days t where employee_id = ?
                union all select to_jsonb(t)::text from timesheet_manual_adjustments t where employee_id = ?
                union all select to_jsonb(t)::text from timesheet_day_decisions t where employee_id = ?
                union all select to_jsonb(t)::text from attendance_explanations t where employee_id = ?
                union all select to_jsonb(t)::text from timesheet_confirmations t where employee_id = ?
                union all select to_jsonb(t)::text from attendance_incidents t where office_id = ?
                union all select to_jsonb(t)::text from overtime_requests t where employee_id = ?
                union all select to_jsonb(t)::text from leave_requests t where employee_id = ?
                union all select to_jsonb(t)::text from remote_work_requests t where employee_id = ?
                union all select to_jsonb(t)::text from leave_balance_entries t where employee_id = ?
                union all select to_jsonb(t)::text from approval_requests t where requester_user_id = ?
                union all select to_jsonb(t)::text from timesheet_late_changes t where employee_id = ?
                order by 1
                """, String.class, an.getEmployeeId(), an.getEmployeeId(), an.getEmployeeId(), an.getEmployeeId(),
                an.getEmployeeId(), hn, an.getEmployeeId(), an.getEmployeeId(), an.getEmployeeId(), an.getEmployeeId(),
                an.getId(), an.getEmployeeId());
    }

    private void cleanupCommittedFixtures() {
        jdbc.update("""
                delete from timesheet_office_closing_employees where closing_id in
                    (select id from timesheet_office_closings where office_id in (?, ?))
                """, hn, dn);
        jdbc.update("delete from timesheet_office_closings where office_id in (?, ?)", hn, dn);
        jdbc.update("delete from timesheet_days where employee_id in (?, ?, ?)",
                hr.getEmployeeId(), an.getEmployeeId(), binh.getEmployeeId());
        jdbc.update("update employees set hire_date = ? where office_id in (?, ?)", END.plusDays(1), hn, dn);
        jdbc.update("update users set status = 'DISABLED' where id in (?, ?, ?, ?)",
                hr.getId(), company.getId(), an.getId(), binh.getId());
    }

    private User person(String alias, String role, UUID office, LocalDate hireDate) {
        User user = people.person(alias + "." + tag + "@example.test", role, office);
        if (office != null) {
            jdbc.update("update employees set hire_date = ? where id = ?", hireDate, user.getEmployeeId());
        }
        return user;
    }

    private void pendingOvertime() {
        jdbc.update("""
                insert into overtime_requests (employee_id, work_date, start_at, end_at, kind, status,
                    requested_by_employee_id, day_type)
                values (?, ?, ?, ?, 'ASSIGNED', 'WAIT_EMPLOYEE', ?, 'WORKING_DAY')
                """, an.getEmployeeId(), DAY, at(18), at(20), hr.getEmployeeId());
    }

    private UUID overtimeTask() {
        String projectCode = "Q" + tag.toUpperCase(java.util.Locale.ROOT);
        UUID project = jdbc.queryForObject("""
                insert into projects (code, name, type, owner_department_id, office_id, start_date)
                select ?, 'Dự án kiểm tra OT', 'INTERNAL', department_id, office_id, ? from employees where id = ?
                returning id
                """, UUID.class, projectCode, START, an.getEmployeeId());
        jdbc.update("""
                insert into project_members (project_id, employee_id, role, allocation_percent, from_date)
                values (?, ?, 'PM', 50, ?), (?, ?, 'MEMBER', 50, ?)
                """, project, hr.getEmployeeId(), START, project, an.getEmployeeId(), START);
        return jdbc.queryForObject("""
                insert into work_items
                    (project_id, number, task_key, title, estimate_minutes, remaining_minutes, assignee_employee_id, status)
                values (?, 1, ?, 'Việc kiểm tra OT', 600, 600, ?, 'IN_PROGRESS') returning id
                """, UUID.class, project, projectCode + "-1", an.getEmployeeId());
    }

    private UUID explanation() {
        return jdbc.queryForObject("""
                insert into attendance_explanations (employee_id, work_date, claimed_in, claimed_out, reason, status)
                values (?, ?, ?, ?, 'Lượt chấm thiếu', 'PENDING') returning id
                """, UUID.class, an.getEmployeeId(), DAY, at(8), at(17));
    }

    private void respond(ConfirmationKind kind) {
        people.login(an);
        confirmations.respond(MONTH_KEY, new RespondRequest(kind, kind == ConfirmationKind.DISPUTE ? "Thiếu công" : null));
    }

    private OfficeClosingRow office(UUID id) {
        return closing.list(MONTH_KEY).stream().filter(o -> o.officeId().equals(id)).findFirst().orElseThrow();
    }

    private void move(User user, UUID office) {
        jdbc.update("update employees set office_id = ? where id = ?", office, user.getEmployeeId());
    }

    private Map<String, Object> day() {
        return jdbc.queryForMap("select * from timesheet_days where employee_id = ? and work_date = ?",
                an.getEmployeeId(), DAY);
    }

    private void punch(User user, int hour) {
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')
                """, user.getEmployeeId(), hn, DAY, at(hour));
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static void expect(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private static OffsetDateTime at(int hour) {
        return DAY.atTime(hour, 0).atOffset(ZoneOffset.ofHours(7));
    }

    private static AdjustmentRequest adjust(User employee) {
        return new AdjustmentRequest(employee.getEmployeeId(), DAY, new BigDecimal("0.5"), null, null, false,
                "Đã đối chiếu", null);
    }

    private DecisionRequest decision() {
        return new DecisionRequest(an.getEmployeeId(), DAY, DecisionChoice.FULL, "Đã đối chiếu", null);
    }

    private CreateRequest incident() {
        return new CreateRequest(hn, at(8), at(17), "Sự cố máy chấm công");
    }

    private static String noticeLink() {
        return "/timesheets/periods?month=" + MONTH_KEY;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(15, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private void assertWriterIsWaiting() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if (count("""
                    select count(*) from pg_stat_activity where pid <> pg_backend_pid()
                    and cardinality(pg_blocking_pids(pid)) > 0 and query like '%timesheet_periods%'
                    """) > 0) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Writer did not wait for the period row lock");
    }
}
