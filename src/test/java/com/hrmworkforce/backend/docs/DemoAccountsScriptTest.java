package com.hrmworkforce.backend.docs;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * scripts/dev/demo-accounts.sql chạy được trên schema hiện tại, chạy lại không lỗi, và hash mật khẩu commit trong
 * file khớp Password123. Chạy trong transaction của test (rollback sau test).
 */
@Transactional
class DemoAccountsScriptTest extends AbstractIntegrationTest {

    private static final FileSystemResource SCRIPT = new FileSystemResource("scripts/dev/demo-accounts.sql");
    /** Hồ sơ có khóa ngoại tới bảng tổ chức (1.4): demo-org.sql phải chạy trước (đúng thứ tự trong hướng dẫn). */
    private static final FileSystemResource ORG_SCRIPT = new FileSystemResource("scripts/dev/demo-org.sql");

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void createsActiveDemoAccountsAndIsIdempotent() {
        runScript();
        runScript(); // chạy lại không lỗi, không tạo trùng

        List<Map<String, Object>> accounts = jdbcTemplate.queryForList("""
                select u.email::text as email, u.status, u.password_hash, r.code as role, e.office_id, e.team_id
                from users u
                join user_roles ur on ur.user_id = u.id
                join roles r on r.id = ur.role_id
                left join employees e on e.id = u.employee_id
                where u.email like '%@demo.local'
                order by u.email::text, r.code
                """);

        assertThat(accounts).extracting(a -> a.get("email") + ":" + a.get("role")).containsExactly(
                "admin@demo.local:ADMIN", "employee@demo.local:EMPLOYEE",
                "hr.company@demo.local:HR", "hr.company@demo.local:HR_COMPANY",
                "hr@demo.local:HR", "manager@demo.local:MANAGER");
        assertThat(accounts).allSatisfy(a -> {
            assertThat(a.get("status")).isEqualTo("ACTIVE");
            assertThat(passwordEncoder.matches("Password123", (String) a.get("password_hash"))).isTrue();
        });

        Map<String, Map<String, Object>> byEmail = new java.util.HashMap<>();
        accounts.forEach(a -> byEmail.put((String) a.get("email"), a));
        assertThat(byEmail.get("admin@demo.local").get("office_id")).isNull(); // Admin không có hồ sơ
        assertThat(byEmail.get("hr@demo.local").get("office_id")).isNotNull();
        assertThat(byEmail.get("manager@demo.local").get("team_id")).isNotNull()
                .isEqualTo(byEmail.get("employee@demo.local").get("team_id"));
        assertThat(jdbcTemplate.queryForObject("select count(*) from employees where work_email like '%@demo.local'",
                Integer.class)).isEqualTo(4);
    }

    @Test
    void linksExistingProfileInsteadOfCreatingADuplicate() {
        jdbcTemplate.update("""
                insert into employees (full_name, work_email, office_id, department_id, position_id,
                                       level, employment_type, status, hire_date)
                values ('Seeded HR', 'hr@demo.local', '00000000-0000-0000-0000-00000000d001',
                        '00000000-0000-0000-0000-00000000d002', '00000000-0000-0000-0000-00000000d003',
                        'SENIOR', 'FULL_TIME', 'ACTIVE', date '2024-03-01')
                """);

        runScript();

        assertThat(jdbcTemplate.queryForObject("""
                select e.full_name from users u join employees e on e.id = u.employee_id
                where u.email = 'hr@demo.local'
                """, String.class)).isEqualTo("Seeded HR");
    }

    /** Dùng kết nối của transaction test để mọi thay đổi rollback sau test. */
    private void runScript() {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(SCRIPT, StandardCharsets.UTF_8));
    }

    @BeforeEach
    void runOrgScript() {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(ORG_SCRIPT, StandardCharsets.UTF_8));
    }
}
