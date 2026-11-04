package com.hrmworkforce.backend.modules.skill.mapper;

import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.dto.response.EmployeeSkillResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillResponse;
import com.hrmworkforce.backend.modules.skill.entity.EmployeeSkill;
import com.hrmworkforce.backend.modules.skill.entity.Skill;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface SkillMapper {

    SkillResponse toResponse(Skill skill);

    /** EmployeeSkill phải được nạp kèm kỹ năng (repository dùng EntityGraph). */
    @Mapping(target = "skillId", source = "skill.id")
    @Mapping(target = "skillCode", source = "skill.code")
    @Mapping(target = "skillName", source = "skill.name")
    @Mapping(target = "category", source = "skill.category")
    @Mapping(target = "skillActive", source = "skill.active")
    @Mapping(target = "level", expression = "java(employeeSkill.effectiveLevel())")
    @Mapping(target = "confirmedByName", ignore = true) // EmployeeSkillService điền (cần tra hồ sơ)
    EmployeeSkillResponse toResponse(EmployeeSkill employeeSkill);

    @Mapping(target = "skillId", source = "skill.id")
    @Mapping(target = "skillCode", source = "skill.code")
    @Mapping(target = "skillName", source = "skill.name")
    @Mapping(target = "category", source = "skill.category")
    @Mapping(target = "skillActive", source = "skill.active")
    @Mapping(target = "level", expression = "java(employeeSkill.effectiveLevel())")
    EmployeeSkillView toView(EmployeeSkill employeeSkill);
}
