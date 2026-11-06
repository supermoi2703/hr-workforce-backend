package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Đọc tên người cho các response của module, gom một lần để không truy vấn từng dòng.
@Component
@RequiredArgsConstructor
class ProjectPeople {

    private final EmployeeQueryService employees;

    Map<UUID, Person> of(Collection<UUID> ids) {
        Set<UUID> distinct = ids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
        return employees.findByIds(distinct).stream().collect(Collectors.toMap(EmployeeSummary::id, ProjectPeople::toPerson));
    }

    Person of(UUID id) {
        return id == null ? null : employees.findById(id).map(ProjectPeople::toPerson).orElse(null);
    }

    // Người đưa vào đội hoặc dự án phải còn làm việc.
    EmployeeSummary requireWorking(UUID id) {
        EmployeeSummary employee = employees.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID));
        if (employee.status() == EmployeeStatus.TERMINATED) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID);
        }
        return employee;
    }

    List<EmployeeSummary> summaries(Collection<UUID> ids) {
        return employees.findByIds(ids);
    }

    // Danh bạ để chọn người: chỉ mã và tên, cùng mức thông tin với cây tổ chức mọi người đã xem được.
    List<Person> search(String keyword) {
        EmployeeSearchCriteria criteria = new EmployeeSearchCriteria(null, null, null, null, keyword);
        return employees.search(criteria, PageRequest.of(0, 20, Sort.by("fullName"))).getContent().stream()
                .filter(e -> e.status() != EmployeeStatus.TERMINATED)
                .map(ProjectPeople::toPerson).toList();
    }

    static Person toPerson(EmployeeSummary e) {
        return new Person(e.id(), e.employeeCode(), e.fullName());
    }
}
