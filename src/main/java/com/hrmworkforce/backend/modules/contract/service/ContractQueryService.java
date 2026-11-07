package com.hrmworkforce.backend.modules.contract.service;

import com.hrmworkforce.backend.modules.contract.dto.ContractSummary;
import com.hrmworkforce.backend.modules.contract.dto.SalaryPeriod;
import com.hrmworkforce.backend.modules.contract.dto.SalaryTerms;
import com.hrmworkforce.backend.modules.contract.entity.ContractSalary;
import com.hrmworkforce.backend.modules.contract.entity.EmploymentContract;
import com.hrmworkforce.backend.modules.contract.repository.ContractSalaryRepository;
import com.hrmworkforce.backend.modules.contract.repository.EmploymentContractRepository;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service public để module khác đọc hợp đồng và lương (lương 2.7, dashboard, thông báo). Không gọi repository trực tiếp.
 * <p>
 * <b>KHÔNG tự lọc theo phạm vi dữ liệu và không kiểm tra quyền</b>: module gọi tới được tin cậy. Số tiền chỉ có ở
 * SalaryTerms, module dùng phải tự bảo đảm không làm lộ.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ContractQueryService {

    private final EmploymentContractRepository contractRepository;
    private final ContractSalaryRepository salaryRepository;
    private final EmployeeQueryService employeeQueryService;

    /** Mức lương tại một ngày; ngày đó không có hợp đồng → rỗng. */
    public Optional<SalaryTerms> salaryOn(UUID employeeId, LocalDate date) {
        return salaryPeriods(employeeId, date, date).stream().findFirst().map(SalaryPeriod::terms);
    }

    /** Các đoạn lương trong [from, to], mỗi đoạn một mức (đổi lương giữa tháng thì nhiều đoạn, payroll.md 2.1). */
    public List<SalaryPeriod> salaryPeriods(UUID employeeId, LocalDate from, LocalDate to) {
        return salaryPeriodsOf(List.of(employeeId), from, to).get(employeeId);
    }

    /**
     * Như {@link #salaryPeriods} cho nhiều người, dùng khi tính lương cả công ty: 2 truy vấn, không theo từng người.
     *
     * @return mọi employeeId đều có trong map; người không có hợp đồng trong khoảng này có danh sách rỗng
     */
    public Map<UUID, List<SalaryPeriod>> salaryPeriodsOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        Map<UUID, List<SalaryPeriod>> result = new HashMap<>();
        employeeIds.forEach(id -> result.put(id, List.of()));
        if (employeeIds.isEmpty()) {
            return result;
        }
        List<EmploymentContract> contracts = contractRepository.findOverlapping(employeeIds, from, to);
        if (contracts.isEmpty()) {
            return result;
        }
        Map<UUID, List<ContractSalary>> salaries = salaryRepository
                .findByContractIdInOrderByCreatedAtAscIdAsc(contracts.stream().map(EmploymentContract::getId).toList())
                .stream().collect(Collectors.groupingBy(ContractSalary::getEmployeeId));
        contracts.stream().collect(Collectors.groupingBy(EmploymentContract::getEmployeeId))
                .forEach((employeeId, ofEmployee) -> result.put(employeeId, SalaryTimeline.periods(ofEmployee,
                        salaries.getOrDefault(employeeId, List.of()), from, to)));
        return result;
    }

    /** Hợp đồng có hiệu lực tại một ngày. */
    public Optional<ContractSummary> contractOn(UUID employeeId, LocalDate date) {
        return contractRepository.findOverlapping(List.of(employeeId), date, date).stream().findFirst()
                .map(ContractQueryService::toSummary);
    }

    /** Hợp đồng kết thúc trong [from, to] cần xử lý: chưa có hợp đồng nối tiếp, người đó chưa nghỉ việc. */
    public List<ContractSummary> expiringBetween(LocalDate from, LocalDate to) {
        return expiringContracts(from, to).stream().map(ContractQueryService::toSummary).toList();
    }

    List<EmploymentContract> expiringContracts(LocalDate from, LocalDate to) {
        List<EmploymentContract> contracts = contractRepository.findExpiring(from, to);
        Set<UUID> working = employeeQueryService
                .findByIds(contracts.stream().map(EmploymentContract::getEmployeeId).collect(Collectors.toSet()))
                .stream()
                .filter(e -> e.status() != EmployeeStatus.TERMINATED)
                .map(EmployeeSummary::id)
                .collect(Collectors.toSet());
        return contracts.stream().filter(c -> working.contains(c.getEmployeeId())).toList();
    }

    private static ContractSummary toSummary(EmploymentContract c) {
        return new ContractSummary(c.getId(), c.getEmployeeId(), c.getContractNumber(), c.getType(), c.getStartDate(),
                c.getEndDate());
    }
}
