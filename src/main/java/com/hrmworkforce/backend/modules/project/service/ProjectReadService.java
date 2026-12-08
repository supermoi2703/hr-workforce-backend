package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectListItemResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.enums.ProjectStage;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import com.hrmworkforce.backend.modules.project.constant.ProjectConstants;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectSpecifications;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Đọc dự án cho API. Mọi nhân viên xem được thông tin chung của mọi dự án (giống danh bạ tổ chức); quyền
 * {@code project:read} kiểm tra ở controller.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectReadService {

    private final ProjectRepository projectRepository;
    private final ProjectResponses responses;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    /** @param mine true = chỉ dự án mình đang hoặc sắp tham gia; tài khoản chưa gắn hồ sơ thì rỗng */
    public PageResponse<ProjectListItemResponse> list(String keyword, ProjectStatus status, ProjectStage stage,
                                                      ProjectType type, UUID departmentId, UUID officeId,
                                                      boolean mine, Pageable pageable) {
        LocalDate today = today();
        Optional<UUID> me = currentUserProvider.employeeId();
        if (mine && me.isEmpty()) {
            return PageResponse.from(new PageImpl<ProjectListItemResponse>(List.of(), pageable, 0));
        }
        Specification<Project> filter = Stream.of(
                        ProjectSpecifications.keyword(keyword),
                        ProjectSpecifications.status(status),
                        ProjectSpecifications.stage(stage, today),
                        ProjectSpecifications.type(type),
                        ProjectSpecifications.department(departmentId),
                        ProjectSpecifications.office(officeId),
                        mine ? ProjectSpecifications.participant(me.orElseThrow(), today) : null)
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        Page<Project> page = projectRepository.findAll(filter, pageable);
        return PageResponse.from(new PageImpl<>(responses.listItems(page.getContent(), today), pageable,
                page.getTotalElements()));
    }

    public ProjectResponse get(UUID id) {
        return responses.detail(projectRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND)), today());
    }

    public ProjectResponse getByCode(String code) {
        return responses.detail(projectRepository.findByCode(ProjectConstants.normalizeCode(code))
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND)), today());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }
}
