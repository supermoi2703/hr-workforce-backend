package com.hrmworkforce.backend.modules.project;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * scripts/dev/demo-work-categories.sql chạy được sau demo-skills.sql, chạy lại không lỗi, và gắn đủ kỹ năng cho các nhóm.
 * Chạy trong transaction của test (rollback sau test).
 */
@Transactional
class DemoWorkCategoryScriptTest extends AbstractIntegrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void linksSkillsToTheSeededCategoriesIdempotently() {
        run("scripts/dev/demo-org.sql");
        run("scripts/dev/demo-accounts.sql");
        run("scripts/dev/demo-org-leads.sql");
        run("scripts/dev/demo-skills.sql");
        run("scripts/dev/demo-work-categories.sql");
        run("scripts/dev/demo-work-categories.sql");

        assertThat(jdbcTemplate.queryForObject("select count(*) from work_category_skills", Integer.class)).isEqualTo(14);
        assertThat(jdbcTemplate.queryForList("""
                select s.code || ':' || wcs.min_level from work_category_skills wcs
                join work_categories c on c.id = wcs.work_category_id join skills s on s.id = wcs.skill_id
                where c.code = 'API' order by s.code
                """, String.class)).containsExactly("JAVA:2", "SPRING_BOOT:2", "SQL:2");
        // Sửa lỗi không gắn kỹ năng cố định
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from work_category_skills wcs join work_categories c on c.id = wcs.work_category_id
                where c.code = 'BUG_FIX'
                """, Integer.class)).isZero();
    }

    /** Dùng kết nối của transaction test để mọi thay đổi rollback sau test; script có tiếng Việt nên đọc UTF-8. */
    private void run(String path) {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(new FileSystemResource(path), StandardCharsets.UTF_8));
    }
}
