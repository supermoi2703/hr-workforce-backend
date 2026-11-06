package com.hrmworkforce.backend.docs;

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

/** scripts/dev/demo-contracts.sql chạy được sau các script demo trước đó và chạy lại không tạo trùng. */
@Transactional
class DemoContractsScriptTest extends AbstractIntegrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsOneContractPerDemoProfileAndIsIdempotent() {
        run("scripts/dev/demo-org.sql");
        run("scripts/dev/demo-accounts.sql");
        run("scripts/dev/demo-contracts.sql");
        run("scripts/dev/demo-contracts.sql");

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from employment_contracts where contract_number like 'DEMO-HD-%'", Integer.class))
                .isEqualTo(4);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from contract_salaries s
                join employment_contracts c on c.id = s.contract_id where c.contract_number like 'DEMO-HD-%'
                """, Integer.class)).isEqualTo(4);
    }

    /** Dùng kết nối của transaction test để mọi thay đổi rollback sau test. */
    private void run(String path) {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(new FileSystemResource(path), StandardCharsets.UTF_8));
    }
}
