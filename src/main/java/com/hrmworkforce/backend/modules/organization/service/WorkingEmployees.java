package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Đọc nhân viên cho module tổ chức, qua {@link EmployeeQueryService} của Cường (không đọc bảng employees trực tiếp).
 * "Đang làm việc" = mọi trạng thái trừ {@code TERMINATED} (gồm ONBOARDING, ON_LEAVE): người đó vẫn thuộc đơn vị.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkingEmployees {

    private static final int PAGE_SIZE = 500;
    private static final List<EmployeeStatus> WORKING_STATUSES =
            List.of(EmployeeStatus.ONBOARDING, EmployeeStatus.ACTIVE, EmployeeStatus.ON_LEAVE);

    private final EmployeeQueryService employeeQueryService;

    public static boolean isWorking(EmployeeSummary employee) {
        return employee.status() != EmployeeStatus.TERMINATED;
    }

    /** Có mặt để nhận việc: ACTIVE. ONBOARDING (chưa tới ngày vào) và ON_LEAVE (nghỉ dài) coi là vắng. */
    public static boolean isPresent(EmployeeSummary employee) {
        return employee.status() == EmployeeStatus.ACTIVE;
    }

    /** Mọi trạng thái, kể cả đã nghỉ việc. */
    public Optional<EmployeeSummary> find(UUID employeeId) {
        return employeeQueryService.findById(employeeId);
    }

    /** Mọi trạng thái; id không tồn tại bị bỏ qua. */
    public List<EmployeeSummary> findAll(Collection<UUID> employeeIds) {
        return employeeQueryService.findByIds(employeeIds);
    }

    /** Người đang làm việc khớp điều kiện ({@code criteria.status()} bị bỏ qua). Đọc hết các trang. */
    public List<EmployeeSummary> list(EmployeeSearchCriteria criteria) {
        return collect(withoutStatus(criteria), WorkingEmployees::isWorking);
    }

    /** Số người đang làm việc khớp điều kiện ({@code criteria.status()} bị bỏ qua). */
    public long count(EmployeeSearchCriteria criteria) {
        return WORKING_STATUSES.stream()
                .mapToLong(status -> employeeQueryService.search(
                        new EmployeeSearchCriteria(criteria.officeId(), criteria.departmentId(), criteria.teamId(),
                                status, criteria.keyword()),
                        PageRequest.of(0, 1)).getTotalElements())
                .sum();
    }

    /**
     * Số người đang làm việc giữ chức vụ này. EmployeeSearchCriteria chưa lọc được theo chức vụ nên đọc hết rồi lọc;
     * chấp nhận được vì chỉ chạy khi ngừng dùng chức vụ (~1.000 người).
     */
    public long countInPosition(UUID positionId) {
        return collect(EmployeeSearchCriteria.all(),
                e -> isWorking(e) && positionId.equals(e.positionId())).size();
    }

    private List<EmployeeSummary> collect(EmployeeSearchCriteria criteria, Predicate<EmployeeSummary> keep) {
        List<EmployeeSummary> result = new ArrayList<>();
        int page = 0;
        Page<EmployeeSummary> current;
        do {
            current = employeeQueryService.search(criteria, PageRequest.of(page++, PAGE_SIZE, Sort.by("id")));
            current.getContent().stream().filter(keep).forEach(result::add);
        } while (current.hasNext());
        return result;
    }

    private static EmployeeSearchCriteria withoutStatus(EmployeeSearchCriteria criteria) {
        return new EmployeeSearchCriteria(criteria.officeId(), criteria.departmentId(), criteria.teamId(), null,
                criteria.keyword());
    }
}
