package com.hrmworkforce.backend.modules.employee;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Kiểm tra schema employees (S1, chưa có entity): mã tự cấp, unique, CHECK, FK users.employee_id.
 * <p>
 * KHÔNG @Transactional: trong Postgres, sau một câu lệnh lỗi cả transaction bị hủy, nên nhiều bước kiểm tra
 * lỗi liên tiếp phải chạy mỗi câu một transaction (autocommit); dữ liệu "schema.*@test.com" dọn sau mỗi test.
 * Sequence không rollback — các test chỉ so sánh mã tương đối, trừ test setval.
 */
class EmployeeSchemaIntegrationTest extends AbstractIntegrationTest {

    private static final String INSERT = """
            insert into employees (full_name, work_email, office_id, department_id, position_id,
                                   level, employment_type, status, hire_date, termination_date)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            returning employee_code
            """;

    // Đơn vị tổ chức cố định (khóa ngoại 1.4): tạo trước mỗi test, xóa sau khi xóa hồ sơ
    private static final UUID OFFICE = UUID.fromString("00000000-0000-0000-0000-0000005c0001");
    private static final UUID DEPARTMENT = UUID.fromString("00000000-0000-0000-0000-0000005c0002");
    private static final UUID POSITION = UUID.fromString("00000000-0000-0000-0000-0000005c0003");

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employees;

    @BeforeEach
    void createOrgUnits() {
        employees.ensureOrgUnits(OFFICE, DEPARTMENT, null, POSITION);
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from users where email like 'schema.%@test.com'");
        jdbcTemplate.update("delete from employees where work_email like 'schema.%@test.com'");
        jdbcTemplate.update("delete from offices where id = ?", OFFICE);
        jdbcTemplate.update("delete from departments where id = ?", DEPARTMENT);
        jdbcTemplate.update("delete from positions where id = ?", POSITION);
    }

    @Test
    void employeeMustReferenceExistingOrgUnits() {
        assertThatThrownBy(() -> jdbcTemplate.queryForObject(INSERT, String.class,
                "No office", "schema.fk@test.com", UUID.randomUUID(), DEPARTMENT, POSITION,
                "JUNIOR", "FULL_TIME", "ACTIVE", LocalDate.of(2026, 1, 5), null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_employees_office");
        assertThatThrownBy(() -> jdbcTemplate.update("update departments set head_employee_id = ? where id = ?",
                UUID.randomUUID(), DEPARTMENT))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_departments_head");
    }

    @Test
    void employeeCodeIsGeneratedAndIncreasing() {
        String first = insert("schema.code1@test.com");
        String second = insert("schema.code2@test.com");

        assertThat(first).matches("NV\\d{5,}");
        assertThat(second).matches("NV\\d{5,}");
        assertThat(Long.parseLong(second.substring(2))).isGreaterThan(Long.parseLong(first.substring(2)));
    }

    @Test
    void employeeCodeIsNotTruncatedAbove99999() {
        jdbcTemplate.queryForObject("select setval('employee_code_seq', 99999)", Long.class);

        assertThat(insert("schema.big@test.com")).isEqualTo("NV100000");
    }

    @Test
    void workEmailIsUniqueIgnoringCase() {
        insert("schema.dup@test.com");

        // citext: so sánh không phân biệt hoa thường; bản chữ hoa còn bị CHECK chặn trước
        assertThatThrownBy(() -> insert("schema.dup@test.com"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert("Schema.Dup@test.com"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "GURU, FULL_TIME, ACTIVE",
            "SENIOR, FREELANCE, ACTIVE",
            "SENIOR, FULL_TIME, FIRED"
    })
    void invalidCatalogValuesAreRejected(String level, String employmentType, String status) {
        assertThatThrownBy(() -> jdbcTemplate.queryForObject(INSERT, String.class,
                "Invalid", "schema.invalid@test.com", OFFICE, DEPARTMENT, POSITION,
                level, employmentType, status, LocalDate.of(2026, 1, 5), null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void terminationBeforeHireDateIsRejected() {
        assertThatThrownBy(() -> jdbcTemplate.queryForObject(INSERT, String.class,
                "Bad Dates", "schema.dates@test.com", OFFICE, DEPARTMENT, POSITION,
                "JUNIOR", "FULL_TIME", "TERMINATED", LocalDate.of(2026, 5, 1), LocalDate.of(2026, 4, 30)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userCanOnlyLinkToAnExistingEmployee() {
        User user = users.create("schema.link@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "update users set employee_id = ? where id = ?", UUID.randomUUID(), user.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID employeeId = employeeIdOf(insert("schema.link@test.com"));
        assertThat(jdbcTemplate.update("update users set employee_id = ? where id = ?", employeeId, user.getId()))
                .isEqualTo(1);
    }

    @Test
    void employeeLinkedToAnAccountCannotBeDeleted() {
        User user = users.create("schema.nodelete@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        UUID employeeId = employeeIdOf(insert("schema.nodelete@test.com"));
        jdbcTemplate.update("update users set employee_id = ? where id = ?", employeeId, user.getId());

        assertThatThrownBy(() -> jdbcTemplate.update("delete from employees where id = ?", employeeId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private String insert(String workEmail) {
        return jdbcTemplate.queryForObject(INSERT, String.class,
                "Test " + workEmail, workEmail, OFFICE, DEPARTMENT, POSITION,
                "JUNIOR", "FULL_TIME", "ACTIVE", LocalDate.of(2026, 1, 5), null);
    }

    private UUID employeeIdOf(String employeeCode) {
        return jdbcTemplate.queryForObject("select id from employees where employee_code = ?", UUID.class,
                employeeCode);
    }
}
