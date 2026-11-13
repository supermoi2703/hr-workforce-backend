package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.PersonRef;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Lấy hồ sơ theo phạm vi xem và bộ lọc văn phòng / phòng, một lần cho cả tập người; dựng {@link PersonRef} theo lô. */
@Component
@RequiredArgsConstructor
class DashboardPeople {

    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;

    /**
     * @param visible {@code Optional.empty()} = mọi người; ngược lại = tập được xem
     * @param keep    lọc thêm theo hồ sơ (trạng thái...)
     */
    List<EmployeeSummary> resolve(Optional<Set<UUID>> visible, UUID officeId, UUID departmentId,
                                  Predicate<EmployeeSummary> keep) {
        List<EmployeeSummary> people = visible
                .map(employeeQueryService::findByIds)
                .orElseGet(() -> employeeQueryService.search(
                        new EmployeeSearchCriteria(officeId, departmentId, null, null, null), Pageable.unpaged())
                        .getContent());
        return people.stream()
                .filter(e -> officeId == null || officeId.equals(e.officeId()))
                .filter(e -> departmentId == null || departmentId.equals(e.departmentId()))
                .filter(keep)
                .sorted(Comparator.comparing(EmployeeSummary::fullName))
                .toList();
    }

    Refs refs(Collection<EmployeeSummary> people) {
        return new Refs(
                orgQueryService.departmentRefs(people.stream().map(EmployeeSummary::departmentId)
                        .filter(Objects::nonNull).distinct().toList()),
                orgQueryService.officeRefs(people.stream().map(EmployeeSummary::officeId)
                        .filter(Objects::nonNull).distinct().toList()));
    }

    /** Tên phòng / văn phòng đã đọc một lần cho cả tập người. */
    record Refs(Map<UUID, OrgUnitRefResponse> departments, Map<UUID, OrgUnitRefResponse> offices) {

        PersonRef person(EmployeeSummary e) {
            return new PersonRef(e.id(), e.employeeCode(), e.fullName(), department(e.departmentId()),
                    offices.get(e.officeId()));
        }

        OrgUnitRefResponse department(UUID id) {
            return id == null ? null : departments.get(id);
        }
    }
}
