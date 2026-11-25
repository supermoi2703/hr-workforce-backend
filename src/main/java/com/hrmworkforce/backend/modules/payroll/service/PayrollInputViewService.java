package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.CreateRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.InputView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.UpdateRequest;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Lớp mỏng cho API khoản nhập (D2): đổi yêu cầu dạng chuỗi tháng sang YearMonth, gọi PayrollInputService (nơi kiểm quyền,
 phạm vi, kỳ sửa được, lý do, giá trị) rồi dựng InputView kèm tháng của kỳ và kỳ gốc. Không kiểm nghiệp vụ ở đây.
 */
@Service
@RequiredArgsConstructor
public class PayrollInputViewService {

    private final PayrollInputService inputService;
    private final PayrollPeriodRepository periodRepository;
    private final EmployeeQueryService employeeQueryService;
    private final UserDirectoryService userDirectoryService;
    private final AuditService auditService;

    @Transactional
    public List<InputView> list(YearMonth month, UUID employeeId, boolean includeHistory) {
        List<InputView> result = views(inputService.list(month, employeeId, includeHistory));
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_INPUT_VIEWED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .subjectEmployee(employeeId).meta("month", month.toString())
                .meta("includeHistory", includeHistory).meta("rows", result.size()));
        return result;
    }

    @Transactional
    public InputView add(YearMonth month, CreateRequest request) {
        PayrollInputService.InputRequest in = request == null ? null
                : new PayrollInputService.InputRequest(request.employeeId(), request.code(), request.amount(),
                request.quantity(), source(request.adjustSourceMonth()), request.reason());
        return views(List.of(inputService.add(month, in))).getFirst();
    }

    @Transactional
    public InputView update(UUID id, UpdateRequest request) {
        PayrollInputService.UpdateRequest in = request == null ? null
                : new PayrollInputService.UpdateRequest(request.amount(), request.quantity(),
                source(request.adjustSourceMonth()), request.reason());
        return views(List.of(inputService.update(id, in))).getFirst();
    }

    @Transactional
    public void delete(UUID id, String reason) {
        inputService.delete(id, reason);
    }

    private static YearMonth source(String month) {
        return month == null ? null : PayrollQueryService.parseMonth(month);
    }

    private List<InputView> views(List<PayrollInput> inputs) {
        Set<UUID> periodIds = new HashSet<>();
        inputs.forEach(i -> {
            periodIds.add(i.getPeriodId());
            if (i.getAdjustSourcePeriodId() != null) {
                periodIds.add(i.getAdjustSourcePeriodId());
            }
        });
        Map<UUID, String> months = new HashMap<>();
        for (PayrollPeriod p : periodRepository.findAllById(periodIds)) {
            months.put(p.getId(), YearMonth.from(p.getPeriodMonth()).toString());
        }
        Map<UUID, EmployeeSummary> people = new HashMap<>();
        employeeQueryService.findByIds(inputs.stream().map(PayrollInput::getEmployeeId).collect(Collectors.toSet()))
                .forEach(e -> people.put(e.id(), e));
        Map<UUID, String> userNames = userDirectoryService.displayNames(
                inputs.stream().map(PayrollInput::getCreatedBy).filter(Objects::nonNull).collect(Collectors.toSet()));
        return inputs.stream().map(i -> new InputView(i.getId(), months.get(i.getPeriodId()), i.getEmployeeId(),
                i.getCode(), i.getAmount(), i.getQuantity(),
                i.getAdjustSourcePeriodId() == null ? null : months.get(i.getAdjustSourcePeriodId()), i.getReason(),
                i.isCurrent(), i.getSupersededBy(), i.getCreatedAt(), i.getCreatedBy(), i.getDeletedAt(),
                i.getDeletedBy(), i.getDeleteReason(),
                code(people.get(i.getEmployeeId())), name(people.get(i.getEmployeeId())),
                i.getCreatedBy() == null ? null : userNames.get(i.getCreatedBy()))).toList();
    }

    private static String code(EmployeeSummary e) {
        return e == null ? null : e.employeeCode();
    }

    private static String name(EmployeeSummary e) {
        return e == null ? null : e.fullName();
    }
}
