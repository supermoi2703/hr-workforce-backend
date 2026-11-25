package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ComplaintView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.FeedbackRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.FeedbackView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MyPayslip;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MyPeriod;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ResolveRequest;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.Payslip;
import com.hrmworkforce.backend.modules.payroll.entity.PayslipFeedback;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackDecision;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackKind;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackStatus;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipAckStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipFeedbackRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MAX_PAGE_SIZE;

/*
 Phiếu lương của tôi, phản hồi "Đúng" / "Thắc mắc" và HR xử lý thắc mắc (D4; đặc tả PR-30..33).
  - Phiếu của tôi: chỉ cần đăng nhập, nhân viên lấy từ token. Kỳ chưa PUBLISHED/CLOSED, không có kỳ, không có phiếu: cùng
    một 404 PAYSLIP_NOT_FOUND. Không audit khi xem phiếu của mình. Calculator hiện không sinh dòng BH phía công ty (chỉ
    SI_EMP, UI_EMP, PIT và ghi chú), nên không có gì để lọc; nếu sau này có dòng phía công ty thì lọc ở đây.
  - Phản hồi: kỳ PUBLISHED và hôm nay <= complaint_deadline (theo Clock), nếu không 409 FEEDBACK_EXPIRED (kỳ CLOSED cũng
    là hết hạn). Một phản hồi mỗi phiếu. CONFIRM: RESOLVED, ack CONFIRMED. DISPUTE: OPEN, ack DISPUTED, ghi chú 10..500.
    Hết hạn mà không phản hồi: coi như không thắc mắc, không tạo gì.
  - Xử lý thắc mắc: HR_COMPANY có payroll:manage và phạm vi toàn công ty. Lý do >= 10 ký tự cho cả hai quyết định. ACCEPTED tạo ADJUST ở
    kỳ đích qua PayrollInputService.add trong cùng giao dịch (lỗi thì không lưu quyết định). Audit không có số tiền.
  - Chi tiết thắc mắc không trả số tiền của phiếu (giao diện gọi D1 /payslips/{employeeId}, có audit).
 */
@Service
@RequiredArgsConstructor
public class PayslipFeedbackService {

    static final String MANAGE_PERMISSION = "payroll:manage";
    private static final Set<String> COMPLAINT_HANDLER_ROLES = Set.of("HR_COMPANY");
    static final int MIN_NOTE = 10;
    static final int MAX_NOTE = 500;

    private final PayrollPeriodRepository periodRepository;
    private final PayslipRepository payslipRepository;
    private final PayslipFeedbackRepository feedbackRepository;
    private final PayrollQueryService queryService;
    private final PayrollInputService inputService;
    private final EmployeeQueryService employeeQueryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final Clock clock;

    // ===== phiếu của tôi =====

    @Transactional(readOnly = true)
    public List<MyPeriod> myPeriods() {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        List<Payslip> slips = payslipRepository.findByEmployeeIdOrderByCalculatedAtDesc(employeeId);
        Map<UUID, PayrollPeriod> periods = new HashMap<>();
        periodRepository.findAllById(slips.stream().map(Payslip::getPeriodId).toList())
                .forEach(p -> periods.put(p.getId(), p));
        return slips.stream().filter(s -> visible(periods.get(s.getPeriodId())))
                .map(s -> {
                    PayrollPeriod p = periods.get(s.getPeriodId());
                    return new MyPeriod(YearMonth.from(p.getPeriodMonth()).toString(), p.getStatus(),
                            p.getPublishedAt(), p.getComplaintDeadline(), s.getAckStatus());
                })
                .sorted((a, b) -> b.month().compareTo(a.month()))
                .toList();
    }

    @Transactional(readOnly = true)
    public MyPayslip myPayslip(YearMonth month) {
        Mine mine = mine(month);
        FeedbackView feedback = feedbackRepository.findByPayslipId(mine.slip().getId()).map(PayslipFeedbackService::view)
                .orElse(null);
        return new MyPayslip(queryService.buildDetail(month, mine.slip()), mine.period().getStatus(),
                mine.period().getComplaintDeadline(), mine.slip().getAckStatus(), feedback,
                feedback == null && open(mine.period()));
    }

    @Transactional
    public FeedbackView respond(YearMonth month, FeedbackRequest request) {
        if (request == null || request.kind() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "The kind of feedback is required");
        }
        Mine mine = mine(month);
        if (!open(mine.period())) {
            throw new BusinessException(ErrorCode.FEEDBACK_EXPIRED);
        }
        String note = request.note() == null ? "" : request.note().strip();
        if (note.length() > MAX_NOTE || (request.kind() == FeedbackKind.DISPUTE && note.length() < MIN_NOTE)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    request.kind() == FeedbackKind.DISPUTE
                            ? "A complaint needs a note of %d to %d characters".formatted(MIN_NOTE, MAX_NOTE)
                            : "The note must be at most %d characters".formatted(MAX_NOTE));
        }
        Payslip slip = mine.slip();
        if (feedbackRepository.findByPayslipId(slip.getId()).isPresent()) {
            throw new BusinessException(ErrorCode.FEEDBACK_ALREADY_SENT);
        }
        PayslipFeedback feedback = new PayslipFeedback();
        feedback.setPayslipId(slip.getId());
        feedback.setKind(request.kind());
        feedback.setNote(note.isEmpty() ? null : note);
        feedback.setStatus(request.kind() == FeedbackKind.CONFIRM ? FeedbackStatus.RESOLVED : FeedbackStatus.OPEN);
        try {
            feedback = feedbackRepository.saveAndFlush(feedback);
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorCode.FEEDBACK_ALREADY_SENT);
        }
        slip.setAckStatus(request.kind() == FeedbackKind.CONFIRM ? PayslipAckStatus.CONFIRMED
                : PayslipAckStatus.DISPUTED);
        slip.setAckAt(clock.instant());
        payslipRepository.saveAndFlush(slip);
        return view(feedback);
    }

    // ===== HR xử lý thắc mắc =====

    @Transactional(readOnly = true)
    public PageResponse<ComplaintView> complaints(YearMonth month, FeedbackStatus status, int page, int size) {
        requireCompanyWideManage();
        PayrollPeriod period = periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        Page<PayslipFeedback> result = feedbackRepository.disputes(period.getId(), status == null,
                status == null ? FeedbackStatus.OPEN : status,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE)));
        Map<UUID, Payslip> slips = slipsOf(result.getContent());
        Map<UUID, EmployeeSummary> people = peopleOf(slips);
        return PageResponse.from(result.map(f -> complaintView(f, month, slips.get(f.getPayslipId()), people)));
    }

    @Transactional(readOnly = true)
    public ComplaintView complaint(UUID id) {
        requireCompanyWideManage();
        PayslipFeedback f = dispute(feedbackRepository.findById(id).orElse(null));
        Payslip slip = payslipRepository.findById(f.getPayslipId()).orElseThrow();
        Map<UUID, Payslip> slips = Map.of(slip.getId(), slip);
        return complaintView(f, monthOf(slip), slip, peopleOf(slips));
    }

    @Transactional
    public ComplaintView resolve(UUID id, ResolveRequest request) {
        requireCompanyWideManage();
        if (request == null || request.decision() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "The decision is required");
        }
        PayslipFeedback f = dispute(feedbackRepository.lockById(id).orElse(null));
        if (f.getStatus() != FeedbackStatus.OPEN) {
            throw new BusinessException(ErrorCode.COMPLAINT_ALREADY_RESOLVED);
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.length() < PayrollPeriodService.MIN_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.REASON_REQUIRED, "A reason of at least %d characters is required"
                    .formatted(PayrollPeriodService.MIN_REASON_LENGTH));
        }
        if (reason.length() > PayrollPeriodService.MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "The reason is too long");
        }
        Payslip slip = payslipRepository.findById(f.getPayslipId()).orElseThrow();
        YearMonth month = monthOf(slip);
        if (request.decision() == FeedbackDecision.ACCEPTED) {
            if (request.adjustAmount() == null || request.targetMonth() == null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "Accepting a complaint needs an adjustment amount and a target period");
            }
            YearMonth target = PayrollQueryService.parseMonth(request.targetMonth());
            if (target.equals(month)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "The target period must differ from the period of the complaint");
            }
            PayrollInput adjust = inputService.add(target, new PayrollInputService.InputRequest(slip.getEmployeeId(),
                    PayrollInputCode.ADJUST, request.adjustAmount(), null, month, reason));
            f.setAdjustInputId(adjust.getId());
        }
        f.setStatus(FeedbackStatus.RESOLVED);
        f.setDecision(request.decision());
        f.setDecisionReason(reason);
        f.setHandledBy(currentUserProvider.userId());
        f.setHandledAt(clock.instant());
        f = feedbackRepository.saveAndFlush(f);
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_COMPLAINT_RESOLVED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .subjectEmployee(slip.getEmployeeId()).meta("month", month.toString())
                .meta("complaintId", f.getId().toString()).meta("decision", request.decision().name()));
        Map<UUID, Payslip> slips = Map.of(slip.getId(), slip);
        return complaintView(f, month, slip, peopleOf(slips));
    }

    // ===== nội bộ =====

    private record Mine(PayrollPeriod period, Payslip slip) {
    }

    // Kỳ phải PUBLISHED hoặc CLOSED và người gọi có phiếu; mọi trường hợp khác là cùng một 404.
    private Mine mine(YearMonth month) {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        PayrollPeriod period = periodRepository.findByPeriodMonth(month.atDay(1)).orElse(null);
        if (!visible(period)) {
            throw new BusinessException(ErrorCode.PAYSLIP_NOT_FOUND);
        }
        Payslip slip = payslipRepository.findByPeriodIdAndEmployeeId(period.getId(), employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYSLIP_NOT_FOUND));
        return new Mine(period, slip);
    }

    private static boolean visible(PayrollPeriod period) {
        return period != null && (period.getStatus() == PayrollPeriodStatus.PUBLISHED
                || period.getStatus() == PayrollPeriodStatus.CLOSED);
    }

    // Còn nhận phản hồi: kỳ PUBLISHED và chưa quá hạn.
    private boolean open(PayrollPeriod period) {
        LocalDate deadline = period.getComplaintDeadline();
        return period.getStatus() == PayrollPeriodStatus.PUBLISHED
                && (deadline == null || !LocalDate.now(clock).isAfter(deadline));
    }

    private static PayslipFeedback dispute(PayslipFeedback f) {
        if (f == null || f.getKind() != FeedbackKind.DISPUTE) {
            throw new BusinessException(ErrorCode.COMPLAINT_NOT_FOUND);
        }
        return f;
    }

    private YearMonth monthOf(Payslip slip) {
        return periodRepository.findById(slip.getPeriodId()).map(p -> YearMonth.from(p.getPeriodMonth()))
                .orElseThrow();
    }

    private Map<UUID, Payslip> slipsOf(List<PayslipFeedback> feedbacks) {
        Map<UUID, Payslip> slips = new HashMap<>();
        payslipRepository.findAllById(feedbacks.stream().map(PayslipFeedback::getPayslipId).toList())
                .forEach(s -> slips.put(s.getId(), s));
        return slips;
    }

    private Map<UUID, EmployeeSummary> peopleOf(Map<UUID, Payslip> slips) {
        Map<UUID, EmployeeSummary> people = new HashMap<>();
        employeeQueryService.findByIds(slips.values().stream().map(Payslip::getEmployeeId).distinct().toList())
                .forEach(e -> people.put(e.id(), e));
        return people;
    }

    private static ComplaintView complaintView(PayslipFeedback f, YearMonth month, Payslip slip,
                                               Map<UUID, EmployeeSummary> people) {
        EmployeeSummary person = people.get(slip.getEmployeeId());
        Instant created = f.getCreatedAt();
        return new ComplaintView(f.getId(), month.toString(), slip.getEmployeeId(),
                person == null ? null : person.employeeCode(), person == null ? null : person.fullName(), f.getNote(),
                created, f.getStatus(), f.getDecision(), f.getDecisionReason(), f.getHandledAt(),
                f.getAdjustInputId());
    }

    private static FeedbackView view(PayslipFeedback f) {
        return new FeedbackView(f.getKind(), f.getNote(), f.getStatus(), f.getDecision(), f.getDecisionReason(),
                f.getHandledAt());
    }

    private void requireCompanyWideManage() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION, COMPLAINT_HANDLER_ROLES).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
