package com.hrmworkforce.backend.modules.approval.listener;

import com.hrmworkforce.backend.modules.approval.enums.ReassignReason;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.employee.event.EmployeeTransferredEvent;
import com.hrmworkforce.backend.modules.organization.event.OrgUnitHeadChangedEvent;
import com.hrmworkforce.backend.modules.user.event.UserAccessRevokedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Đơn đang chờ khi người duyệt không còn duyệt được (C12, docs/de-xuat/to-chuc-va-luat-duyet.md câu 6): bước đang chờ
 * được giao lại theo tổ chức hiện tại. Chạy đồng bộ trong transaction của thao tác gốc (khóa tài khoản / đổi trưởng đơn
 * vị): cùng commit hoặc cùng quay lại, không có lúc đơn chờ người đã bị khóa.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApprovalReassignListener {

    private final ApprovalService approvalService;

    @EventListener
    public void onUserAccessRevoked(UserAccessRevokedEvent event) {
        int reassigned = approvalService.reassignFromUser(event.userId(), ReassignReason.ACCOUNT_REVOKED);
        if (reassigned > 0) {
            log.info("Reassigned {} pending approval(s) of revoked user {}", reassigned, event.userId());
        }
    }

    /** Chỉ khi có người cũ: đơn vị trước đó trống trưởng thì đơn đang ở cấp trên vẫn giữ (ổn định). */
    @EventListener
    public void onUnitHeadChanged(OrgUnitHeadChangedEvent event) {
        if (event.previousHeadId() == null || event.previousHeadId().equals(event.newHeadId())) {
            return;
        }
        int reassigned = approvalService.reassignFromFormerHead(event.previousHeadId());
        if (reassigned > 0) {
            log.info("Reassigned {} pending approval(s) of former {} head {}", reassigned, event.unitType(),
                    event.previousHeadId());
        }
    }

    /**
     * Điều chuyển có hiệu lực: (1) yêu cầu đang chờ về người này tính lại theo đơn vị mới; (2) yêu cầu đang chờ người này
     * duyệt theo quy tắc tổ chức giao lại nếu họ không còn là trưởng / quản lý hợp lệ (như thôi làm trưởng đơn vị).
     */
    @EventListener
    public void onEmployeeTransferred(EmployeeTransferredEvent event) {
        int moved = approvalService.reassignForMovedSubject(event.employeeId(), event.toOfficeId());
        int former = approvalService.reassignFromFormerHead(event.employeeId());
        if (moved + former > 0) {
            log.info("Reassigned {} approval(s) about and {} approval(s) waiting for transferred employee {}", moved,
                    former, event.employeeId());
        }
    }

    /** Vắng dài (ON_LEAVE). Nghỉ việc (TERMINATED) đi qua khóa tài khoản → UserAccessRevokedEvent ở trên. */
    @EventListener
    public void onEmployeeStatusChanged(EmployeeStatusChangedEvent event) {
        if (event.to() != EmployeeStatus.ON_LEAVE) {
            return;
        }
        int reassigned = approvalService.reassignFromAbsentEmployee(event.employeeId());
        if (reassigned > 0) {
            log.info("Reassigned {} pending approval(s) of employee {} now on leave", reassigned, event.employeeId());
        }
    }
}
