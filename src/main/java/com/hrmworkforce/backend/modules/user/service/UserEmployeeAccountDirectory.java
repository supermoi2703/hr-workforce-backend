package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.modules.employee.spi.EmployeeAccountDirectory;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Cài đặt {@link EmployeeAccountDirectory} cho module employee: tài khoản gắn hồ sơ, mọi trạng thái. */
@Component
@RequiredArgsConstructor
public class UserEmployeeAccountDirectory implements EmployeeAccountDirectory {

    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, EmployeeAccount> accountsOf(Collection<UUID> employeeIds) {
        if (employeeIds == null || employeeIds.isEmpty()) {
            return Map.of();
        }
        return userRepository.findByEmployeeIdIn(employeeIds).stream()
                .collect(Collectors.toMap(User::getEmployeeId,
                        u -> new EmployeeAccount(u.getId(), u.getStatus().name())));
    }
}
