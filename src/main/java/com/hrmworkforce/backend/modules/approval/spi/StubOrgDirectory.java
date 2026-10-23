package com.hrmworkforce.backend.modules.approval.spi;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Bản giả lập cho tới khi có OrgQueryService (C1, Quang): chưa có dữ liệu tổ chức nên không biết cấp trên.
 * Hệ quả: bước DIRECT_MANAGER / DEPARTMENT_HEAD được đẩy lên HR văn phòng (ESCALATED_NO_APPROVER).
 * Khi có bản thật: xóa class này (hoặc đánh dấu bản thật @Primary).
 */
@Component
public class StubOrgDirectory implements OrgDirectory {

    @Override
    public Optional<UUID> managerOf(UUID employeeId) {
        return Optional.empty();
    }

    @Override
    public Optional<UUID> departmentHeadOf(UUID employeeId) {
        return Optional.empty();
    }
}
