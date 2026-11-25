package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.CalculateResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PayslipDetail;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PayslipLineView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PayslipRow;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PeriodDetail;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PeriodRow;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.SheetResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.SheetTotals;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.StatusLogEntry;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.WarningView;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.Payslip;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipLineRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MAX_PAGE_SIZE;

/*
 Đọc kỳ lương, bảng lương và phiếu (bước D1). Quyền payroll:read; phạm vi dữ liệu lấy từ DataScopeService:
 phạm vi toàn công ty thấy mọi phiếu và tổng quỹ, HR văn phòng chỉ thấy phiếu của nhân viên trong phạm vi và không thấy
 tổng quỹ (null). Bảng lương phân trang và lọc ở DB (không tải hết phiếu của kỳ). Lọc phòng ban và từ khóa đi qua
 EmployeeQueryService (module employee) rồi giao với phạm vi thành tập employeeId đưa vào truy vấn.
 Audit khi xem bảng lương và phiếu người khác: chỉ ai, kỳ, bộ lọc văn phòng; KHÔNG có số tiền. Số tiền không vào log.
 */
@Service
@RequiredArgsConstructor
public class PayrollQueryService {

    static final String READ_PERMISSION = "payroll:read";
    static final String MANAGE_PERMISSION = "payroll:manage";
    static final String APPROVE_PERMISSION = "payroll:approve";
    private static final int DEPARTMENT_PAGE_SIZE = 500;
    private static final UUID NIL = new UUID(0L, 0L);
    static final String LEGACY_WARNING = "LEGACY";
    private static final TypeReference<Map<String, Object>> PARAMS_MAP = new TypeReference<>() {
    };

    private final PayrollPeriodService periodService;
    private final PayrollCalculationService calculationService;
    private final PayrollPeriodRepository periodRepository;
    private final PayslipRepository payslipRepository;
    private final PayslipLineRepository lineRepository;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final UserDirectoryService userDirectoryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final JsonMapper jsonMapper;

    // yyyy-MM, sai định dạng thì 400 INVALID_PERIOD.
    public static YearMonth parseMonth(String month) {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD);
        }
        try {
            return YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD);
        }
    }

    // ===== kỳ =====

    @Transactional
    public List<PeriodRow> periods(int year) {
        List<PayrollPeriod> periods = periodService.list(year);
        ResolvedFilter scope = readScope();
        List<PeriodRow> rows = new ArrayList<>();
        for (PayrollPeriod p : periods) {
            YearMonth month = YearMonth.from(p.getPeriodMonth());
            BigDecimal gross = null;
            BigDecimal net = null;
            if (scope.allEmployees()) {
                JsonNode summary = summaryOf(p);
                gross = decimal(summary, "totalGross");
                net = decimal(summary, "totalNet");
                if (gross != null || net != null) {
                    auditSheetView(month, "period-list", null);
                }
            }
            rows.add(new PeriodRow(month.toString(), p.getStatus(),
                    countPayslips(p.getId(), scope), gross, net, p.getPublishedAt(),
                    p.getComplaintDeadline()));
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public PeriodDetail detail(YearMonth month) {
        PayrollPeriod p = periodService.get(month);
        var entries = periodService.statusLog(month);
        Set<UUID> userIds = new HashSet<>();
        for (UUID u : new UUID[]{p.getLockedBy(), p.getCalculatedBy(), p.getSubmittedBy(), p.getApprovedBy(),
                p.getPublishedBy(), p.getClosedBy()}) {
            if (u != null) {
                userIds.add(u);
            }
        }
        entries.forEach(l -> {
            if (l.getActorUserId() != null) {
                userIds.add(l.getActorUserId());
            }
        });
        Map<UUID, String> names = userDirectoryService.displayNames(userIds);
        List<StatusLogEntry> log = entries.stream()
                .map(l -> new StatusLogEntry(l.getFromStatus(), l.getToStatus(), l.getActorUserId(), l.getReason(),
                        l.getCreatedAt(), nameOf(names, l.getActorUserId())))
                .toList();
        boolean pending = periodRepository.hasPendingApproval(p.getId());
        return new PeriodDetail(month.toString(), p.getStatus(), p.getStartDate(), p.getEndDate(), p.getLockedAt(),
                p.getLockedBy(), p.getCalculatedAt(), p.getCalculatedBy(), p.getSubmittedAt(), p.getSubmittedBy(),
                p.getApprovalRequestId(), p.getApprovedAt(), p.getApprovedBy(), p.getPublishedAt(),
                p.getPublishedBy(), p.getComplaintDeadline(), p.getClosedAt(), p.getClosedBy(), pending,
                countPayslips(p.getId(), readScope()), log, nextActions(p.getStatus(), pending),
                nameOf(names, p.getLockedBy()), nameOf(names, p.getCalculatedBy()), nameOf(names, p.getSubmittedBy()),
                nameOf(names, p.getApprovedBy()), nameOf(names, p.getPublishedBy()), nameOf(names, p.getClosedBy()));
    }

    // Gợi ý cho giao diện, không đổi hành vi: mỗi thao tác vẫn bị cổng của service kiểm lại.
    List<String> nextActions(PayrollPeriodStatus status, boolean pendingApproval) {
        boolean manage = currentUserProvider.hasPermission(MANAGE_PERMISSION);
        boolean approve = currentUserProvider.hasPermission(APPROVE_PERMISSION);
        List<String> actions = new ArrayList<>();
        switch (status) {
            case OPEN -> {
                if (manage) {
                    actions.add("LOCK");
                }
            }
            case LOCKED -> {
                if (manage) {
                    actions.add("CALCULATE");
                }
            }
            case CALCULATED -> {
                if (manage && !pendingApproval) {
                    actions.add("CALCULATE");
                    actions.add("SUBMIT");
                }
            }
            case APPROVED -> {
                if (manage) {
                    actions.add("PUBLISH");
                }
                if (approve) {
                    actions.add("REVOKE_APPROVAL");
                }
            }
            case PUBLISHED -> {
                if (manage) {
                    actions.add("CLOSE");
                }
            }
            default -> {
                // CLOSED: không còn thao tác.
            }
        }
        return actions;
    }

    // Tính đồng bộ (giả định: 300 người khoảng 1 giây). Tổng tiền chỉ trả cho phạm vi toàn công ty.
    public CalculateResponse calculate(YearMonth month) {
        PayrollCalculationService.Result result = calculationService.calculate(month);
        PayrollPeriodStatus status = periodService.get(month).getStatus();
        boolean companyWide = companyWide();
        return new CalculateResponse(month.toString(), status, result.payslips(), result.warnings(), result.errors(),
                result.skippedWithoutContract(), companyWide ? result.totalGross() : null,
                companyWide ? result.totalNet() : null);
    }

    // ===== bảng lương =====

    // Bộ lọc bảng lương, dùng chung cho xem trang và xuất Excel.
    public record SheetFilter(UUID officeId, UUID departmentId, Boolean hasWarning, String warningType, String q) {
    }

    // Bộ lọc đã quy về tham số truy vấn; empty = không có ai khớp (không cần hỏi DB).
    record ResolvedFilter(boolean empty, boolean allOffices, UUID officeFilter, boolean allEmployees, Set<UUID> ids,
                          String warningMode, boolean anyType, String warningType) {
    }

    // Không readOnly: có ghi audit trong cùng giao dịch.
    @Transactional
    public SheetResponse sheet(YearMonth month, int page, int size, UUID officeId, UUID departmentId,
                               Boolean hasWarning, String warningType, String q) {
        PayrollPeriod period = periodService.get(month);
        SheetFilter filter = new SheetFilter(officeId, departmentId, hasWarning, warningType, q);
        ResolvedFilter f = resolve(filter);
        auditSheetView(month, "sheet", f.allOffices() ? null : f.officeFilter());

        int cleanSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int cleanPage = Math.max(page, 0);
        if (f.empty()) {
            return new SheetResponse(new PageResponse<>(List.of(), cleanPage, cleanSize, 0, 0),
                    new SheetTotals(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        }
        Page<Payslip> result = payslipRepository.sheet(period.getId(), f.allOffices(), f.officeFilter(),
                f.allEmployees(), f.ids(), f.warningMode(), f.anyType(), f.warningType(),
                PageRequest.of(cleanPage, cleanSize));
        var totals = payslipRepository.sheetTotals(period.getId(), f.allOffices(), f.officeFilter(),
                f.allEmployees(), f.ids(), f.warningMode(), f.anyType(), f.warningType());

        Map<UUID, EmployeeSummary> people = new HashMap<>();
        employeeQueryService.findByIds(result.getContent().stream().map(Payslip::getEmployeeId).toList())
                .forEach(e -> people.put(e.id(), e));
        Map<UUID, OrgUnitRefResponse> offices = orgQueryService.officeRefs(
                result.getContent().stream().map(Payslip::getOfficeId).filter(Objects::nonNull)
                        .collect(Collectors.toSet()));
        Page<PayslipRow> rows = result.map(p -> row(p, people.get(p.getEmployeeId()), officeName(offices, p)));
        return new SheetResponse(PageResponse.from(rows),
                new SheetTotals(totals.getLines(), totals.getGross(), totals.getSi(), totals.getPit(),
                        totals.getNet()));
    }

    // ===== một phiếu =====

    // Ngoài phạm vi hoặc không có phiếu đều 404 (không tiết lộ). Xem phiếu người khác thì ghi audit.
    @Transactional
    public PayslipDetail payslip(YearMonth month, UUID employeeId) {
        PayrollPeriod period = periodService.get(month);
        ResolvedFilter scope = readScope();
        if (employeeId == null || scope.empty() || (!scope.allEmployees() && !scope.ids().contains(employeeId))) {
            throw new BusinessException(ErrorCode.PAYSLIP_NOT_FOUND);
        }
        Payslip p = payslipRepository.findByPeriodIdAndEmployeeId(period.getId(), employeeId)
                .filter(slip -> scope.allOffices() || scope.officeFilter().equals(slip.getOfficeId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYSLIP_NOT_FOUND));
        if (!employeeId.equals(currentUserProvider.employeeId().orElse(null))) {
            auditService.record(AuditEvent.of(AuditAction.PAYSLIP_VIEWED)
                    .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                    .subjectEmployee(employeeId).meta("month", month.toString()));
        }
        return buildDetail(month, p);
    }

    // Dựng phiếu đầy đủ từ một phiếu đã được phép xem (dùng chung cho phiếu của tôi). Không kiểm quyền: chỉ gọi trong package.
    PayslipDetail buildDetail(YearMonth month, Payslip p) {
        UUID employeeId = p.getEmployeeId();
        EmployeeSummary person = employeeQueryService.findById(employeeId).orElse(null);
        List<PayslipLineView> lines = lineRepository.findByPayslipIdOrderBySortOrderAsc(p.getId()).stream()
                .map(l -> new PayslipLineView(l.getLineCode(), l.getName(), l.getLineGroup().name(),
                        l.getBaseAmount(), l.getRate(), l.getAmount(), l.getExplanation()))
                .toList();
        String officeName = officeName(orgQueryService.officeRefs(
                p.getOfficeId() == null ? Set.of() : Set.of(p.getOfficeId())), p);
        return new PayslipDetail(month.toString(), employeeId, person == null ? null : person.employeeCode(),
                person == null ? null : person.fullName(), p.getOfficeId(), p.getContractType(), p.getStandardDays(),
                p.getPaidDays(), p.getBaseSalary(), p.getLunchAllowance(), p.getOtherAllowance(),
                p.getPerformanceSalary(), p.getInsuranceSalary(), p.getDependents(), p.getKpiCoefficient(),
                p.getOtHoursNormal(), p.getOtHoursWeeklyOff(), p.getOtHoursHoliday(), p.getOtHoursNightNormal(),
                p.getOtHoursNightWeeklyOff(), p.getOtHoursNightHoliday(), p.getBlockA(), p.getBlockB(),
                p.getAdjustTotal(), p.getGross(), p.getSiEmployee(), p.getTaxableIncome(), p.getAssessableIncome(),
                p.getPit(), p.getNet(), p.isNonDeductible(), warnings(p.getWarnings()), p.getCalculatedAt(), lines,
                officeName);
    }

    // ===== nội bộ =====

    // Kiểm phạm vi dữ liệu của người gọi rồi quy bộ lọc về tham số truy vấn. officeId ngoài phạm vi thì 403.
    ResolvedFilter resolve(SheetFilter filter) {
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
        UUID officeId = filter.officeId();
        if (officeId != null && visible.isPresent() && !officeId.equals(ownOffice())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "The office is outside your data scope");
        }
        boolean officeScoped = dataScopeService.scopeOf(READ_PERMISSION).filter(DataScope.OFFICE::equals).isPresent();
        if (officeId == null && officeScoped) {
            officeId = ownOffice();
        }
        Optional<Set<UUID>> allowed = visible;
        if (filter.q() != null && !filter.q().isBlank()) {
            allowed = intersect(allowed, employeeQueryService.idsMatching(filter.q().strip()));
        }
        if (filter.departmentId() != null) {
            allowed = intersect(allowed, departmentMembers(filter.departmentId()));
        }
        String type = filter.warningType() == null || filter.warningType().isBlank() ? null
                : filter.warningType().strip();
        String warningMode = filter.hasWarning() == null ? "ALL" : filter.hasWarning() ? "ONLY" : "NONE";
        boolean allEmployees = allowed.isEmpty();
        boolean empty = (officeScoped && officeId == null) || (allowed.isPresent() && allowed.get().isEmpty());
        return new ResolvedFilter(empty, officeId == null, officeId == null ? NIL : officeId, allEmployees,
                allEmployees ? Set.of(NIL) : allowed.get(), warningMode, type == null, type == null ? "" : type);
    }

    ResolvedFilter readScope() {
        return resolve(new SheetFilter(null, null, null, null, null));
    }

    long countPayslips(UUID periodId, ResolvedFilter scope) {
        return scope.empty() ? 0 : payslipRepository.countScoped(periodId, scope.allOffices(),
                scope.officeFilter(), scope.allEmployees(), scope.ids());
    }

    void auditSheetView(YearMonth month, String view, UUID officeId) {
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_SHEET_VIEWED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .meta("month", month.toString()).meta("view", view)
                .meta("officeId", officeId == null ? null : officeId.toString()));
    }

    private PayslipRow row(Payslip p, EmployeeSummary person, String officeName) {
        return new PayslipRow(p.getEmployeeId(), person == null ? null : person.employeeCode(),
                person == null ? null : person.fullName(), p.getOfficeId(), p.getContractType(), p.getPaidDays(),
                p.getStandardDays(), p.getBlockA(), p.getBlockB(), p.getAdjustTotal(), p.getGross(),
                p.getSiEmployee(), p.getPit(), p.getNet(), p.isNonDeductible(), warnings(p.getWarnings()), officeName);
    }

    private static String nameOf(Map<UUID, String> names, UUID userId) {
        return userId == null ? null : names.get(userId);
    }

    private static String officeName(Map<UUID, OrgUnitRefResponse> offices, Payslip p) {
        OrgUnitRefResponse ref = p.getOfficeId() == null ? null : offices.get(p.getOfficeId());
        return ref == null ? null : ref.name();
    }

    // Phiếu mới lưu [{code, params}]; phiếu cũ lưu câu chữ thì thành LEGACY kèm câu gốc.
    List<WarningView> warnings(String json) {
        try {
            if (json == null) {
                return List.of();
            }
            List<WarningView> views = new ArrayList<>();
            for (JsonNode n : jsonMapper.readTree(json)) {
                if (n.isString()) {
                    views.add(new WarningView(LEGACY_WARNING, null, n.asString()));
                } else if (n.hasNonNull("code")) {
                    Map<String, Object> params = n.hasNonNull("params")
                            ? jsonMapper.convertValue(n.get("params"), PARAMS_MAP) : null;
                    views.add(new WarningView(n.get("code").asString(), params, null));
                }
            }
            return views;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private boolean companyWide() {
        return dataScopeService.visibleEmployeeIds(READ_PERMISSION).isEmpty();
    }

    private UUID ownOffice() {
        return currentUserProvider.employeeId().flatMap(employeeQueryService::findById)
                .map(EmployeeSummary::officeId).orElse(null);
    }

    // Mọi nhân viên của phòng ban, đọc theo trang từ module employee (chỉ id, không phải phiếu).
    private Set<UUID> departmentMembers(UUID departmentId) {
        Set<UUID> ids = new HashSet<>();
        EmployeeSearchCriteria criteria = new EmployeeSearchCriteria(null, departmentId, null, null, null);
        int pageNumber = 0;
        Page<EmployeeSummary> page;
        do {
            page = employeeQueryService.search(criteria, PageRequest.of(pageNumber++, DEPARTMENT_PAGE_SIZE));
            page.forEach(e -> ids.add(e.id()));
        } while (page.hasNext());
        return ids;
    }

    private static Optional<Set<UUID>> intersect(Optional<Set<UUID>> current, Set<UUID> other) {
        if (current.isEmpty()) {
            return Optional.of(other);
        }
        Set<UUID> result = new HashSet<>(current.get());
        result.retainAll(other);
        return Optional.of(result);
    }

    private JsonNode summaryOf(PayrollPeriod period) {
        try {
            return period.getSummary() == null ? null : jsonMapper.readTree(period.getSummary());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        return node.get(field).decimalValue();
    }
}
