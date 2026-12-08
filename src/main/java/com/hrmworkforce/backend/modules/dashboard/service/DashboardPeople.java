package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.PersonRef;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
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
import java.util.function.Function;
import java.util.function.Predicate;

/** Lấy hồ sơ theo phạm vi xem và bộ lọc văn phòng / phòng, một lần cho cả tập người; dựng {@link PersonRef} theo lô. */
@Component
@RequiredArgsConstructor
class DashboardPeople {

    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final EmployeeAvatarService avatars;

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
                        .filter(Objects::nonNull).distinct().toList()),
                Map.of(), avatars::urlsOf);
    }

    /**
     * Tên phòng / văn phòng đã đọc một lần cho cả tập người. Ảnh không ký sẵn cho cả tập (có thể là cả công ty, cả
     * người đã nghỉ): gọi {@link #withAvatars} với đúng những người sắp trả về.
     */
    record Refs(Map<UUID, OrgUnitRefResponse> departments, Map<UUID, OrgUnitRefResponse> offices,
                Map<UUID, String> avatarUrls, Function<Collection<UUID>, Map<UUID, String>> signer) {

        PersonRef person(EmployeeSummary e) {
            return new PersonRef(e.id(), e.employeeCode(), e.fullName(), department(e.departmentId()),
                    offices.get(e.officeId()), avatarUrls.get(e.id()));
        }

        /** Bản kèm link ảnh của những người này, một lần ký cho cả danh sách. */
        Refs withAvatars(Collection<UUID> ids) {
            return ids.isEmpty() ? this : new Refs(departments, offices, signer.apply(ids), signer);
        }

        OrgUnitRefResponse department(UUID id) {
            return id == null ? null : departments.get(id);
        }
    }
}
