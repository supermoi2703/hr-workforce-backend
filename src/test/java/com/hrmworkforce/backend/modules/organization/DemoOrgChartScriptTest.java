package com.hrmworkforce.backend.modules.organization;

import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * scripts/dev/demo-org-chart.sql (công ty mẫu cho màn hình /organization) chạy được trên schema hiện tại, chạy lại không
 * lỗi, và dựng đúng cây tổ chức. Giữ cho script không hỏng âm thầm khi schema đổi (vd thêm khóa ngoại employees → bảng
 * tổ chức).
 * <p>
 * Script có BEGIN / COMMIT cho lúc chạy bằng psql; test bỏ hai dòng đó để mọi thay đổi nằm trong transaction của test
 * và rollback sau test (nếu không, COMMIT sẽ để lại dữ liệu mẫu làm hỏng test khác dùng cùng mã đơn vị).
 */
@Transactional
class DemoOrgChartScriptTest extends AbstractIntegrationTest {

    private static final Path SCRIPT = Path.of("scripts/dev/demo-org-chart.sql");
    private static final Pattern TRANSACTION_CONTROL = Pattern.compile("(?im)^\\s*(BEGIN|COMMIT)\\s*;\\s*$");

    private static final String DIRECTOR = employee(1);
    private static final String CHI = employee(10);
    private static final String BINH = employee(12);
    private static final String AN = employee(13);

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private OrgQueryService orgQueryService;
    @Autowired
    private TestUserFactory users;

    @Test
    void buildsTheSampleCompanyAndIsIdempotent() throws IOException {
        runScript();
        runScript(); // chạy lại không lỗi, không tạo trùng

        assertThat(count("select count(*) from offices where id::text like '00000000-0000-0000-00c1-%'")).isEqualTo(3);
        assertThat(count("select count(*) from departments where id::text like '00000000-0000-0000-00c2-%'"))
                .isEqualTo(5);
        assertThat(count("select count(*) from teams where id::text like '00000000-0000-0000-00c3-%'")).isEqualTo(6);
        assertThat(count("select count(*) from positions where id::text like '00000000-0000-0000-00c4-%'"))
                .isEqualTo(9);
        assertThat(count("select count(*) from employees where id::text like '00000000-0000-0000-00c5-%'"))
                .isEqualTo(40);
        assertThat(count("""
                select count(*) from employees
                where id::text like '00000000-0000-0000-00c5-%' and status <> 'TERMINATED'
                """)).isEqualTo(39);
        assertThat(jdbcTemplate.queryForObject("select is_executive from departments where code = 'BGD'",
                Boolean.class)).isTrue();
        assertThat(jdbcTemplate.queryForObject("select head_employee_id from departments where code = 'KT'",
                UUID.class)).as("Kế toán chưa có trưởng").isNull();
        assertThat(jdbcTemplate.queryForObject("select lead_employee_id from teams where code = 'MOBILE'",
                UUID.class)).as("Team Mobile chưa có trưởng").isNull();
    }

    @Test
    void reportingLineFollowsTheOrgRules() throws IOException {
        runScript();

        assertThat(orgQueryService.managerOf(UUID.fromString(AN))).contains(UUID.fromString(BINH));
        assertThat(orgQueryService.managerOf(UUID.fromString(BINH))).contains(UUID.fromString(CHI));
        assertThat(orgQueryService.managerOf(UUID.fromString(CHI))).contains(UUID.fromString(DIRECTOR));
        assertThat(orgQueryService.managerOf(UUID.fromString(DIRECTOR))).isEmpty();
    }

    @Test
    void linksExistingSampleAccountsAndRefreshesPositionNamesOnRerun() throws IOException {
        users.create("employee@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        runScript();
        assertThat(jdbcTemplate.queryForObject("select employee_id::text from users where email = 'employee@test.com'",
                String.class)).isEqualTo(AN);

        jdbcTemplate.update("update positions set name = 'Tên cũ' where code = 'TN'");
        runScript();
        assertThat(jdbcTemplate.queryForObject("select name from positions where code = 'TN'", String.class))
                .isEqualTo("Trưởng team");
    }

    private Integer count(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class);
    }

    /** Chạy script (bỏ BEGIN / COMMIT) bằng kết nối của transaction test để rollback sau test. */
    private void runScript() throws IOException {
        String sql = TRANSACTION_CONTROL.matcher(Files.readString(SCRIPT, StandardCharsets.UTF_8)).replaceAll("");
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
    }

    private static String employee(int n) {
        return "00000000-0000-0000-00c5-%012d".formatted(n);
    }
}
