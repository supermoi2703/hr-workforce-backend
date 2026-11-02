package com.hrmworkforce.backend.modules.skill.repository;

import com.hrmworkforce.backend.modules.skill.entity.Skill;
import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SkillRepository extends JpaRepository<Skill, UUID> {

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    List<Skill> findAllByCodeIn(Collection<String> codes);

    /**
     * Danh mục cho ô chọn và trang quản trị, sắp theo nhóm rồi tên. {@code category} null → mọi nhóm;
     * {@code keyword} null → không lọc, nếu có thì là mẫu LIKE viết thường so với mã hoặc tên: đã kèm %, ký tự
     * {@code % _ !} của người dùng escape bằng {@code !}.
     */
    @Query("""
            select s from Skill s
            where (:includeInactive = true or s.active = true)
              and (:category is null or s.category = :category)
              and (:keyword is null or lower(s.code) like :keyword escape '!' or lower(s.name) like :keyword escape '!')
            order by s.category, s.name
            """)
    List<Skill> search(@Param("includeInactive") boolean includeInactive, @Param("category") SkillCategory category,
                       @Param("keyword") String keyword);
}
