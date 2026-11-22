package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {

    List<ProjectMember> findAllByProjectId(UUID projectId);

    List<ProjectMember> findAllByProjectIdInAndRole(Collection<UUID> projectIds, ProjectRole role);

    Optional<ProjectMember> findByProjectIdAndRoleAndToDateIsNull(UUID projectId, ProjectRole role);

    Optional<ProjectMember> findByProjectIdAndEmployeeIdAndToDateIsNull(UUID projectId, UUID employeeId);

    /** Đang (hoặc sắp) giữ vai trò này ở ít nhất một dự án: dòng chưa kết thúc. */
    boolean existsByEmployeeIdAndRoleAndToDateIsNull(UUID employeeId, ProjectRole role);

    /** Dòng có hiệu lực đúng ngày {@code day}. */
    @Query("""
            select m from ProjectMember m
            where m.projectId = :projectId and m.employeeId = :employeeId
              and m.fromDate <= :day and (m.toDate is null or m.toDate >= :day)
            """)
    List<ProjectMember> findEffective(@Param("projectId") UUID projectId, @Param("employeeId") UUID employeeId,
                                      @Param("day") LocalDate day);

    /** Dòng chưa kết thúc tính tới hôm nay của một người trên các dự án (gồm cả dòng bắt đầu sau hôm nay). */
    @Query("""
            select m from ProjectMember m
            where m.projectId in :projectIds and m.employeeId = :employeeId
              and (m.toDate is null or m.toDate >= :today)
            """)
    List<ProjectMember> findCurrent(@Param("projectIds") Collection<UUID> projectIds,
                                    @Param("employeeId") UUID employeeId, @Param("today") LocalDate today);

    /** Số người chưa rời từng dự án. */
    @Query("""
            select m.projectId as projectId, count(distinct m.employeeId) as total from ProjectMember m
            where m.projectId in :projectIds and (m.toDate is null or m.toDate >= :today)
            group by m.projectId
            """)
    List<ProjectHeadcount> countCurrent(@Param("projectIds") Collection<UUID> projectIds,
                                        @Param("today") LocalDate today);

    /** PM trong [from, to] của các dự án còn chạy mà {@code employeeId} là thành viên trong [from, to]. */
    @Query("""
            select distinct pm.employeeId from ProjectMember m, ProjectMember pm, Project p
            where m.employeeId = :employeeId and m.role = :memberRole
              and m.fromDate <= :to and (m.toDate is null or m.toDate >= :from)
              and pm.projectId = m.projectId and pm.role = :pmRole
              and pm.fromDate <= :to and (pm.toDate is null or pm.toDate >= :from)
              and p.id = m.projectId and p.status = :status
              and pm.employeeId <> :employeeId
            """)
    Set<UUID> findManagersOfMember(@Param("employeeId") UUID employeeId, @Param("from") LocalDate from,
                                   @Param("to") LocalDate to, @Param("memberRole") ProjectRole memberRole,
                                   @Param("pmRole") ProjectRole pmRole, @Param("status") ProjectStatus status);

    /** Mọi dòng của một người giao với [from, to]. */
    @Query("""
            select m from ProjectMember m
            where m.employeeId = :employeeId and m.fromDate <= :to and (m.toDate is null or m.toDate >= :from)
            order by m.fromDate
            """)
    List<ProjectMember> findOverlapping(@Param("employeeId") UUID employeeId, @Param("from") LocalDate from,
                                        @Param("to") LocalDate to);

    /**
     * Mọi dòng PM và thành viên (không tính người quan sát) của nhiều người giao với [from, to]: dashboard đọc một lần
     * thay vì từng người.
     */
    @Query("""
            select m from ProjectMember m
            where m.employeeId in :employeeIds and m.role <> com.hrmworkforce.backend.modules.project.enums.ProjectRole.OBSERVER
              and m.fromDate <= :to and (m.toDate is null or m.toDate >= :from)
            order by m.employeeId, m.fromDate
            """)
    List<ProjectMember> findOverlappingWorkers(@Param("employeeIds") Collection<UUID> employeeIds,
                                               @Param("from") LocalDate from, @Param("to") LocalDate to);

    interface ProjectHeadcount {
        UUID getProjectId();

        long getTotal();
    }
}
