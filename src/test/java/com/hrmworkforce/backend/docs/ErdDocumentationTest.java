package com.hrmworkforce.backend.docs;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Chống lệch ERD: mọi bảng mà migration tạo ra phải được vẽ (dạng {@code ten_bang {}}) trong một khối
 * Mermaid erDiagram của docs/07. Thêm bảng mà quên cập nhật ERD thì test này đỏ.
 */
class ErdDocumentationTest extends AbstractIntegrationTest {

    static final Path ERD_FILE = Path.of("docs", "07-bang-va-ham-dung-chung.md");

    private static final Pattern MERMAID_BLOCK = Pattern.compile("```mermaid\\s*\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern ENTITY = Pattern.compile("(?m)^\\s*([a-z][a-z0-9_]*)\\s*\\{");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void everyTableIsDrawnInTheErd() throws IOException {
        List<String> tables = jdbcTemplate.queryForList("""
                select table_name from information_schema.tables
                where table_schema = 'public' and table_type = 'BASE TABLE' and table_name <> 'flyway_schema_history'
                order by table_name
                """, String.class);

        Set<String> drawn = drawnEntities(Files.readString(ERD_FILE, StandardCharsets.UTF_8));

        assertThat(tables).isNotEmpty();
        assertThat(drawn)
                .as("Bảng chưa có trong ERD — thêm vào một sơ đồ erDiagram ở %s", ERD_FILE)
                .containsAll(tables);
    }

    static Set<String> drawnEntities(String markdown) {
        Set<String> entities = new HashSet<>();
        Matcher block = MERMAID_BLOCK.matcher(markdown);
        while (block.find()) {
            String diagram = block.group(1);
            if (!diagram.stripLeading().startsWith("erDiagram")) {
                continue;
            }
            Matcher entity = ENTITY.matcher(diagram);
            while (entity.find()) {
                entities.add(entity.group(1));
            }
        }
        return entities;
    }
}
