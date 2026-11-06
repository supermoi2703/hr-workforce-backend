package com.hrmworkforce.backend.modules.contract.service;

import com.hrmworkforce.backend.modules.contract.dto.SalaryPeriod;
import com.hrmworkforce.backend.modules.contract.dto.SalaryTerms;
import com.hrmworkforce.backend.modules.contract.entity.ContractSalary;
import com.hrmworkforce.backend.modules.contract.entity.EmploymentContract;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tính các đoạn lương từ hợp đồng và các mức lương. Lớp thuần, không đụng DB, để test đủ tình huống.
 * <ul>
 *     <li>Mỗi mức áp dụng từ effectiveFrom tới ngày trước mức kế tiếp của cùng hợp đồng;</li>
 *     <li>cùng effectiveFrom thì mức đứng sau trong danh sách (tạo sau) thắng;</li>
 *     <li>đoạn bị cắt theo khoảng hợp đồng và khoảng hỏi; ngày không có hợp đồng thì không có đoạn.</li>
 * </ul>
 */
final class SalaryTimeline {

    private SalaryTimeline() {
    }

    /**
     * @param contracts các hợp đồng của MỘT nhân viên (không chồng lấn)
     * @param salaries  các mức lương của những hợp đồng đó, theo thứ tự tạo
     * @param from      ngày đầu, tính cả ngày đó
     * @param to        ngày cuối, tính cả ngày đó
     */
    static List<SalaryPeriod> periods(List<EmploymentContract> contracts, List<ContractSalary> salaries,
                                      LocalDate from, LocalDate to) {
        Map<UUID, List<ContractSalary>> byContract = salaries.stream()
                .collect(Collectors.groupingBy(ContractSalary::getContractId));
        List<SalaryPeriod> periods = new ArrayList<>();
        for (EmploymentContract contract : contracts) {
            List<ContractSalary> rates = effective(byContract.getOrDefault(contract.getId(), List.of()));
            for (int i = 0; i < rates.size(); i++) {
                LocalDate start = latest(rates.get(i).getEffectiveFrom(), contract.getStartDate(), from);
                LocalDate end = to;
                if (i + 1 < rates.size()) {
                    end = earliest(end, rates.get(i + 1).getEffectiveFrom().minusDays(1));
                }
                if (contract.getEndDate() != null) {
                    end = earliest(end, contract.getEndDate());
                }
                if (!start.isAfter(end)) {
                    periods.add(new SalaryPeriod(start, end, terms(rates.get(i), contract)));
                }
            }
        }
        periods.sort(Comparator.comparing(SalaryPeriod::from));
        return periods;
    }

    /** Các mức đang được dùng, sắp theo ngày hiệu lực: mỗi ngày giữ mức tạo sau cùng. */
    static List<ContractSalary> effective(List<ContractSalary> salariesInCreationOrder) {
        TreeMap<LocalDate, ContractSalary> byDate = new TreeMap<>();
        salariesInCreationOrder.forEach(salary -> byDate.put(salary.getEffectiveFrom(), salary));
        return List.copyOf(byDate.values());
    }

    /** Id các mức đã bị mức tạo sau cùng ngày thay thế. */
    static Set<UUID> replacedIds(List<ContractSalary> salariesInCreationOrder) {
        Set<UUID> effectiveIds = effective(salariesInCreationOrder).stream().map(ContractSalary::getId)
                .collect(Collectors.toSet());
        return salariesInCreationOrder.stream().map(ContractSalary::getId)
                .filter(id -> !effectiveIds.contains(id))
                .collect(Collectors.toSet());
    }

    private static SalaryTerms terms(ContractSalary salary, EmploymentContract contract) {
        return new SalaryTerms(salary.getBaseSalary(), salary.getLunchAllowance(), salary.getOtherAllowance(),
                salary.getInsuranceSalary(), contract.getId(), contract.getType());
    }

    private static LocalDate latest(LocalDate first, LocalDate... others) {
        LocalDate result = first;
        for (LocalDate other : others) {
            result = other.isAfter(result) ? other : result;
        }
        return result;
    }

    private static LocalDate earliest(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
