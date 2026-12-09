package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.skill.constant.SkillConstants;
import com.hrmworkforce.backend.modules.skill.dto.SkillRequirement;
import com.hrmworkforce.backend.modules.skill.dto.response.EmployeeSkillResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillSearchResultResponse;
import com.hrmworkforce.backend.modules.skill.entity.EmployeeSkill;
import com.hrmworkforce.backend.modules.skill.entity.Skill;
import com.hrmworkforce.backend.modules.skill.mapper.SkillMapper;
import com.hrmworkforce.backend.modules.skill.repository.EmployeeSkillRepository;
import com.hrmworkforce.backend.modules.skill.repository.SkillRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tìm nhân viên theo kỹ năng (API {@code /api/employee-skills/search}). Toàn công ty; quyền kiểm tra ở controller.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SkillSearchService {

    private final SkillQueryService skillQueryService;
    private final SkillRepository skillRepository;
    private final EmployeeSkillRepository employeeSkillRepository;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeAvatarService avatars;
    private final SkillMapper skillMapper;

    /**
     * Nhân viên đang làm việc đạt mọi yêu cầu, lọc thêm theo đơn vị (null = không lọc) và tên / mã, sắp theo họ tên.
     * Kỹ năng đã ngừng dùng vẫn tìm được khi chọn đích danh. Có từ khóa thì được bỏ trống yêu cầu: tìm một người theo tên
     * để mở kỹ năng của họ (kết quả không có {@code matchedSkills}).
     *
     * @param requirements dạng {@code CODE:minLevel} (thiếu mức → 1), 0–10 yêu cầu (0 chỉ khi có từ khóa), mỗi mã một lần
     * @param keyword      họ tên hoặc mã nhân viên, ít nhất 2 ký tự; null / trống = không lọc theo tên
     */
    public PageResponse<SkillSearchResultResponse> search(List<String> requirements, String keyword, UUID officeId,
                                                          UUID departmentId, UUID teamId, boolean confirmedOnly,
                                                          Pageable pageable) {
        String name = keyword == null ? "" : keyword.trim();
        if (!name.isEmpty() && name.length() < SkillConstants.MIN_SEARCH_KEYWORD) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Keyword needs at least " + SkillConstants.MIN_SEARCH_KEYWORD + " characters");
        }
        boolean byNameOnly = !name.isEmpty() && (requirements == null || requirements.isEmpty());
        Map<Skill, Integer> parsed = byNameOnly ? new LinkedHashMap<>() : parse(requirements);
        Set<UUID> matching;
        if (byNameOnly) {
            matching = employeeQueryService.idsMatching(name);
        } else {
            List<SkillRequirement> skillRequirements = parsed.entrySet().stream()
                    .map(entry -> new SkillRequirement(entry.getKey().getId(), entry.getValue()))
                    .toList();
            matching = new HashSet<>(skillQueryService.employeesMatching(skillRequirements, confirmedOnly));
            if (!name.isEmpty()) {
                matching.retainAll(employeeQueryService.idsMatching(name));
            }
        }

        List<EmployeeSummary> employees = employeeQueryService.findByIds(matching).stream()
                .filter(employee -> employee.status() != EmployeeStatus.TERMINATED)
                .filter(employee -> officeId == null || officeId.equals(employee.officeId()))
                .filter(employee -> departmentId == null || departmentId.equals(employee.departmentId()))
                .filter(employee -> teamId == null || teamId.equals(employee.teamId()))
                .sorted(Comparator.comparing(EmployeeSummary::fullName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(EmployeeSummary::id))
                .toList();

        int from = (int) Math.min(pageable.getOffset(), employees.size());
        int to = Math.min(from + pageable.getPageSize(), employees.size());
        List<EmployeeSummary> pageContent = employees.subList(from, to);
        if (pageContent.isEmpty()) {
            return PageResponse.from(new PageImpl<>(List.of(), pageable, employees.size()));
        }

        Map<UUID, Map<UUID, EmployeeSkill>> skillsByEmployee = employeeSkillRepository
                .findAllByEmployeeIdIn(pageContent.stream().map(EmployeeSummary::id).toList()).stream()
                .collect(Collectors.groupingBy(EmployeeSkill::getEmployeeId,
                        Collectors.toMap(es -> es.getSkill().getId(), Function.identity())));

        // Ảnh: một lần ký cho trang kết quả (tên đã hiện cho người có skill:read, ảnh đi cùng tên)
        Map<UUID, String> avatarUrls = avatars.urlsOf(pageContent.stream().map(EmployeeSummary::id).toList());
        List<SkillSearchResultResponse> content = pageContent.stream()
                .map(employee -> toResult(employee, parsed.keySet(),
                        skillsByEmployee.getOrDefault(employee.id(), Map.of()), avatarUrls.get(employee.id())))
                .toList();
        return PageResponse.from(new PageImpl<>(content, pageable, employees.size()));
    }

    private SkillSearchResultResponse toResult(EmployeeSummary employee, Set<Skill> required,
                                               Map<UUID, EmployeeSkill> skills, String avatarUrl) {
        List<EmployeeSkillResponse> matched = required.stream()
                .map(skill -> skills.get(skill.getId()))
                .filter(Objects::nonNull)
                .map(skillMapper::toResponse)
                .toList();
        return new SkillSearchResultResponse(employee.id(), employee.employeeCode(), employee.fullName(),
                employee.officeId(), employee.departmentId(), employee.teamId(), employee.positionId(),
                employee.level(), matched, avatarUrl);
    }

    /** Giữ thứ tự yêu cầu (LinkedHashMap). */
    private Map<Skill, Integer> parse(List<String> requirements) {
        if (requirements == null || requirements.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "At least one skill requirement is needed");
        }
        if (requirements.size() > SkillConstants.MAX_SEARCH_REQUIREMENTS) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "At most " + SkillConstants.MAX_SEARCH_REQUIREMENTS + " skill requirements are allowed");
        }
        Map<String, Integer> levels = new LinkedHashMap<>();
        for (String requirement : requirements) {
            String[] parts = requirement.split(":", -1);
            if (parts.length > 2 || parts[0].isBlank()) {
                throw invalid(requirement);
            }
            String code = SkillConstants.normalizeCode(parts[0]);
            int level = parts.length == 2 ? parseLevel(parts[1], requirement) : SkillConstants.MIN_LEVEL;
            if (levels.putIfAbsent(code, level) != null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Skill " + code + " is required twice");
            }
        }
        Map<String, Skill> skills = skillRepository.findAllByCodeIn(levels.keySet()).stream()
                .collect(Collectors.toMap(Skill::getCode, Function.identity()));
        List<String> unknown = levels.keySet().stream().filter(code -> !skills.containsKey(code)).toList();
        if (!unknown.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Unknown skill code(s): " + unknown);
        }
        Map<Skill, Integer> parsed = new LinkedHashMap<>();
        levels.forEach((code, level) -> parsed.put(skills.get(code), level));
        return parsed;
    }

    private static int parseLevel(String value, String requirement) {
        try {
            int level = Integer.parseInt(value.trim());
            if (level < SkillConstants.MIN_LEVEL || level > SkillConstants.MAX_LEVEL) {
                throw invalid(requirement);
            }
            return level;
        } catch (NumberFormatException ex) {
            throw invalid(requirement);
        }
    }

    private static BusinessException invalid(String requirement) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR,
                "Invalid requirement '" + requirement + "', expected CODE or CODE:level with level 1-5");
    }
}
