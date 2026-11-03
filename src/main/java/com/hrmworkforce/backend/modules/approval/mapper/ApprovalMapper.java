package com.hrmworkforce.backend.modules.approval.mapper;

import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.StepResponse;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStep;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.Map;
import java.util.UUID;

/**
 * {@code names}: user id → tên hiển thị, tra trước một lần cho cả trang / cả chi tiết
 * ({@code UserDirectoryService.displayNames}) để không truy vấn theo từng dòng.
 */
@Mapper(componentModel = "spring")
public interface ApprovalMapper {

    @Mapping(target = "currentStepName", expression = "java(currentStepName(request))")
    @Mapping(target = "requesterName", expression = "java(nameOf(names, request.getRequesterUserId()))")
    ApprovalSummary toSummary(ApprovalRequest request, @Context Map<UUID, String> names);

    /** Không kèm tên (requesterName = null): cho chỗ không hiện tên, vd kết quả submit trả về module gốc. */
    default ApprovalSummary toSummary(ApprovalRequest request) {
        return toSummary(request, Map.of());
    }

    StepResponse toStep(ApprovalStep step, @Context Map<UUID, String> names);

    @Mapping(target = "userId", source = "approverUserId")
    @Mapping(target = "employeeId", source = "approverEmployeeId")
    @Mapping(target = "displayName", expression = "java(nameOf(names, approver.getApproverUserId()))")
    ApproverResponse toApprover(ApprovalStepApprover approver, @Context Map<UUID, String> names);

    default String currentStepName(ApprovalRequest request) {
        return request.currentStep().map(ApprovalStep::getName).orElse(null);
    }

    /** Map.of() không nhận key null: id null (hệ thống) → không có tên. */
    default String nameOf(Map<UUID, String> names, UUID userId) {
        return userId == null ? null : names.get(userId);
    }
}
