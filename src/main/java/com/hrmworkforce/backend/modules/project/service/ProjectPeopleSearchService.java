package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.organization.service.OrgChartService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectPersonOptionResponse;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Ô chọn người của khu dự án. Dự án cắt ngang sơ đồ tổ chức nên phải tìm được người phòng khác, trong khi cây tổ chức chỉ
 * cho nhân viên thường thấy phòng mình. Để không biến ô chọn thành danh bạ toàn công ty:
 * <ul>
 *     <li>chỉ người đang chọn người cho dự án mới gọi được: {@code project:manage}, giám đốc, trưởng phòng, người đang
 *     (hoặc sắp) làm PM của ít nhất một dự án;</li>
 *     <li>phải gõ ít nhất {@value #MIN_KEYWORD_LENGTH} ký tự, trả tối đa {@value #MAX_RESULTS} người, chỉ cột danh bạ.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectPeopleSearchService {

    static final int MIN_KEYWORD_LENGTH = 2;
    static final int MAX_RESULTS = 10;

    private final CurrentUserProvider currentUserProvider;
    private final OrgQueryService orgQueryService;
    private final OrgChartService orgChartService;
    private final ProjectMemberRepository memberRepository;

    /**
     * @param keyword mã nhân viên hoặc một phần họ tên
     * @throws BusinessException {@code FORBIDDEN} nếu người gọi không chọn người cho dự án nào;
     *                           {@code VALIDATION_ERROR} nếu từ khóa ngắn hơn {@value #MIN_KEYWORD_LENGTH} ký tự
     */
    public List<ProjectPersonOptionResponse> search(String keyword) {
        if (!canPickPeople()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        String trimmed = keyword == null ? "" : keyword.trim();
        if (trimmed.length() < MIN_KEYWORD_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "keyword needs at least " + MIN_KEYWORD_LENGTH + " characters");
        }
        return orgChartService.searchDirectory(trimmed, MAX_RESULTS).stream()
                .map(member -> new ProjectPersonOptionResponse(member.id(), member.employeeCode(), member.fullName(),
                        member.position(), member.department(), member.avatarUrl()))
                .toList();
    }

    private boolean canPickPeople() {
        if (currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE)) {
            return true;
        }
        Optional<UUID> me = currentUserProvider.employeeId();
        if (me.isEmpty()) {
            return false;
        }
        return me.equals(orgQueryService.directorId())
                || !orgQueryService.departmentsHeadedBy(me.get()).isEmpty()
                || memberRepository.existsByEmployeeIdAndRoleAndToDateIsNull(me.get(), ProjectRole.PM);
    }
}
