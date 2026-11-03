package com.hrmworkforce.backend.modules.policy;

import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Khóa "test.*" tạo trong transaction của test (rollback sau test). Cache bị xóa trước và sau mỗi test để
 * dữ liệu chưa commit không rò sang test khác.
 */
@Transactional
class PolicySettingsIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final UUID HANOI = UUID.randomUUID();
    private static final UUID DANANG = UUID.randomUUID();

    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @PersistenceContext
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        policySettings.evict();
        define("test.wfh_days", "INTEGER", true);
        define("test.locked_rule", "INTEGER", false);
        define("test.ratio", "DECIMAL", false);
        define("test.enabled", "BOOLEAN", false);
        define("test.window", "DURATION", false);
        define("test.label", "STRING", false);
        define("test.start", "TIME", false);

        value("test.wfh_days", null, "2", LocalDate.of(2000, 1, 1));
        value("test.wfh_days", null, "3", DEC_1);
        value("test.wfh_days", HANOI, "1", LocalDate.of(2026, 6, 1));
        value("test.locked_rule", null, "5", LocalDate.of(2000, 1, 1));
        value("test.locked_rule", HANOI, "9", LocalDate.of(2000, 1, 1)); // khóa không cho ghi đè → bị bỏ qua
        value("test.ratio", null, "1.5", LocalDate.of(2000, 1, 1));
        value("test.enabled", null, "true", LocalDate.of(2000, 1, 1));
        value("test.window", null, "PT2M", LocalDate.of(2000, 1, 1));
        value("test.label", null, "hello", LocalDate.of(2000, 1, 1));
        value("test.start", null, "08:30", LocalDate.of(2000, 1, 1));
    }

    @AfterEach
    void tearDown() {
        policySettings.evict();
    }

    @Test
    void seededSharedPolicyIsReadable() {
        assertThat(policySettings.getInt("approval.leave_hr_step_min_days")).isEqualTo(3);
    }

    @Test
    void valueDependsOnTheEffectiveDate() {
        assertThat(policySettings.getInt("test.wfh_days", null, DEC_1.minusDays(1))).isEqualTo(2);
        assertThat(policySettings.getInt("test.wfh_days", null, DEC_1)).isEqualTo(3);
    }

    @Test
    void officeOverrideAppliesOnlyToThatOfficeAndFromItsDate() {
        assertThat(policySettings.getInt("test.wfh_days", HANOI, LocalDate.of(2026, 7, 1))).isEqualTo(1);
        assertThat(policySettings.getInt("test.wfh_days", HANOI, LocalDate.of(2026, 5, 31))).isEqualTo(2);
        assertThat(policySettings.getInt("test.wfh_days", DANANG, LocalDate.of(2026, 7, 1))).isEqualTo(2);
    }

    @Test
    void officeValueIsIgnoredWhenKeyIsNotOverridable() {
        assertThat(policySettings.getInt("test.locked_rule", HANOI, LocalDate.of(2026, 7, 1))).isEqualTo(5);
    }

    @Test
    void typedGetters() {
        assertThat(policySettings.getDecimal("test.ratio")).isEqualByComparingTo(new BigDecimal("1.5"));
        assertThat(policySettings.getBoolean("test.enabled")).isTrue();
        assertThat(policySettings.getDuration("test.window")).isEqualTo(Duration.ofMinutes(2));
        assertThat(policySettings.getString("test.label")).isEqualTo("hello");
        assertThat(policySettings.getTime("test.start")).isEqualTo(LocalTime.of(8, 30));
    }

    @Test
    void timeKeyCanStillBeReadAsString() {
        // calendar / timesheet đọc giờ bằng getString rồi tự parse: đổi khóa sang TIME không làm hỏng chỗ đó
        assertThat(policySettings.getString("test.start")).isEqualTo("08:30");
        assertThat(policySettings.getString("calendar.work_start")).isEqualTo("08:30");
        assertThatThrownBy(() -> policySettings.getTime("test.label"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("STRING");
    }

    @Test
    void unknownKeyWrongTypeOrNoValueAreConfigurationErrors() {
        assertThatThrownBy(() -> policySettings.getInt("test.missing"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Unknown policy key");
        assertThatThrownBy(() -> policySettings.getInt("test.enabled"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("BOOLEAN");
        assertThatThrownBy(() -> policySettings.getInt("test.wfh_days", null, LocalDate.of(1999, 12, 31)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no value effective");
    }

    @Test
    void cacheIsRefreshedAfterEvict() {
        assertThat(policySettings.getString("test.label")).isEqualTo("hello");
        jdbcTemplate.update("update policy_values set value = 'changed' where policy_key = 'test.label'");

        assertThat(policySettings.getString("test.label")).isEqualTo("hello"); // vẫn là cache
        policySettings.evict();
        // Test chạy trong 1 transaction: bỏ entity đã nạp để lần nạp sau đọc lại từ DB (thực tế mỗi lần nạp là transaction mới)
        entityManager.clear();
        assertThat(policySettings.getString("test.label")).isEqualTo("changed");
    }

    private void define(String key, String type, boolean officeOverridable) {
        jdbcTemplate.update("""
                insert into policy_definitions (key, value_type, description, owner_module, office_overridable)
                values (?, ?, 'test', 'test', ?)
                """, key, type, officeOverridable);
    }

    private void value(String key, UUID officeId, String value, LocalDate validFrom) {
        jdbcTemplate.update("insert into policy_values (policy_key, office_id, value, valid_from) values (?, ?, ?, ?)",
                key, officeId, value, validFrom);
    }
}
