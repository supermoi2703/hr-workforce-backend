package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.mapper.EmployeeMapper;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeSpecifications;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Service public để module khác đọc hồ sơ nhân viên (không gọi EmployeeRepository trực tiếp).
 * <p>
 * <b>KHÔNG tự lọc theo phạm vi dữ liệu</b>: đây là service nội bộ, module gọi tới được tin cậy. API công khai của
 * từng module phải tự áp {@code DataScopeService} (vd chỉ trả nhân viên trong {@code visibleEmployeeIds}).
 * Trả {@link EmployeeSummary} — không có thông tin cá nhân.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EmployeeQueryService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeMapper employeeMapper;

    public Optional<EmployeeSummary> findById(UUID id) {
        return employeeRepository.findById(id).map(employeeMapper::toSummary);
    }

    /** Id không tồn tại bị bỏ qua; thứ tự kết quả không theo thứ tự đầu vào. */
    public List<EmployeeSummary> findByIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return employeeRepository.findAllById(ids).stream().map(employeeMapper::toSummary).toList();
    }

    public Page<EmployeeSummary> search(EmployeeSearchCriteria criteria, Pageable pageable) {
        return search(criteria, null, pageable);
    }

    // null là toàn bộ phạm vi. Tập rỗng loại tất cả nhân viên.
    public Page<EmployeeSummary> search(EmployeeSearchCriteria criteria, Set<UUID> employeeIds, Pageable pageable) {
        Specification<Employee> spec = Stream.of(
                        EmployeeSpecifications.officeId(criteria.officeId()),
                        EmployeeSpecifications.departmentId(criteria.departmentId()),
                        EmployeeSpecifications.teamId(criteria.teamId()),
                        EmployeeSpecifications.status(criteria.status()),
                        EmployeeSpecifications.keyword(criteria.keyword()),
                        employeeIds == null ? null : EmployeeSpecifications.idIn(employeeIds))
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        return employeeRepository.findAll(spec, pageable).map(employeeMapper::toSummary);
    }

    public Set<UUID> idsInTeam(UUID teamId) {
        return teamId == null ? Set.of() : employeeRepository.findIdsByTeamId(teamId);
    }

    public Set<UUID> idsInOffice(UUID officeId) {
        return officeId == null ? Set.of() : employeeRepository.findIdsByOfficeId(officeId);
    }

    /** Id các hồ sơ có mã hoặc họ tên chứa từ khóa. Từ khóa trống → tập rỗng. Không lọc phạm vi dữ liệu. */
    public Set<UUID> idsMatching(String keyword) {
        Specification<Employee> spec = EmployeeSpecifications.keyword(keyword);
        if (spec == null) {
            return Set.of();
        }
        return employeeRepository.findAll(spec).stream().map(Employee::getId).collect(Collectors.toSet());
    }

    public boolean exists(UUID id) {
        return id != null && employeeRepository.existsById(id);
    }
}
