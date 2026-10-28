package com.hrmworkforce.backend.modules.organization;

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
 * scripts/dev/demo-org.sql chạy được trên schema hiện tại, chạy lại không lỗi, và tạo đúng các id cố định mà
 * scripts/dev/demo-accounts.sql dùng. Chạy trong transaction của test (rollback sau test).
 */
@Transactional
class DemoOrgScriptTest extends AbstractIntegrationTest {

    private static final FileSystemResource SCRIPT = new FileSystemResource("scripts/dev/demo-org.sql");

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsTheFixedDemoUnitsAndIsIdempotent() {
        runScript();
        runScript(); // chạy lại không lỗi, không tạo trùng

        assertThat(idsOf("offices")).isEqualTo("00000000-0000-0000-0000-00000000d001");
        assertThat(idsOf("departments")).isEqualTo("00000000-0000-0000-0000-00000000d002");
        assertThat(idsOf("positions")).isEqualTo("00000000-0000-0000-0000-00000000d003");
        assertThat(idsOf("teams")).isEqualTo("00000000-0000-0000-0000-00000000d004");
        assertThat(jdbcTemplate.queryForObject("select department_id::text from teams where code = 'DEMO'",
                String.class)).isEqualTo("00000000-0000-0000-0000-00000000d002");
        assertThat(jdbcTemplate.queryForObject("""
                select bool_and(active) from (
                    select active from offices where code = 'DEMO' union all
                    select active from departments where code = 'DEMO' union all
                    select active from teams where code = 'DEMO' union all
                    select active from positions where code = 'DEMO') units
                """, Boolean.class)).isTrue();
    }

    /** Id của các dòng mã DEMO, nối bằng dấu phẩy (chỉ được có một dòng). */
    private String idsOf(String table) {
        return jdbcTemplate.queryForObject(
                "select string_agg(id::text, ',') from " + table + " where code = 'DEMO'", String.class);
    }

    /** Dùng kết nối của transaction test để mọi thay đổi rollback sau test. */
    private void runScript() {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(SCRIPT, StandardCharsets.UTF_8));
    }
}
