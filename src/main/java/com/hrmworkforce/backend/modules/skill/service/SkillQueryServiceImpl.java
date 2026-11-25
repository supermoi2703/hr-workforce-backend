package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.dto.SkillCatalogEntry;
import com.hrmworkforce.backend.modules.skill.dto.SkillRequirement;
import com.hrmworkforce.backend.modules.skill.entity.Skill;
import com.hrmworkforce.backend.modules.skill.mapper.SkillMapper;
import com.hrmworkforce.backend.modules.skill.repository.EmployeeSkillRepository;
import com.hrmworkforce.backend.modules.skill.repository.SkillRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SkillQueryServiceImpl implements SkillQueryService {

    private final SkillRepository skillRepository;
    private final EmployeeSkillRepository employeeSkillRepository;
    private final EmployeeQueryService employeeQueryService;
    private final SkillMapper skillMapper;

    @Override
    public List<EmployeeSkillView> skillsOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return employeeSkillRepository.findAllOf(employeeId).stream().map(skillMapper::toView).toList();
    }

    @Override
    public Map<UUID, List<EmployeeSkillView>> skillsOf(Collection<UUID> employeeIds) {
        Objects.requireNonNull(employeeIds, "employeeIds");
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        return employeeSkillRepository.findAllByEmployeeIdIn(Set.copyOf(employeeIds)).stream()
                .map(skillMapper::toView)
                .collect(Collectors.groupingBy(EmployeeSkillView::employeeId, Collectors.toUnmodifiableList()));
    }

    @Override
    public Set<UUID> employeesMatching(List<SkillRequirement> requirements, boolean confirmedOnly) {
        Objects.requireNonNull(requirements, "requirements");
        if (requirements.isEmpty()) {
            return Set.of();
        }
        // Mỗi yêu cầu một truy vấn rồi lấy giao: số yêu cầu nhỏ (tối đa 10 qua API), dữ liệu ~1.000 người
        Set<UUID> matching = null;
        for (SkillRequirement requirement : requirements) {
            Set<UUID> ids = employeeSkillRepository.employeeIdsWith(
                    requirement.skillId(), requirement.minLevel(), confirmedOnly);
            if (matching == null) {
                matching = new HashSet<>(ids);
            } else {
                matching.retainAll(ids);
            }
            if (matching.isEmpty()) {
                return Set.of();
            }
        }
        return employeeQueryService.findByIds(matching).stream()
                .filter(employee -> employee.status() != EmployeeStatus.TERMINATED)
                .map(EmployeeSummary::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean skillExists(UUID skillId) {
        Objects.requireNonNull(skillId, "skillId");
        return skillRepository.findById(skillId).map(Skill::isActive).orElse(false);
    }

    @Override
    public List<SkillCatalogEntry> activeSkills() {
        return skillRepository.findAll().stream()
                .filter(Skill::isActive)
                .sorted(Comparator.comparing(Skill::getName, String.CASE_INSENSITIVE_ORDER))
                .map(s -> new SkillCatalogEntry(s.getId(), s.getCode(), s.getName(), s.getCategory(), s.getDescription()))
                .toList();
    }
}
