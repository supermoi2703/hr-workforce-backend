package com.hrmworkforce.backend.modules.skill.repository;

import com.hrmworkforce.backend.modules.skill.entity.EmployeeSkill;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EmployeeSkillRepository extends JpaRepository<EmployeeSkill, UUID> {

    @EntityGraph(attributePaths = "skill")
    Optional<EmployeeSkill> findByEmployeeIdAndSkillId(UUID employeeId, UUID skillId);

    /** Kỹ năng của một người, sắp theo nhóm rồi tên kỹ năng. */
    @EntityGraph(attributePaths = "skill")
    @Query("select es from EmployeeSkill es where es.employeeId = :employeeId order by es.skill.category, es.skill.name")
    List<EmployeeSkill> findAllOf(@Param("employeeId") UUID employeeId);

    @EntityGraph(attributePaths = "skill")
    List<EmployeeSkill> findAllByEmployeeIdIn(Collection<UUID> employeeIds);

    /**
     * Nhân viên có kỹ năng này với mức hiệu lực (đã chốt nếu có, không thì tự khai) từ {@code minLevel} trở lên;
     * {@code confirmedOnly} = chỉ tính dòng đã được xác nhận.
     */
    @Query("""
            select es.employeeId from EmployeeSkill es
            where es.skill.id = :skillId
              and coalesce(es.confirmedLevel, es.selfLevel) >= :minLevel
              and (:confirmedOnly = false or es.confirmedLevel is not null)
            """)
    Set<UUID> employeeIdsWith(@Param("skillId") UUID skillId, @Param("minLevel") int minLevel,
                              @Param("confirmedOnly") boolean confirmedOnly);

    /** Nhân viên có ít nhất một kỹ năng chờ xác nhận. */
    @Query("select distinct es.employeeId from EmployeeSkill es where es.confirmedLevel is null")
    Set<UUID> employeeIdsWithPending();

    /** Kỹ năng chờ xác nhận của các nhân viên này, cũ nhất trước. */
    @EntityGraph(attributePaths = "skill")
    @Query("""
            select es from EmployeeSkill es
            where es.confirmedLevel is null and es.employeeId in :employeeIds
            order by es.updatedAt asc, es.id asc
            """)
    Page<EmployeeSkill> findPending(@Param("employeeIds") Collection<UUID> employeeIds, Pageable pageable);
}
