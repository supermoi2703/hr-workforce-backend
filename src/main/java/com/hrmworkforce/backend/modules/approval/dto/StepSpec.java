package com.hrmworkforce.backend.modules.approval.dto;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;

import java.util.List;
import java.util.UUID;

/**
 * Khai báo một bước khi gửi yêu cầu. Bộ máy tìm người theo {@code rule} khi bước bắt đầu.
 *
 * @param specificEmployeeIds       chỉ dùng cho {@link ApproverRule#SPECIFIC} (vd PM của dự án)
 * @param requesterCountsAsApproval người tạo nằm trong bước thì coi như ĐÃ đồng ý (vd PM tạo đề xuất phân bổ).
 *                                  false (mặc định) → người tạo bị thay bằng cấp trên, không bao giờ tự duyệt
 */
public record StepSpec(
        String name,
        ApproverRule rule,
        ApprovalMode mode,
        List<UUID> specificEmployeeIds,
        boolean requesterCountsAsApproval
) {

    public StepSpec {
        specificEmployeeIds = specificEmployeeIds == null ? List.of() : List.copyOf(specificEmployeeIds);
    }

    /** Bước một người duyệt theo quy tắc (DIRECT_MANAGER / DEPARTMENT_HEAD / OFFICE_HR). */
    public static StepSpec of(String name, ApproverRule rule) {
        return new StepSpec(name, rule, ApprovalMode.ANY, List.of(), false);
    }

    /** Bước gồm các nhân viên chỉ định. */
    public static StepSpec specific(String name, ApprovalMode mode, List<UUID> employeeIds) {
        return new StepSpec(name, ApproverRule.SPECIFIC, mode, employeeIds, false);
    }

    /** Bản sao có requesterCountsAsApproval = true. */
    public StepSpec withRequesterApproval() {
        return new StepSpec(name, rule, mode, specificEmployeeIds, true);
    }
}
