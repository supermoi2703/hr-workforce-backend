package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.dto.request.CreateUserRequest;
import com.hrmworkforce.backend.modules.user.dto.request.EmployeeAccountRequest;
import com.hrmworkforce.backend.modules.user.dto.response.UserDetailResponse;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.common.util.EmailUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Cấp tài khoản đăng nhập từ hồ sơ nhân viên (1.4): email = work_email, tên = họ tên, gửi OTP kích hoạt như POST
 * /api/users và gắn users.employee_id. Đã có tài khoản chưa gắn hồ sơ cùng email (vd tạo trước qua /api/users) → gắn
 * tài khoản đó vào hồ sơ.
 */
@Service
@RequiredArgsConstructor
public class EmployeeAccountService {

    private final UserAdminService userAdminService;
    private final UserRepository userRepository;
    private final EmployeeQueryService employeeQueryService;
    private final DataScopeService dataScopeService;

    @Transactional
    public UserDetailResponse provision(AuthenticatedUser actor, UUID employeeId, EmployeeAccountRequest request) {
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .filter(e -> dataScopeService.canAccessEmployee(PermissionCodes.USER_CREATE, e.id()))
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
        if (employee.status() == EmployeeStatus.TERMINATED) {
            throw new BusinessException(ErrorCode.EMPLOYEE_TERMINATED);
        }
        if (userRepository.findByEmployeeId(employeeId).isPresent()) {
            throw new BusinessException(ErrorCode.EMPLOYEE_ALREADY_HAS_ACCOUNT);
        }
        Optional<User> sameEmail = userRepository.findByEmail(EmailUtils.normalize(employee.workEmail()));
        if (sameEmail.isPresent()) {
            return userAdminService.linkToEmployee(actor, sameEmail.get().getId(), employeeId);
        }
        return userAdminService.createAccount(actor, new CreateUserRequest(employee.workEmail(), employee.fullName(),
                request == null ? null : request.roleCodes()), employeeId);
    }
}
