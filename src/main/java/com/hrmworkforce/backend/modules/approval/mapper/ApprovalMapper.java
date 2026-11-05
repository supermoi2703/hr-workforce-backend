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

/**
 * {@code names}: tên tra trước một lần cho cả trang / cả chi tiết ({@link ApprovalNames}) để không truy vấn theo từng dòng.
 */
@Mapper(componentModel = "spring")
public interface ApprovalMapper {

    @Mapping(target = "currentStepName", expression = "java(currentStepName(request))")
    @Mapping(target = "requesterName", expression = "java(names.user(request.getRequesterUserId()))")
    @Mapping(target = "subjectName", expression = "java(names.employee(request.getSubjectEmployeeId()))")
    ApprovalSummary toSummary(ApprovalRequest request, @Context ApprovalNames names);

    /** Không kèm tên (requesterName / subjectName = null): cho chỗ không hiện tên, vd kết quả submit trả về module gốc. */
    default ApprovalSummary toSummary(ApprovalRequest request) {
        return toSummary(request, ApprovalNames.EMPTY);
    }

    StepResponse toStep(ApprovalStep step, @Context ApprovalNames names);

    @Mapping(target = "userId", source = "approverUserId")
    @Mapping(target = "employeeId", source = "approverEmployeeId")
    @Mapping(target = "displayName", expression = "java(names.user(approver.getApproverUserId()))")
    ApproverResponse toApprover(ApprovalStepApprover approver, @Context ApprovalNames names);

    default String currentStepName(ApprovalRequest request) {
        return request.currentStep().map(ApprovalStep::getName).orElse(null);
    }
}
