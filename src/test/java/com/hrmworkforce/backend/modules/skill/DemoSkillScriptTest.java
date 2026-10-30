package com.hrmworkforce.backend.modules.skill;

import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * scripts/dev/demo-skills.sql chạy được sau các script demo khác, chạy lại không lỗi, và tạo đủ ba trạng thái kỹ năng.
 * Chạy trong transaction của test (rollback sau test).
 */
@Transactional
class DemoSkillScriptTest extends AbstractIntegrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private SkillQueryService skillQueryService;

    @Test
    void seedsTheCatalogAndDemoSkillsIdempotently() {
        run("scripts/dev/demo-org.sql");
        run("scripts/dev/demo-accounts.sql");
        run("scripts/dev/demo-org-leads.sql");
        run("scripts/dev/demo-skills.sql");
        int skills = jdbcTemplate.queryForObject("select count(*) from skills", Integer.class);
        run("scripts/dev/demo-skills.sql");

        assertThat(skills).isGreaterThanOrEqualTo(40);
        assertThat(jdbcTemplate.queryForObject("select count(*) from skills", Integer.class)).isEqualTo(skills);
        assertThat(jdbcTemplate.queryForObject("select count(*) from employee_skills", Integer.class)).isEqualTo(6);

        UUID employee = employeeId("employee@demo.local");
        UUID manager = employeeId("manager@demo.local");
        assertThat(skillQueryService.skillsOf(employee))
                .extracting(EmployeeSkillView::skillCode, EmployeeSkillView::level, EmployeeSkillView::confirmed)
                .containsExactlyInAnyOrder(
                        tuple("JAVA", 3, true),
                        tuple("SPRING_BOOT", 3, false),
                        tuple("POSTGRESQL", 3, true));
        assertThat(jdbcTemplate.queryForObject("""
                select confirmed_by_employee_id from employee_skills es join skills s on s.id = es.skill_id
                where es.employee_id = ? and s.code = 'POSTGRESQL'
                """, UUID.class, employee)).isEqualTo(manager);
    }

    private UUID employeeId(String workEmail) {
        return jdbcTemplate.queryForObject("select id from employees where work_email = ?", UUID.class, workEmail);
    }

    /** Dùng kết nối của transaction test để mọi thay đổi rollback sau test; script có tiếng Việt nên đọc UTF-8. */
    private void run(String path) {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(new FileSystemResource(path), StandardCharsets.UTF_8));
    }
}
