package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.ExplanationResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.SubmitRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.ExplanationStatus;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceExplanationService;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Giải trình công trên DB thật (việc L5 + L6). Viết từ đặc tả (TS-12, 33..39, 42, 43, 64, Q9, Q10, Q11) và kịch bản
 kich-ban-giai-trinh-cong.md (mã KG-xx), không từ hành vi của code. Văn phòng HN: An (thành viên team Backend, quản lý
 trực tiếp là Bình), Cúc, Chi, Hà (HR); văn phòng ĐN: Dũng (HR). Giờ làm mặc định 8:30-17:30. Ngày dựng bằng ngày làm
 việc gần nhất trước hôm nay (đều trong 7 ngày). Ngày MISSING_OUT: một lần chấm 8:40; ABSENT: không chấm.
 Cả lớp @Transactional (rollback), giao dịch của test dùng chung với service nên phần MANDATORY chạy được.
 Không viết ca: kỳ LOCKED / ADJUST (2.6), hạn "trước khi HR chốt công".
 */
@Transactional
class AttendanceExplanationIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private AttendanceExplanationService service;
    @Autowired
    private MissingOutDecisionService decisionService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private TimesheetService timesheetService;
    @Autowired
    private TimesheetChangeLogService changeLog;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private OrgTestData org;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbc;

    private User an;
    private User cuc;
    private User binh;
    private User chi;
    private User ha;
    private User dung;
    private LocalDate d1;
    private LocalDate d2;
    private LocalDate d3;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID hn = org.office("H" + tag.toUpperCase());
        UUID dn = org.office("D" + tag.toUpperCase());
        UUID bgd = UUID.randomUUID();
        UUID ptpm = UUID.randomUUID();
        UUID backend = UUID.randomUUID();
        User hung = people.member("ex.hung." + tag + "@test.com", RoleCodes.MANAGER, bgd, null, hn);
        User head = people.member("ex.head." + tag + "@test.com", RoleCodes.MANAGER, ptpm, null, hn);
        binh = people.member("ex.binh." + tag + "@test.com", RoleCodes.MANAGER, ptpm, backend, hn);
        an = people.member("ex.an." + tag + "@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hn);
        cuc = people.person("ex.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        chi = people.person("ex.chi." + tag + "@test.com", RoleCodes.HR, hn);
        ha = people.person("ex.ha." + tag + "@test.com", RoleCodes.HR, hn);
        dung = people.person("ex.dung." + tag + "@test.com", RoleCodes.HR, dn);
        people.department(bgd, "Ban Giám đốc", hung, true);
        people.department(ptpm, "PTPM", head, false);
        people.team(backend, "Backend", ptpm, binh);
        d1 = workdayBefore(LocalDate.now(ZONE));
        d2 = workdayBefore(d1);
        d3 = workdayBefore(d2);
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    // ===== gửi giải trình, phân luồng (KG-01, 02, 03) =====

    @Test
    void kg01_missingOutExplanationGoesToHrWithoutApprovalRequest() {
        missingOut(an, d1);
        people.login(an);

        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên chấm ra"));

        assertThat(r.status()).isEqualTo(ExplanationStatus.PENDING);
        assertThat(r.route()).isEqualTo("HR");
        assertThat(r.approvalRequestId()).isNull();
        assertThat(count("approval_requests where type = 'ATTENDANCE_EXPLANATION' and ref_id", r.id())).isZero();
        assertThat(row(an, d1).get("status")).isEqualTo("MISSING_OUT");
        assertThat(row(an, d1).get("paid_units")).isNull();
        List<TimesheetChangeLog> log = changeLog.history(an.getEmployeeId(), d1, d1);
        assertThat(log).hasSize(1);
        assertThat(log.getFirst().getAction()).isEqualTo(Action.EXPLAIN_SUBMIT);
        assertThat(log.getFirst().getActorUserId()).isEqualTo(an.getId());
        assertThat(log.getFirst().getReason()).isEqualTo("quên chấm ra");
    }

    @Test
    void kg02_absentExplanationCreatesOneApprovalRequestForTheDirectManager() {
        absent(an, d1);
        people.login(an);

        ExplanationResponse r = service.submit(submit(d1, "08:30", "17:30", "máy không nhận mặt"));

        assertThat(r.route()).isEqualTo("APPROVAL");
        assertThat(r.approvalRequestId()).isNotNull();
        Map<String, Object> request = jdbc.queryForMap("select type, status, ref_id from approval_requests where id = ?",
                r.approvalRequestId());
        assertThat(request.get("type")).isEqualTo("ATTENDANCE_EXPLANATION");
        assertThat(request.get("status")).isEqualTo("PENDING");
        assertThat(request.get("ref_id")).isEqualTo(r.id());
        assertThat(jdbc.queryForObject("""
                select count(*) from approval_step_approvers a join approval_steps s on s.id = a.step_id
                where s.request_id = ? and a.approver_user_id = ?""", Integer.class, r.approvalRequestId(),
                binh.getId())).isEqualTo(1);
        assertThat(row(an, d1).get("status")).isEqualTo("ABSENT");
    }

    @Test
    void kg03_lateDayExplanationGoesThroughApprovalToo() {
        punch(an, d1, "08:45:00");
        punch(an, d1, "17:35:00");
        timesheetService.recompute(an.getEmployeeId(), d1);
        assertThat(row(an, d1).get("status")).isEqualTo("LATE");
        people.login(an);

        ExplanationResponse r = service.submit(submit(d1, "08:28", "17:35", "máy không nhận mặt"));

        assertThat(r.route()).isEqualTo("APPROVAL");
        assertThat(row(an, d1).get("status")).isEqualTo("LATE");
    }

    // ===== hạn 7 ngày, ngày không hợp lệ (KG-05, 06, 10, 11) =====

    @Test
    void kg06_eighthDayIsRejectedAndNothingIsCreated() {
        LocalDate old = LocalDate.now(ZONE).minusDays(8);
        people.login(an);

        assertThatThrownBy(() -> service.submit(submit(old, "08:30", "17:30", "muộn")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.EXPLANATION_EXPIRED);

        assertThat(count("attendance_explanations where employee_id", an.getEmployeeId())).isZero();
    }

    @Test
    void kg05_seventhDayIsNotExpired() {
        LocalDate seventh = LocalDate.now(ZONE).minusDays(7);
        people.login(an);

        try {
            service.submit(submit(seventh, "08:30", "17:30", "còn hạn"));
        } catch (BusinessException e) {
            // Ngày thứ 7 rơi vào cuối tuần / ngày lễ thì bị từ chối vì loại ngày, không phải vì hết hạn.
            assertThat(e.getErrorCode()).isNotEqualTo(ErrorCode.EXPLANATION_EXPIRED);
            assertThat(seventh.getDayOfWeek() == DayOfWeek.SATURDAY || seventh.getDayOfWeek() == DayOfWeek.SUNDAY
                    || e.getErrorCode() == ErrorCode.EXPLANATION_DAY_NOT_ELIGIBLE).isTrue();
        }
    }

    @Test
    void kg10_kg11_todayAndFutureAreRejected() {
        people.login(an);

        for (LocalDate day : List.of(LocalDate.now(ZONE), LocalDate.now(ZONE).plusDays(3))) {
            assertThatThrownBy(() -> service.submit(submit(day, "08:30", "17:30", "chưa qua")))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        }
    }

    @Test
    void workDayAndWeekendAreNotEligible() {
        punch(an, d1, "08:30:00");
        punch(an, d1, "17:30:00");
        timesheetService.recompute(an.getEmployeeId(), d1);
        assertThat(row(an, d1).get("status")).isEqualTo("WORK");
        LocalDate sunday = d1;
        while (sunday.getDayOfWeek() != DayOfWeek.SUNDAY) {
            sunday = sunday.minusDays(1);
        }
        LocalDate weekend = sunday.isBefore(LocalDate.now(ZONE).minusDays(7)) ? sunday.plusDays(7) : sunday;
        people.login(an);

        assertThatThrownBy(() -> service.submit(submit(d1, "08:30", "17:30", "thử")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.EXPLANATION_DAY_NOT_ELIGIBLE);
        if (weekend.isBefore(LocalDate.now(ZONE))) {
            LocalDate sunDay = weekend;
            assertThatThrownBy(() -> service.submit(submit(sunDay, "08:30", "17:30", "thử")))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.EXPLANATION_DAY_NOT_ELIGIBLE);
        }
        assertThat(count("attendance_explanations where employee_id", an.getEmployeeId())).isZero();
    }

    @Test
    void invalidInputIsRejected() {
        absent(an, d1);
        people.login(an);

        assertThatThrownBy(() -> service.submit(submit(d1, "08:30", "17:30", "  "))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.submit(submit(d1, null, null, "không giờ")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.submit(submit(d1, "17:30", "08:30", "ra trước vào")))
                .isInstanceOf(BusinessException.class);
        LocalDate other = d1.minusDays(1);
        assertThatThrownBy(() -> service.submit(new SubmitRequest(d1, at(other, "08:30"), at(other, "17:30"),
                "lệch ngày", null))).isInstanceOf(BusinessException.class);
        assertThat(count("attendance_explanations where employee_id", an.getEmployeeId())).isZero();
    }

    // ===== không gửi chồng (KG-12, 13) =====

    @Test
    void kg12_secondPendingExplanationOfTheSameDayIsRejectedOnTheHrRoute() {
        missingOut(an, d1);
        people.login(an);
        service.submit(submit(d1, "08:40", "17:30", "lần 1"));

        assertThatThrownBy(() -> service.submit(submit(d1, "08:40", "17:30", "lần 2")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.EXPLANATION_PENDING);

        assertThat(count("attendance_explanations where employee_id", an.getEmployeeId())).isEqualTo(1);
    }

    @Test
    void kg13_secondPendingExplanationOfTheSameDayIsRejectedOnTheApprovalRoute() {
        absent(an, d1);
        people.login(an);
        service.submit(submit(d1, "08:30", "17:30", "lần 1"));

        assertThatThrownBy(() -> service.submit(submit(d1, "08:30", "17:30", "lần 2")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.EXPLANATION_PENDING);

        assertThat(count("approval_requests where type = 'ATTENDANCE_EXPLANATION' and requester_employee_id",
                an.getEmployeeId())).isEqualTo(1);
    }

    @Test
    void resubmitAfterRejectionIsAllowedWhileInTime() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse first = service.submit(submit(d1, "08:40", "17:30", "lần 1"));
        people.login(chi);
        service.hrReject(first.id(), "chưa rõ");
        people.login(an);

        ExplanationResponse second = service.submit(submit(d1, "08:40", "17:30", "lần 2 có minh chứng"));

        assertThat(second.status()).isEqualTo(ExplanationStatus.PENDING);
    }

    @Test
    void dayAlreadyDecidedByHrCannotBeExplainedAgain() {
        missingOut(an, d1);
        people.login(chi);
        decisionService.decide(new DecisionRequest(an.getEmployeeId(), d1, DecisionChoice.FULL, "camera", null));
        people.login(an);

        assertThatThrownBy(() -> service.submit(submit(d1, "08:40", "17:30", "muộn")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
    }

    // ===== hủy (KG-14, 15, 16, 17, 18) =====

    @Test
    void kg14_employeeCancelsHrRouteExplanationAndTheDayStaysWaiting() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));

        ExplanationResponse cancelled = service.cancel(r.id(), "gửi nhầm");

        assertThat(cancelled.status()).isEqualTo(ExplanationStatus.WITHDRAWN);
        assertThat(row(an, d1).get("status")).isEqualTo("MISSING_OUT");
        assertThat(row(an, d1).get("paid_units")).isNull();
        List<TimesheetChangeLog> log = changeLog.history(an.getEmployeeId(), d1, d1);
        assertThat(log).extracting(TimesheetChangeLog::getAction)
                .containsExactly(Action.EXPLAIN_SUBMIT, Action.EXPLAIN_WITHDRAWN);
    }

    @Test
    void kg15_cannotCancelAfterHrHandledIt() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(chi);
        service.hrApprove(r.id(), "khớp camera");
        people.login(an);

        assertThatThrownBy(() -> service.cancel(r.id(), null)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.APPROVAL_NOT_PENDING);
    }

    @Test
    void kg16_employeeCancelsApprovalRouteExplanation() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:30", "17:30", "máy lỗi"));

        ExplanationResponse cancelled = service.cancel(r.id(), "nhầm ngày");

        assertThat(cancelled.status()).isEqualTo(ExplanationStatus.WITHDRAWN);
        assertThat(jdbc.queryForObject("select status from approval_requests where id = ?", String.class,
                r.approvalRequestId())).isEqualTo(ApprovalStatus.WITHDRAWN.name());
        assertThat(row(an, d1).get("status")).isEqualTo("ABSENT");
    }

    @Test
    void kg17_cannotCancelAfterApproval() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:30", "17:30", "máy lỗi"));
        people.login(binh);
        approvalService.approve(r.approvalRequestId(), "ok");
        people.login(an);

        assertThatThrownBy(() -> service.cancel(r.id(), null)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.APPROVAL_NOT_PENDING);
    }

    @Test
    void kg18_anotherEmployeeCannotCancel() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(cuc);

        assertThatThrownBy(() -> service.cancel(r.id(), null)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(service.mine()).isEmpty();
    }

    // ===== duyệt qua ApprovalService, handler (KG-20, 21, 22, 71) =====

    @Test
    void kg21_managerApprovalRecomputesTheDayFromTheClaimedTimes() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:30", "17:30", "máy không nhận mặt"));
        people.login(binh);

        approvalService.approve(r.approvalRequestId(), "đúng");

        Map<String, Object> day = row(an, d1);
        assertThat(day.get("status")).isEqualTo("WORK");
        assertThat((BigDecimal) day.get("paid_units")).isEqualByComparingTo("1");
        assertThat(day.get("paid_units_source")).isEqualTo("EXPLANATION");
        assertThat(day.get("late_minutes")).isEqualTo(0);
        Map<String, Object> e = jdbc.queryForMap(
                "select status, applied_as, is_current from attendance_explanations where id = ?", r.id());
        assertThat(e.get("status")).isEqualTo("APPROVED");
        assertThat(e.get("applied_as")).isEqualTo("RECOMPUTED");
        List<TimesheetChangeLog> log = changeLog.history(an.getEmployeeId(), d1, d1);
        assertThat(log).extracting(TimesheetChangeLog::getAction)
                .containsExactly(Action.EXPLAIN_SUBMIT, Action.EXPLAIN_APPROVED);
        TimesheetChangeLog approved = log.get(1);
        assertThat(approved.getActorUserId()).isEqualTo(binh.getId());
        assertThat(approved.getTimeSourceBefore().name()).isEqualTo("SCAN");
        assertThat(approved.getTimeSourceAfter().name()).isEqualTo("EXPLANATION");
    }

    @Test
    void kg22_lateClaimedTimesGiveProportionalUnits() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "09:00", "17:30", "đi khám"));
        people.login(binh);

        approvalService.approve(r.approvalRequestId(), null);

        Map<String, Object> day = row(an, d1);
        assertThat(day.get("status")).isEqualTo("LATE");
        assertThat(day.get("late_minutes")).isEqualTo(30);
        // 7,5 giờ có mặt / 8 giờ = 0,9375, làm tròn gần nhất 0,1 là 0,9 (TS-59, TS-64).
        assertThat((BigDecimal) day.get("paid_units")).isEqualByComparingTo("0.9");
    }

    @Test
    void kg20_rejectionKeepsTheDayAndShowsTheReason() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:30", "17:30", "máy lỗi"));
        people.login(binh);

        approvalService.reject(r.approvalRequestId(), "không có minh chứng");

        assertThat(row(an, d1).get("status")).isEqualTo("ABSENT");
        assertThat((BigDecimal) row(an, d1).get("paid_units")).isEqualByComparingTo("0");
        people.login(an);
        ExplanationResponse mine = service.mine().getFirst();
        assertThat(mine.status()).isEqualTo(ExplanationStatus.REJECTED);
        assertThat(mine.decisionNote()).isEqualTo("không có minh chứng");
        assertThat(changeLog.history(an.getEmployeeId(), d1, d1)).extracting(TimesheetChangeLog::getAction)
                .containsExactly(Action.EXPLAIN_SUBMIT, Action.EXPLAIN_REJECTED);
    }

    @Test
    void secondApprovedExplanationSupersedesTheFirst() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse first = service.submit(submit(d1, "09:00", "17:30", "lần 1"));
        people.login(binh);
        approvalService.approve(first.approvalRequestId(), null);
        people.login(an);
        ExplanationResponse second = service.submit(submit(d1, "08:30", "17:30", "lần 2"));
        people.login(binh);

        approvalService.approve(second.approvalRequestId(), null);

        assertThat((BigDecimal) row(an, d1).get("paid_units")).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("select is_current from attendance_explanations where id = ?", Boolean.class,
                first.id())).isFalse();
        assertThat(jdbc.queryForObject("select superseded_by from attendance_explanations where id = ?", UUID.class,
                first.id())).isEqualTo(second.id());
    }

    // ===== đường HR (KG-30.., 34, 35, 36, 81) =====

    @Test
    void hrApprovalAppliesTheClaimedCheckOutAndRecomputes() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên chấm ra"));
        people.login(chi);

        ExplanationResponse done = service.hrApprove(r.id(), "khớp camera");

        assertThat(done.status()).isEqualTo(ExplanationStatus.APPROVED);
        Map<String, Object> day = row(an, d1);
        assertThat(day.get("status")).isEqualTo("LATE");
        assertThat(day.get("late_minutes")).isEqualTo(10);
        assertThat(day.get("paid_units_source")).isEqualTo("EXPLANATION");
        // 8:40 đến 17:30 trừ nghỉ trưa = 7 giờ 50 phút / 8 giờ = 0,979, làm tròn 1,0.
        assertThat((BigDecimal) day.get("paid_units")).isEqualByComparingTo("1");
        TimesheetChangeLog last = changeLog.history(an.getEmployeeId(), d1, d1).getLast();
        assertThat(last.getAction()).isEqualTo(Action.EXPLAIN_APPROVED);
        assertThat(last.getActorUserId()).isEqualTo(chi.getId());
        assertThat(last.getReason()).isEqualTo("khớp camera");
    }

    @Test
    void hrRejectionKeepsTheDayWaitingAndKeepsTheReason() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên chấm ra"));
        people.login(chi);

        service.hrReject(r.id(), "giờ khai không khớp camera");

        assertThat(row(an, d1).get("status")).isEqualTo("MISSING_OUT");
        assertThat(row(an, d1).get("paid_units")).isNull();
        people.login(an);
        assertThat(service.mine().getFirst().decisionNote()).isEqualTo("giờ khai không khớp camera");
    }

    @Test
    void hrReasonIsRequiredForApproveAndReject() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(chi);

        for (String reason : new String[]{"", "   ", null}) {
            assertThatThrownBy(() -> service.hrApprove(r.id(), reason)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.hrReject(r.id(), reason)).isInstanceOf(BusinessException.class);
        }
        assertThat(jdbc.queryForObject("select status from attendance_explanations where id = ?", String.class,
                r.id())).isEqualTo("PENDING");
    }

    @Test
    void kg34_hrCannotHandleTheirOwnExplanation() {
        missingOut(chi, d1);
        people.login(chi);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));

        assertThatThrownBy(() -> service.hrApprove(r.id(), "tự duyệt")).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        people.login(ha);
        assertThat(service.hrApprove(r.id(), "HR khác duyệt").status()).isEqualTo(ExplanationStatus.APPROVED);
    }

    @Test
    void kg36_hrOfAnotherOfficeCannotHandleAndDoesNotSeeIt() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(dung);

        assertThatThrownBy(() -> service.hrApprove(r.id(), "khác văn phòng")).isInstanceOf(BusinessException.class);
        assertThat(service.hrQueue()).extracting(ExplanationResponse::id).doesNotContain(r.id());
        people.login(chi);
        assertThat(service.hrQueue()).extracting(ExplanationResponse::id).contains(r.id());
        assertThat(service.hrQueue().stream().filter(x -> x.id().equals(r.id())).findFirst().orElseThrow()
                .employeeName()).isNotBlank();
    }

    @Test
    void kg81_employeeAndManagerCannotUseTheHrActions() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));

        for (User user : List.of(an, binh)) {
            people.login(user);
            assertThatThrownBy(() -> service.hrApprove(r.id(), "x")).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
            assertThatThrownBy(service::hrQueue).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        }
    }

    @Test
    void secondHrHandlingTheSameExplanationGets409() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(chi);
        service.hrApprove(r.id(), "khớp camera");
        people.login(ha);

        assertThatThrownBy(() -> service.hrReject(r.id(), "muộn rồi")).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void hrCannotHandleAnApprovalRouteExplanation() {
        absent(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:30", "17:30", "máy lỗi"));
        people.login(chi);

        assertThatThrownBy(() -> service.hrApprove(r.id(), "x")).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(service.hrQueue()).extracting(ExplanationResponse::id).doesNotContain(r.id());
    }

    @Test
    void hrDecisionWinsOverALaterApprovedExplanation() {
        missingOut(an, d1);
        people.login(an);
        ExplanationResponse r = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(chi);
        decisionService.decide(new DecisionRequest(an.getEmployeeId(), d1, DecisionChoice.HALF, "xem log", null));

        assertThatThrownBy(() -> service.hrApprove(r.id(), "x")).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat((BigDecimal) row(an, d1).get("paid_units")).isEqualByComparingTo("0.5");
    }

    // ===== nợ PR 2: HR quyết thì đóng giải trình đang chờ (đường HR, MISSING_OUT) =====

    @Test
    void hrDecisionClosesThePendingHrRouteExplanationWithATraceForEveryChoice() {
        DecisionChoice[] choices = {DecisionChoice.FULL, DecisionChoice.HALF, DecisionChoice.ZERO};
        LocalDate[] days = {d1, d2, d3};
        for (int i = 0; i < choices.length; i++) {
            missingOut(an, days[i]);
            people.login(an);
            ExplanationResponse r = service.submit(submit(days[i], "08:40", "17:30", "quên chấm ra"));
            people.login(chi);

            decisionService.decide(new DecisionRequest(an.getEmployeeId(), days[i], choices[i], "xem log", null));

            assertThat(jdbc.queryForObject("select status from attendance_explanations where id = ?", String.class,
                    r.id())).isEqualTo("REJECTED");
            assertThat(changeLog.history(an.getEmployeeId(), days[i], days[i])).extracting(TimesheetChangeLog::getAction)
                    .containsExactly(Action.EXPLAIN_SUBMIT, Action.DECISION_SET, Action.EXPLAIN_REJECTED);
            TimesheetChangeLog closing = changeLog.history(an.getEmployeeId(), days[i], days[i]).get(2);
            assertThat(closing.getRefId()).isEqualTo(r.id());
            assertThat(closing.getActorUserId()).isEqualTo(chi.getId());
            assertThat(closing.getReason()).contains("HR decided " + choices[i]);
            assertThat(service.hrQueue()).extracting(ExplanationResponse::id).doesNotContain(r.id());
        }
    }

    @Test
    void decisionWithoutAPendingExplanationWritesNoExtraTrace() {
        missingOut(an, d1);
        people.login(chi);

        decisionService.decide(new DecisionRequest(an.getEmployeeId(), d1, DecisionChoice.FULL, "camera", null));

        assertThat(changeLog.history(an.getEmployeeId(), d1, d1)).extracting(TimesheetChangeLog::getAction)
                .containsExactly(Action.DECISION_SET);
    }

    @Test
    void decisionDoesNotTouchAnExplanationOfAnotherDayOrAManagerRouteExplanation() {
        missingOut(an, d1);
        absent(an, d2);
        people.login(an);
        ExplanationResponse other = service.submit(submit(d2, "08:30", "17:30", "máy lỗi"));
        ExplanationResponse mine = service.submit(submit(d1, "08:40", "17:30", "quên"));
        people.login(chi);

        decisionService.decide(new DecisionRequest(an.getEmployeeId(), d1, DecisionChoice.FULL, "camera", null));

        assertThat(jdbc.queryForObject("select status from attendance_explanations where id = ?", String.class,
                other.id())).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select status from attendance_explanations where id = ?", String.class,
                mine.id())).isEqualTo("REJECTED");
    }

    // ===== đơn của chính mình (KG-09) =====

    @Test
    void mineListsOnlyMyOwnExplanations() {
        missingOut(an, d1);
        missingOut(cuc, d1);
        people.login(cuc);
        service.submit(submit(d1, "08:40", "17:30", "của Cúc"));
        people.login(an);
        service.submit(submit(d1, "08:40", "17:30", "của An"));

        assertThat(service.mine()).extracting(ExplanationResponse::reason).containsExactly("của An");
    }

    // ---- hàm phụ

    private record Cmd(LocalDate day, String in, String out, String reason) {
        SubmitRequest toRequest() {
            return new SubmitRequest(day, at(day, in), at(day, out), reason, null);
        }
    }

    private SubmitRequest submit(LocalDate day, String in, String out, String reason) {
        return new Cmd(day, in, out, reason).toRequest();
    }

    private static Instant at(LocalDate day, String time) {
        return time == null ? null : day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }

    // Ngày làm việc (T2-T6) gần nhất trước ngày đã cho.
    private static LocalDate workdayBefore(LocalDate day) {
        LocalDate d = day.minusDays(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.minusDays(1);
        }
        return d;
    }

    private void missingOut(User employee, LocalDate day) {
        punch(employee, day, "08:40:00");
        timesheetService.recompute(employee.getEmployeeId(), day);
        assertThat(row(employee, day).get("status")).isEqualTo("MISSING_OUT");
    }

    private void absent(User employee, LocalDate day) {
        timesheetService.recompute(employee.getEmployeeId(), day);
        assertThat(row(employee, day).get("status")).isEqualTo("ABSENT");
    }

    private void punch(User employee, LocalDate day, String time) {
        UUID office = jdbc.queryForObject("select office_id from employees where id = ?", UUID.class,
                employee.getEmployeeId());
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')""", employee.getEmployeeId(), office, day,
                Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()));
    }

    private Map<String, Object> row(User employee, LocalDate day) {
        return jdbc.queryForMap("""
                select status, paid_units, paid_units_source, late_minutes
                from timesheet_days where employee_id = ? and work_date = ?""", employee.getEmployeeId(), day);
    }

    private int count(String tableAndWhere, UUID id) {
        return jdbc.queryForObject("select count(*) from " + tableAndWhere + " = ?", Integer.class, id);
    }
}
