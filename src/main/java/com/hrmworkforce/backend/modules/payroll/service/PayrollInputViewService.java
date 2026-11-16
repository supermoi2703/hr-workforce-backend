package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.CreateRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.InputView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.UpdateRequest;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/*
 Lớp mỏng cho API khoản nhập (D2): đổi yêu cầu dạng chuỗi tháng sang YearMonth, gọi PayrollInputService (nơi kiểm quyền,
 phạm vi, kỳ sửa được, lý do, giá trị) rồi dựng InputView kèm tháng của kỳ và kỳ gốc. Không kiểm nghiệp vụ ở đây.
 */
@Service
@RequiredArgsConstructor
public class PayrollInputViewService {

    private final PayrollInputService inputService;
    private final PayrollPeriodRepository periodRepository;

    @Transactional(readOnly = true)
    public List<InputView> list(YearMonth month, UUID employeeId, boolean includeHistory) {
        return views(inputService.list(month, employeeId, includeHistory));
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
        return inputs.stream().map(i -> new InputView(i.getId(), months.get(i.getPeriodId()), i.getEmployeeId(),
                i.getCode(), i.getAmount(), i.getQuantity(),
                i.getAdjustSourcePeriodId() == null ? null : months.get(i.getAdjustSourcePeriodId()), i.getReason(),
                i.isCurrent(), i.getSupersededBy(), i.getCreatedAt(), i.getCreatedBy(), i.getDeletedAt(),
                i.getDeletedBy(), i.getDeleteReason())).toList();
    }
}
