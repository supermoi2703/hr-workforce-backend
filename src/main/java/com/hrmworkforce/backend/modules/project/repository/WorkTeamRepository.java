package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.WorkTeam;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface WorkTeamRepository extends JpaRepository<WorkTeam, UUID> {

    boolean existsByCode(String code);

    @Query("""
            select t from WorkTeam t
            where lower(t.code) like :pattern or lower(t.name) like :pattern
            order by t.active desc, t.name
            """)
    List<WorkTeam> search(@Param("pattern") String pattern);
}
