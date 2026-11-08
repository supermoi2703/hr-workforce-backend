package com.hrmworkforce.backend.modules.audit;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phần điền dữ liệu cũ của migration V20261108_1: chạy lại đúng các câu lệnh đó trên dòng audit kiểu cũ (chưa có
 * subject). Tắt trigger chỉ ghi thêm bằng SET LOCAL, chỉ có hiệu lực trong transaction của test. Không dùng
 * ALTER TABLE: lệnh đó giữ khóa bảng tới hết transaction, làm bước xóa audit_logs sau mỗi test chờ mãi.
 */
@Transactional
class AuditSubjectBackfillTest extends AbstractIntegrationTest {

    private static final Path MIGRATION =
            Path.of("src", "main", "resources", "db", "migration", "V20261108_1__audit_subject_employee.sql");

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TestEmployeeFactory employees;

    @Test
    void fillsTheEmployeeOfOldRows() throws IOException {
        UUID employee = employees.create("backfill.an@test.com", null, UUID.randomUUID()).getId();
        UUID deletedContract = UUID.randomUUID();
        insert("EMPLOYEE_UPDATED", "ADMINISTRATION", "EMPLOYEE", employee.toString(), "{}");
        insert("CONTRACT_CREATED", "ADMINISTRATION", "CONTRACT", deletedContract.toString(),
                "{\"employeeId\": \"" + employee + "\"}");
        insert("CONTRACT_DELETED", "ADMINISTRATION", "CONTRACT", deletedContract.toString(), "{}");
        insert("LOGIN_SUCCESS", "AUTHENTICATION", "USER", UUID.randomUUID().toString(), "{}");

        jdbcTemplate.execute("set local session_replication_role = replica");
        jdbcTemplate.execute(backfillStatements());

        assertThat(subject("EMPLOYEE_UPDATED")).isEqualTo(employee);
        assertThat(subject("CONTRACT_CREATED")).isEqualTo(employee);
        assertThat(subject("CONTRACT_DELETED")).isEqualTo(employee); // hợp đồng đã xóa vẫn tìm được người
        assertThat(subject("LOGIN_SUCCESS")).isNull();
    }

    private static String backfillStatements() throws IOException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        return sql.substring(sql.indexOf("-- ===== Điền dữ liệu cũ"), sql.indexOf("-- ===== Chỉ ghi thêm"));
    }

    private void insert(String action, String category, String targetType, String targetId, String metadata) {
        jdbcTemplate.update("""
                insert into audit_logs (action, category, outcome, target_type, target_id, metadata)
                values (?, ?, 'SUCCESS', ?, ?, ?::jsonb)
                """, action, category, targetType, targetId, metadata);
    }

    private UUID subject(String action) {
        return jdbcTemplate.queryForObject("select subject_employee_id from audit_logs where action = ?", UUID.class,
                action);
    }
}
