package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {

    Optional<ProjectMember> findByProjectIdAndEmployeeIdAndLeftOnIsNull(UUID projectId, UUID employeeId);

    List<ProjectMember> findByProjectIdAndLeftOnIsNull(UUID projectId);

    List<ProjectMember> findByProjectIdInAndLeftOnIsNull(Collection<UUID> projectIds);

    List<ProjectMember> findByProjectIdInAndEmployeeIdAndLeftOnIsNull(Collection<UUID> projectIds, UUID employeeId);

    @Query("""
            select m.employeeId as employeeId, sum(m.allocationPercent) as total
            from ProjectMember m, Project p
            where m.projectId = p.id and m.leftOn is null and p.status = 'ACTIVE' and m.employeeId in :ids
            group by m.employeeId
            """)
    List<AllocationTotal> allocationTotals(@Param("ids") Collection<UUID> employeeIds);

    interface AllocationTotal {
        UUID getEmployeeId();

        Long getTotal();
    }
}
