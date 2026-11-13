package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Slice;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;

import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cơ cấu nhân sự cho donut của khối HR (README module dashboard mục 3). Thuần ({@code HeadcountMixTest}). Nhóm cố định
 * luôn đủ và theo thứ tự (kể cả nhóm 0 người) để màu trên frontend không đổi theo dữ liệu.
 */
final class HeadcountMix {

    static final List<String> TENURE = List.of("LT_1", "1_3", "3_5", "GT_5");
    static final List<String> LEVELS = List.of("INTERN_FRESHER", "JUNIOR", "MIDDLE", "SENIOR", "LEAD_PRINCIPAL");
    static final String OTHER = "OTHER";
    static final int MAX_OFFICES = 5;

    private HeadcountMix() {
    }

    /** Thâm niên tính bằng năm tròn từ ngày vào tới {@code today}: dưới 1, 1–3, 3–5, từ 5 năm. */
    static String tenure(LocalDate hireDate, LocalDate today) {
        int years = hireDate.isAfter(today) ? 0 : Period.between(hireDate, today).getYears();
        if (years < 1) {
            return "LT_1";
        }
        if (years < 3) {
            return "1_3";
        }
        return years < 5 ? "3_5" : "GT_5";
    }

    static String level(EmployeeLevel level) {
        return switch (level) {
            case INTERN, FRESHER -> "INTERN_FRESHER";
            case JUNIOR -> "JUNIOR";
            case MIDDLE -> "MIDDLE";
            case SENIOR -> "SENIOR";
            case LEAD, PRINCIPAL -> "LEAD_PRINCIPAL";
        };
    }

    static List<Slice> byEmploymentType(Collection<EmployeeSummary> people) {
        return fixed(people, e -> e.employmentType().name(),
                Arrays.stream(EmploymentType.values()).map(Enum::name).toList());
    }

    static List<Slice> byTenure(Collection<EmployeeSummary> people, LocalDate today) {
        return fixed(people, e -> tenure(e.hireDate(), today), TENURE);
    }

    static List<Slice> byLevel(Collection<EmployeeSummary> people) {
        return fixed(people, e -> level(e.level()), LEVELS);
    }

    /** Văn phòng đông nhất trước; quá {@link #MAX_OFFICES} thì phần còn lại gộp thành {@code OTHER}. */
    static List<Slice> byOffice(Collection<EmployeeSummary> people, Map<UUID, OrgUnitRefResponse> offices) {
        List<Map.Entry<UUID, Long>> counts = people.stream().map(EmployeeSummary::officeId)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<UUID, Long>comparingByValue().reversed()
                        .thenComparing(entry -> name(offices, entry.getKey())))
                .toList();
        List<Slice> slices = new ArrayList<>();
        long rest = 0;
        for (int i = 0; i < counts.size(); i++) {
            Map.Entry<UUID, Long> entry = counts.get(i);
            if (i < MAX_OFFICES - (counts.size() > MAX_OFFICES ? 1 : 0)) {
                slices.add(new Slice(entry.getKey().toString(), name(offices, entry.getKey()),
                        entry.getValue().intValue()));
            } else {
                rest += entry.getValue();
            }
        }
        if (rest > 0) {
            slices.add(new Slice(OTHER, null, (int) rest));
        }
        return slices;
    }

    private static List<Slice> fixed(Collection<EmployeeSummary> people, Function<EmployeeSummary, String> key,
                                     List<String> order) {
        Map<String, Long> counts = people.stream().collect(Collectors.groupingBy(key, Collectors.counting()));
        Map<String, Integer> ordered = new LinkedHashMap<>();
        order.forEach(name -> ordered.put(name, counts.getOrDefault(name, 0L).intValue()));
        return ordered.entrySet().stream().map(entry -> new Slice(entry.getKey(), null, entry.getValue())).toList();
    }

    private static String name(Map<UUID, OrgUnitRefResponse> offices, UUID id) {
        OrgUnitRefResponse ref = offices.get(id);
        return ref == null ? "" : ref.name();
    }
}
