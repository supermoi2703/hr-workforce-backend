package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.ai.AllocationAssistantService;
import com.hrmworkforce.backend.modules.project.ai.TaskProfileService;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantAnswer;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantRequest;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantStatus;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.TaskProfileRequest;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.TaskProfileResponse;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// Trợ lý phân bổ AI (workload bước 6, README module project mục 7.6). Quyền theo từng dự án kiểm trong service.
@Tag(name = "Allocation AI assistant")
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('" + PermissionCodes.PROJECT_READ + "')")
public class AllocationAiController {

    private final TaskProfileService profileService;
    private final AllocationAssistantService assistantService;

    @Operation(summary = "Whether the AI assistant is on (feature flag and LLM key), so the UI can show or hide it")
    @GetMapping("/api/allocation-assistant/status")
    public ApiResponse<AssistantStatus> status() {
        return ApiResponse.ok(profileService.status());
    }

    @Operation(summary = "Guess the work category and the needed skills (with levels) from a task title and "
            + "description. Only catalog items are returned. The LLM picks among the closest catalog items; when it "
            + "fails, the result comes from search alone (source SEARCH_ONLY). Needs the right to create or edit "
            + "tasks. 503 FEATURE_DISABLED when the assistant is off, 429 when called too often")
    @PostMapping("/api/projects/{projectId}/ai/task-profile")
    public ApiResponse<TaskProfileResponse> taskProfile(@PathVariable UUID projectId,
                                                        @Valid @RequestBody TaskProfileRequest request) {
        return ApiResponse.ok(profileService.profile(projectId, request));
    }

    @Operation(summary = "Ask the allocation assistant a question in natural language (usually Vietnamese). The LLM "
            + "only turns the question into conditions; people, load and reasons come from the rule based core. "
            + "Kinds: PEOPLE (suggestions for an existing task or for work not created yet), TEAM (weekly load of "
            + "the people in the project), RISKS (open tasks that may be late), CLARIFY, UNSUPPORTED. Needs the "
            + "right to edit any task of the project. 503 FEATURE_DISABLED / AI_SERVICE_UNAVAILABLE, 429 when "
            + "asked too often")
    @PostMapping("/api/projects/{projectId}/ai/assistant")
    public ApiResponse<AssistantAnswer> ask(@PathVariable UUID projectId,
                                            @Valid @RequestBody AssistantRequest request) {
        return ApiResponse.ok(assistantService.ask(projectId, request));
    }
}
