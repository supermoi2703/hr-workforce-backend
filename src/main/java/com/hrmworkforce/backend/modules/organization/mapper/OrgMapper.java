package com.hrmworkforce.backend.modules.organization.mapper;

import com.hrmworkforce.backend.modules.organization.dto.response.DepartmentResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OfficeResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.PositionResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.TeamResponse;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Office;
import com.hrmworkforce.backend.modules.organization.entity.Position;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface OrgMapper {

    OfficeResponse toResponse(Office office);

    DepartmentResponse toResponse(Department department);

    /** Team phải được nạp kèm phòng ban (TeamRepository dùng EntityGraph). */
    @Mapping(target = "departmentId", source = "department.id")
    @Mapping(target = "departmentCode", source = "department.code")
    @Mapping(target = "departmentName", source = "department.name")
    TeamResponse toResponse(Team team);

    PositionResponse toResponse(Position position);
}
