package com.hrmworkforce.backend.modules.worklog;

import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/*
 Log giờ cùng lúc. KHÔNG @Transactional: khoá chỉ có tác dụng khi mỗi request commit riêng, nên test tự dọn dữ liệu.
 */
class WorklogConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Clock clock;

    private final List<UUID> employeeIds = new ArrayList<>();
    private final List<UUID> userIds = new ArrayList<>();
    private UUID office;
    private UUID department;
    private UUID project;
    private UUID task;
    private LocalDate workday;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        workday = today.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        office = org.office("C" + suffix);
        department = org.department("D" + suffix, false);
        project = UUID.randomUUID();
        task = UUID.randomUUID();
        jdbc.update("""
                insert into projects (id, code, name, type, owner_department_id, office_id, start_date)
                values (?, ?, 'Concurrent', 'INTERNAL', ?, ?, ?)
                """, project, "C" + suffix, department, office, today.minusDays(30));
        jdbc.update("""
                insert into work_items (id, project_id, number, task_key, title, estimate_minutes, remaining_minutes)
                values (?, ?, 1, ?, 'Việc', 6000, 6000)
                """, task, project, "C" + suffix + "-1");
    }

    @AfterEach
    void tearDown() {
        jdbc.update("delete from worklogs where project_id = ?", project);
        jdbc.update("delete from work_item_history where project_id = ?", project);
        jdbc.update("delete from work_items where project_id = ?", project);
        jdbc.update("delete from project_members where project_id = ?", project);
        jdbc.update("delete from projects where id = ?", project);
        userIds.forEach(id -> {
            jdbc.update("delete from user_roles where user_id = ?", id);
            jdbc.update("delete from users where id = ?", id);
        });
        employeeIds.forEach(id -> jdbc.update("delete from employees where id = ?", id));
        jdbc.update("delete from departments where id = ?", department);
        jdbc.update("delete from offices where id = ?", office);
    }

    @Test
    void manyPeopleLoggingOnOneTaskAllSucceedAndNothingIsLost() throws Exception {
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String token = member("p" + i);
            calls.add(() -> log(token, 60));
        }
        assertThat(runTogether(calls)).containsOnly(201);
        assertThat(jdbc.queryForObject("select logged_minutes from work_items where id = ?", Integer.class, task)).isEqualTo(360);
        assertThat(jdbc.queryForObject("select remaining_minutes from work_items where id = ?", Integer.class, task)).isEqualTo(5640);
        assertThat(jdbc.queryForObject("select count(*) from worklogs where work_item_id = ?", Integer.class, task)).isEqualTo(6);
    }

    @Test
    void doubleSubmitCannotPassTheDailyLimit() throws Exception {
        String token = member("double");
        List<Callable<Integer>> calls = new ArrayList<>();
        // Trần cứng 12 giờ (overtime.max_daily_total_hours): hai lần 405 phút đã quá
        for (int i = 0; i < 4; i++) {
            calls.add(() -> log(token, 405));
        }
        List<Integer> statuses = runTogether(calls);
        assertThat(statuses).filteredOn(code -> code == 201).hasSize(1);
        assertThat(statuses).filteredOn(code -> code == 400).hasSize(3);
    }

    private String member(String name) {
        UUID employee = org.employee(name, office, department, null);
        employeeIds.add(employee);
        jdbc.update("""
                insert into project_members (project_id, employee_id, role, allocation_percent, from_date)
                values (?, ?, 'MEMBER', 25, ?)
                """, project, employee, workday.minusDays(7));
        User user = users.create(name + UUID.randomUUID() + "@worklog.test", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        userIds.add(user.getId());
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employee).orElseThrow()));
    }

    private int log(String token, int minutes) throws Exception {
        return mockMvc.perform(post("/api/tasks/" + task + "/worklogs").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workDate\": \"%s\", \"minutes\": %d}".formatted(workday, minutes)))
                .andReturn().getResponse().getStatus();
    }

    private static List<Integer> runTogether(List<Callable<Integer>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
