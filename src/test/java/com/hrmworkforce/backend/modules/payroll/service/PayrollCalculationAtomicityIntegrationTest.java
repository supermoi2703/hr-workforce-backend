package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Ca PR-53 cần giao dịch thật (lớp test không @Transactional để commit và rollback thật). Rút từ đặc tả lương v1 mục 7:
 "tính lại thay thế toàn bộ phiếu của kỳ trong một giao dịch, lỗi giữa chừng thì giữ nguyên kết quả cũ".
  PA-01 đã có kết quả cũ của hai người; thêm khoản nhập làm một phiếu tràn cột (hai khoản thưởng gần 10^15) rồi tính lại:
        tính lỗi, phiếu cũ còn nguyên (cùng id, cùng số liệu), kỳ vẫn CALCULATED với calculated_at cũ, claim đã nhả
        (tính lại được sau khi gỡ khoản nhập)
 Dữ liệu commit thật nên dọn lại ở đầu và cuối (chỉ phần hợp đồng PA-, công của họ, kỳ lương 10/2026, phiếu, khoản nhập).
 */
class PayrollCalculationAtomicityIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);

    @Autowired
    private PayrollCalculationService calculation;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private User lan;
    private UUID office;
    private String tag;
    private UUID bad;

    @BeforeEach
    void setUp() {
        wipe();
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        office = UUID.randomUUID();
        lan = people.person("pa.lan." + tag + "@test.com", RoleCodes.HR, office);
        lan.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        lan = userRepository.saveAndFlush(lan);
        jdbc.update("update offices set min_wage_region = 'I' where id = ?", office);
        staff("good");
        bad = staff("bad");
        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                """, MONTH.atDay(1), MONTH.atEndOfMonth().withDayOfMonth(1), MONTH.atEndOfMonth(), lan.getId());
        people.login(lan);
    }

    @AfterEach
    void cleanUp() {
        people.logout();
        wipe();
        // Lớp này commit thật nên tài khoản HR của nó còn lại trong DB dùng chung. Test leo thang người duyệt đếm mọi
        // tài khoản HR đang hoạt động trên cả công ty, nên phải vô hiệu hóa để không làm sai kết quả của nó.
        jdbc.update("update users set status = 'DISABLED' where email like 'pa.lan.%@test.com'");
    }

    @Test
    void pa01_failureInTheMiddleKeepsThePreviousResult() {
        calculation.calculate(MONTH);
        List<Map<String, Object>> before = slips();
        Timestamp calculatedAt = jdbc.queryForObject(
                "select calculated_at from payroll_periods where period_month = ?", Timestamp.class, MONTH.atDay(1));
        assertThat(before).hasSize(2);
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                MONTH.atDay(1));
        insertHugeBonus(periodId);
        insertHugeBonus(periodId);

        assertThatThrownBy(() -> calculation.calculate(MONTH)).isInstanceOf(RuntimeException.class);

        assertThat(slips()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select status from payroll_periods where period_month = ?", String.class,
                MONTH.atDay(1))).isEqualTo("CALCULATED");
        assertThat(jdbc.queryForObject("select calculated_at from payroll_periods where period_month = ?",
                Timestamp.class, MONTH.atDay(1))).isEqualTo(calculatedAt);
        assertThat(jdbc.queryForObject("select calc_run_started_at from payroll_periods where period_month = ?",
                Timestamp.class, MONTH.atDay(1))).isNull();

        // Gỡ khoản nhập lỗi thì tính lại được (claim đã nhả).
        jdbc.update("update payroll_inputs set is_current = false, deleted_at = now(), deleted_by = ?, "
                + "delete_reason = 'Remove test input' where period_id = ? and employee_id = ?", lan.getId(), periodId, bad);
        assertThat(calculation.calculate(MONTH).payslips()).isEqualTo(2);
    }

    private List<Map<String, Object>> slips() {
        return jdbc.queryForList("""
                select id, employee_id, gross, net, calculated_at from payslips
                where period_id = (select id from payroll_periods where period_month = ?) order by employee_id
                """, MONTH.atDay(1));
    }

    private void insertHugeBonus(UUID periodId) {
        jdbc.update("""
                insert into payroll_inputs (period_id, employee_id, code, amount, reason)
                values (?, ?, 'BONUS', ?, 'Overflow test bonus')
                """, periodId, bad, new BigDecimal("999999999999999"));
    }

    private UUID staff(String name) {
        Employee emp = employees.create("pa." + name + "." + tag + "@test.com", null, office);
        UUID contract = jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date)
                values (?, ?, 'INDEFINITE', ?) returning id
                """, UUID.class, emp.getId(), "PA-" + tag + "-" + name, LocalDate.of(2026, 1, 1));
        jdbc.update("""
                insert into contract_salaries (contract_id, employee_id, effective_from, base_salary, lunch_allowance,
                    other_allowance, insurance_salary) values (?, ?, ?, 20000000, 1000000, 0, 20000000)
                """, contract, emp.getId(), LocalDate.of(2026, 1, 1));
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                select ?, d::date, ?, 'WORKING_DAY', 'WORK', 1.0, now()
                from generate_series(date '2026-10-01', date '2026-10-31', interval '1 day') d
                where extract(isodow from d) < 6
                """, emp.getId(), office);
        return emp.getId();
    }

    // Chỉ xóa dữ liệu tháng 10/2026 của lớp này, để không ảnh hưởng test khác.
    private void wipe() {
        jdbc.update("delete from payslips where period_id in (select id from payroll_periods where period_month = ?)",
                MONTH.atDay(1));
        jdbc.update("delete from payroll_inputs where period_id in "
                + "(select id from payroll_periods where period_month = ?)", MONTH.atDay(1));
        jdbc.update("delete from payroll_status_log where period_id in "
                + "(select id from payroll_periods where period_month = ?)", MONTH.atDay(1));
        jdbc.update("delete from payroll_periods where period_month = ?", MONTH.atDay(1));
        jdbc.update("delete from timesheet_days where employee_id in (select employee_id from employment_contracts "
                + "where contract_number like 'PA-%')");
        jdbc.update("delete from contract_salaries where contract_id in (select id from employment_contracts "
                + "where contract_number like 'PA-%')");
        jdbc.update("delete from employment_contracts where contract_number like 'PA-%'");
    }
}
