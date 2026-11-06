package com.hrmworkforce.backend.modules.contract.repository;

import com.hrmworkforce.backend.modules.contract.entity.EmploymentContract;
import com.hrmworkforce.backend.modules.contract.enums.ContractState;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Điều kiện lọc danh sách hợp đồng. Tham số null → không lọc theo điều kiện đó. */
public final class ContractSpecifications {

    private static final char LIKE_ESCAPE = '\\';

    private ContractSpecifications() {
    }

    public static Specification<EmploymentContract> employeeId(UUID employeeId) {
        return employeeId == null ? null : (root, query, cb) -> cb.equal(root.get("employeeId"), employeeId);
    }

    /** Tập rỗng thì không khớp ai. */
    public static Specification<EmploymentContract> employeeIdIn(Set<UUID> employeeIds) {
        return (root, query, cb) -> employeeIds.isEmpty() ? cb.disjunction() : root.get("employeeId").in(employeeIds);
    }

    /** Số hợp đồng chứa từ khóa (không phân biệt hoa thường), hoặc thuộc các nhân viên khớp từ khóa. */
    public static Specification<EmploymentContract> keyword(String keyword, Set<UUID> matchingEmployeeIds) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String escaped = keyword.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        String pattern = "%" + escaped + "%";
        return (root, query, cb) -> {
            var number = cb.like(cb.lower(root.get("contractNumber")), pattern, LIKE_ESCAPE);
            return matchingEmployeeIds.isEmpty() ? number : cb.or(number, root.get("employeeId").in(matchingEmployeeIds));
        };
    }

    public static Specification<EmploymentContract> type(ContractType type) {
        return type == null ? null : (root, query, cb) -> cb.equal(root.get("type"), type);
    }

    /** Trạng thái tại ngày today, tính như ContractState.of. */
    public static Specification<EmploymentContract> state(ContractState state, LocalDate today) {
        if (state == null) {
            return null;
        }
        return (root, query, cb) -> switch (state) {
            case UPCOMING -> cb.greaterThan(root.get("startDate"), today);
            case ACTIVE -> cb.and(cb.lessThanOrEqualTo(root.get("startDate"), today),
                    cb.or(cb.isNull(root.get("endDate")), cb.greaterThanOrEqualTo(root.get("endDate"), today)));
            case ENDED -> cb.lessThan(root.get("endDate"), today);
        };
    }
}
