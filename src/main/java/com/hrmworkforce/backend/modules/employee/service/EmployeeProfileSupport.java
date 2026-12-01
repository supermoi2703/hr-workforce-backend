package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.request.PersonalInfoRequest;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeDetailResponse;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeDetailResponse.EmployeeRef;
import com.hrmworkforce.backend.modules.employee.dto.response.PersonalInfoResponse;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.employee.spi.EmployeeAccountDirectory;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Phần dùng chung giữa API của HR và API "hồ sơ của tôi": tải hồ sơ, quyền xem, dựng response, thông tin cá nhân. */
@Component
@RequiredArgsConstructor
class EmployeeProfileSupport {

    private static final int MIN_AGE = 15;

    private final EmployeeRepository employeeRepository;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUser;
    private final OrgQueryService orgQueryService;
    private final EmployeeAccountDirectory accountDirectory;
    private final EmployeeAvatarService avatarService;
    private final Clock clock;

    Employee load(UUID id) {
        return employeeRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
    }

    boolean isSelf(UUID employeeId) {
        return currentUser.employeeId().map(employeeId::equals).orElse(false);
    }

    /** Ngoài phạm vi của permission (và không phải hồ sơ của mình) → 404, không lộ là hồ sơ có tồn tại. */
    Employee loadVisible(UUID id, String permission) {
        Employee employee = load(id);
        if (!isSelf(id) && !dataScopeService.canAccessEmployee(permission, id)) {
            throw new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND);
        }
        return employee;
    }

    /** Thông tin cá nhân: chính người đó, hoặc người có employee:manage trong phạm vi (HR). Manager không thấy. */
    boolean canSeePersonal(UUID employeeId) {
        return isSelf(employeeId) || (currentUser.hasPermission(PermissionCodes.EMPLOYEE_MANAGE)
                && dataScopeService.canAccessEmployee(PermissionCodes.EMPLOYEE_MANAGE, employeeId));
    }

    EmployeeDetailResponse toDetail(Employee e) {
        PersonalInfoResponse personal = canSeePersonal(e.getId())
                ? new PersonalInfoResponse(e.getPhone(), e.getPersonalEmail(), e.getDateOfBirth(), e.getGender(),
                e.getAddress())
                : null;
        UUID managerId = orgQueryService.managerOf(e.getId()).orElse(null);
        // Tên quản lý đọc thẳng trong module (không qua phạm vi dữ liệu): người xem thường không có quyền xem hồ sơ đó
        EmployeeRef manager = managerId == null ? null : employeeRepository.findById(managerId)
                .map(m -> new EmployeeRef(m.getId(), m.getEmployeeCode(), m.getFullName()))
                .orElse(null);
        return new EmployeeDetailResponse(e.getId(), e.getEmployeeCode(), e.getFullName(), e.getWorkEmail(),
                e.getOfficeId(), e.getDepartmentId(), e.getTeamId(), e.getPositionId(), e.getLevel(),
                e.getEmploymentType(), e.getStatus(), e.getHireDate(), e.getTerminationDate(),
                managerId, manager, personal,
                accountDirectory.accountsOf(List.of(e.getId())).get(e.getId()), e.getVersion(), e.getUpdatedAt(),
                avatarService.urlOf(e.getId()));
    }

    /** Chống ghi đè: version gửi lên phải khớp lần đọc trước. */
    static void requireVersion(Employee employee, Long version) {
        if (version == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "version is required");
        }
        if (!version.equals(employee.getVersion())) {
            throw new BusinessException(ErrorCode.EMPLOYEE_VERSION_CONFLICT);
        }
    }

    /**
     * Ghi thông tin cá nhân (cả nhóm; null = để trống).
     *
     * @return tên các trường đã đổi (audit chỉ ghi tên, không ghi giá trị cá nhân)
     */
    List<String> applyPersonal(Employee e, PersonalInfoRequest personal) {
        PersonalInfoRequest p = personal != null ? personal : new PersonalInfoRequest(null, null, null, null, null);
        if (p.dateOfBirth() != null && p.dateOfBirth().plusYears(MIN_AGE).isAfter(LocalDate.now(clock))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "The employee must be at least " + MIN_AGE + " years old");
        }
        String phone = blankToNull(p.phone());
        String personalEmail = p.personalEmail() == null || p.personalEmail().isBlank() ? null
                : EmailUtils.normalize(p.personalEmail());
        String address = blankToNull(p.address());
        List<String> changed = new java.util.ArrayList<>();
        if (!Objects.equals(e.getPhone(), phone)) {
            changed.add("phone");
        }
        if (!Objects.equals(e.getPersonalEmail(), personalEmail)) {
            changed.add("personalEmail");
        }
        if (!Objects.equals(e.getDateOfBirth(), p.dateOfBirth())) {
            changed.add("dateOfBirth");
        }
        if (!Objects.equals(e.getGender(), p.gender())) {
            changed.add("gender");
        }
        if (!Objects.equals(e.getAddress(), address)) {
            changed.add("address");
        }
        e.setPhone(phone);
        e.setPersonalEmail(personalEmail);
        e.setDateOfBirth(p.dateOfBirth());
        e.setGender(p.gender());
        e.setAddress(address);
        return changed;
    }

    static AuditEvent audit(AuditAction action, Employee e) {
        return AuditEvent.of(action).target(AuditTargetType.EMPLOYEE, e.getId().toString(),
                e.getEmployeeCode() + " " + e.getFullName());
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
