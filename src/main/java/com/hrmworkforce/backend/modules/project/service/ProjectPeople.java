package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Đọc tên và ảnh người cho các response của module, gom một lần để không truy vấn từng dòng. Ảnh: chỉ truyền người mà
// người xem đã được thấy (EmployeeAvatarService không tự kiểm quyền).
@Component
@RequiredArgsConstructor
class ProjectPeople {

    private final EmployeeQueryService employees;
    private final EmployeeAvatarService avatars;

    Map<UUID, Person> of(Collection<UUID> ids) {
        Set<UUID> distinct = ids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
        return persons(employees.findByIds(distinct));
    }

    Person of(UUID id) {
        return id == null ? null : employees.findById(id).map(this::person).orElse(null);
    }

    /** Người kèm ảnh, một lần ký link cho cả tập. */
    Map<UUID, Person> persons(Collection<EmployeeSummary> people) {
        Map<UUID, String> urls = avatars.urlsOf(people.stream().map(EmployeeSummary::id).toList());
        return people.stream().collect(Collectors.toMap(EmployeeSummary::id, e -> toPerson(e, urls.get(e.id())),
                (left, right) -> left));
    }

    Person person(EmployeeSummary employee) {
        return toPerson(employee, avatars.urlOf(employee.id()));
    }

    /** Link ảnh theo id nhân viên (người không có ảnh không nằm trong map), cho response dựng sẵn người rồi mới cắt bớt. */
    Map<UUID, String> avatarUrls(Collection<UUID> ids) {
        return avatars.urlsOf(ids);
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

    static boolean isWorking(EmployeeSummary employee) {
        return employee.status() != EmployeeStatus.TERMINATED;
    }

    // Nhận việc mới được: không tính người đã nghỉ việc và người đang nghỉ dài hạn.
    static boolean isAvailable(EmployeeSummary employee) {
        return isWorking(employee) && employee.status() != EmployeeStatus.ON_LEAVE;
    }

    /** Không kèm ảnh: cho chỗ không hiện người lên màn hình, hoặc ảnh được gắn sau khi đã cắt danh sách. */
    static Person toPerson(EmployeeSummary e) {
        return toPerson(e, null);
    }

    static Person toPerson(EmployeeSummary e, String avatarUrl) {
        return new Person(e.id(), e.employeeCode(), e.fullName(), avatarUrl);
    }
}
