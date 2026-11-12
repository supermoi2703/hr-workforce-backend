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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** scripts/dev/demo-announcements.sql chạy được sau các script demo trước đó và chạy lại không tạo trùng. */
@Transactional
class DemoAnnouncementsScriptTest extends AbstractIntegrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsSixSampleAnnouncementsOfEveryKindAndIsIdempotent() {
        run("scripts/dev/demo-org.sql");
        run("scripts/dev/demo-accounts.sql");
        run("scripts/dev/demo-announcements.sql");
        run("scripts/dev/demo-announcements.sql");

        assertThat(jdbcTemplate.queryForList("""
                select status || ':' || audience_type || ':' || pinned from announcements
                where id::text like '00000000-0000-0000-0000-0000000a%' order by id
                """, String.class)).containsExactly(
                "PUBLISHED:COMPANY:true", "PUBLISHED:COMPANY:false", "PUBLISHED:OFFICE:false",
                "PUBLISHED:DEPARTMENT:false", "DRAFT:OFFICE:false", "REMOVED:COMPANY:false");

        // Nháp chưa có ngày đăng; bài đã đăng và đã gỡ có ngày đăng và người đăng (hr.company@demo.local)
        List<String> unpublished = jdbcTemplate.queryForList(
                "select title from announcements where status = 'DRAFT' and published_at is not null", String.class);
        assertThat(unpublished).isEmpty();
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from announcements
                where status in ('PUBLISHED', 'REMOVED') and (published_at is null or published_by is null)
                """, Integer.class)).isZero();
    }

    /** Dùng kết nối của transaction test để mọi thay đổi rollback sau test. */
    private void run(String path) {
        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource),
                new EncodedResource(new FileSystemResource(path), StandardCharsets.UTF_8));
    }
}
