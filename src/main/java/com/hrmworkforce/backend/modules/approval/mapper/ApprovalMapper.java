package com.hrmworkforce.backend.modules.approval.mapper;

import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.StepResponse;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStep;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ApprovalMapper {

    @Mapping(target = "currentStepName", expression = "java(currentStepName(request))")
    ApprovalSummary toSummary(ApprovalRequest request);

    StepResponse toStep(ApprovalStep step);

    @Mapping(target = "userId", source = "approverUserId")
    @Mapping(target = "employeeId", source = "approverEmployeeId")
    ApproverResponse toApprover(ApprovalStepApprover approver);

    default String currentStepName(ApprovalRequest request) {
        return request.currentStep().map(ApprovalStep::getName).orElse(null);
    }
}
