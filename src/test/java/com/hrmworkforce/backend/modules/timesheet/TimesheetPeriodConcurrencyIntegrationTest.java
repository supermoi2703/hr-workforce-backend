package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockResponse;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/*
 CK-50: hai HR cùng bấm chốt một kỳ, chạy lặp 50 lần, trên DB thật và KHÔNG nằm trong giao dịch của test (hai luồng
 phải thấy dữ liệu đã commit của nhau). Kỳ thử là tháng 3/2025 (đã kết thúc từ lâu), hai nhân viên vào làm từ 1/1/2025
 để chỉ có họ (và người cũ hơn nếu có) được tính lại. Kỳ vọng: đúng một lần chốt thật (một dòng audit, một locked_by),
 luồng còn lại nhận alreadyLocked hoặc 409 PERIOD_LOCK_IN_PROGRESS, không lỗi khác. Dữ liệu kỳ được dọn sau mỗi lượt
 (nhân viên, tài khoản dùng tên ngẫu nhiên nên để lại như các test commit thật khác).
 */
class TimesheetPeriodConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2025, 3);
    private static final int ROUNDS = 50;

    @Autowired
    private TimesheetPeriodService periodService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private OrgTestData org;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TimesheetOfficeClosingService officeClosings;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void ck50_twoHrsLockingTheSamePeriodAtTheSameTimeLockItExactlyOnce() throws Exception {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID office = org.office("C" + tag.toUpperCase());
        User lan = hrCompany("cc.lan." + tag, office);
        User admin = people.person("cc.admin." + tag + "@test.com", RoleCodes.ADMIN, office);
        User an = people.person("cc.an." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        User cuc = people.person("cc.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        jdbc.update("update employees set hire_date = ? where id in (?, ?)", LocalDate.of(2025, 1, 1),
                an.getEmployeeId(), cuc.getEmployeeId());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                reset();
                people.login(lan);
                TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
                people.logout();
                CountDownLatch go = new CountDownLatch(1);
                Future<String> first = pool.submit(lockAs(lan, go));
                Future<String> second = pool.submit(lockAs(admin, go));
                go.countDown();
                List<String> outcomes = new ArrayList<>(List.of(first.get(60, TimeUnit.SECONDS),
                        second.get(60, TimeUnit.SECONDS)));

                assertThat(outcomes).as("round %d", round)
                        .allMatch(o -> o.equals("LOCKED") || o.equals("ALREADY") || o.equals("PERIOD_LOCK_IN_PROGRESS"));
                assertThat(outcomes.stream().filter("LOCKED"::equals).count()).as("round %d: real locks", round)
                        .isEqualTo(1);
                assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = "
                        + "'TIMESHEET_PERIOD_LOCKED'", Integer.class)).as("round %d: audit lines", round).isEqualTo(1);
                assertThat(jdbc.queryForObject("select status from timesheet_periods where period_month = ?",
                        String.class, MONTH.atDay(1))).isEqualTo("LOCKED");
            }
        } finally {
            pool.shutdownNow();
            reset();
            jdbc.update("update users set status = 'DISABLED' where id in (?, ?, ?, ?)",
                    lan.getId(), admin.getId(), an.getId(), cuc.getId());
            jdbc.update("update employees set hire_date = current_date where id in (?, ?)",
                    an.getEmployeeId(), cuc.getEmployeeId());
        }
    }

    private Callable<String> lockAs(User user, CountDownLatch go) {
        return () -> {
            people.login(user);
            try {
                go.await(10, TimeUnit.SECONDS);
                LockResponse r = periodService.lock(MONTH.toString());
                return r.alreadyLocked() ? "ALREADY" : "LOCKED";
            } catch (BusinessException e) {
                return e.getErrorCode().name();
            } finally {
                people.logout();
            }
        };
    }

    private User hrCompany(String local, UUID office) {
        User lan = people.person(local + "@test.com", RoleCodes.HR, office);
        lan.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(lan);
    }

    // Đưa kỳ về trạng thái chưa từng chốt: xóa dòng kỳ, bảng công của tháng và audit của lượt trước.
    private void reset() {
        jdbc.update("delete from timesheet_late_changes where work_date between ? and ?", MONTH.atDay(1),
                MONTH.atEndOfMonth());
        jdbc.update("delete from timesheet_office_closing_employees where period_month = ?", MONTH.atDay(1));
        jdbc.update("delete from timesheet_office_closings where period_month = ?", MONTH.atDay(1));
        jdbc.update("delete from timesheet_periods where period_month = ?", MONTH.atDay(1));
        jdbc.update("delete from timesheet_days where work_date between ? and ?", MONTH.atDay(1), MONTH.atEndOfMonth());
        jdbc.update("delete from audit_logs");
    }
}
