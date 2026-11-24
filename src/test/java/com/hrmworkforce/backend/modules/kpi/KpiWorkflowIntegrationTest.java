package com.hrmworkforce.backend.modules.kpi;

import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.YearMonth;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class KpiWorkflowIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 7);
    private static final String PERIOD = "/api/kpi-periods/" + MONTH;
    private static final String REVIEWS = "/api/kpi-reviews";
    private static final String RATINGS = "/api/kpi-ratings";

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager entityManager;

    private User employee;
    private User manager;
    private User pm;
    private User officeHr;
    private User companyHr;
    private UUID project;

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        UUID office = UUID.randomUUID();
        UUID department = UUID.randomUUID();
        employee = people.member("an-" + tag + "@kpi.test", RoleCodes.EMPLOYEE, department, null, office);
        manager = people.member("head-" + tag + "@kpi.test", RoleCodes.MANAGER, department, null, office);
        pm = people.member("pm-" + tag + "@kpi.test", RoleCodes.EMPLOYEE, department, null, office);
        officeHr = people.person("office-hr-" + tag + "@kpi.test", RoleCodes.HR, UUID.randomUUID());
        companyHr = users.createCompanyHr("company-hr-" + tag + "@kpi.test");
        people.department(department, "KPI development", manager, false);
        project = jdbc.queryForObject("""
                insert into projects (code, name, type, owner_department_id, office_id, start_date)
                values (?, 'KPI test project', 'INTERNAL', ?, ?, ?) returning id
                """, UUID.class, "K" + tag, department, office, MONTH.atDay(1));
        jdbc.update("""
                insert into project_members (project_id, employee_id, role, allocation_percent, from_date)
                values (?, ?, 'PM', 100, ?)
                """, project, pm.getEmployeeId(), MONTH.atDay(1));
        jdbc.update("""
                insert into work_items (project_id, number, task_key, title, status, assignee_employee_id,
                                        estimate_minutes, due_date, completed_at)
                values (?, 1, ?, 'Counted KPI task', 'DONE', ?, 60, ?, ?)
                """, project, "K" + tag + "-1", employee.getEmployeeId(), MONTH.atDay(20),
                Timestamp.from(MONTH.atDay(15).atStartOfDay(OrgConstants.BUSINESS_ZONE).toInstant()));
    }

    @Test
    void projectManagerRatesOnlyEligiblePeopleAndUpdatesProgress() throws Exception {
        moveTo("RATING");
        api(pm, get(RATINGS + "/mine").param("month", MONTH.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.projects[0].people[0].employeeId").value(employee.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.projects[0].rated").value(0));
        api(pm, rating(employee, 4)).andExpect(status().isOk()).andExpect(jsonPath("$.data.rating").value(4));
        api(pm, rating(employee, 5)).andExpect(status().isOk()).andExpect(jsonPath("$.data.rating").value(5));
        api(pm, get(RATINGS + "/mine").param("month", MONTH.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.projects[0].rated").value(1));
        rejected(manager, rating(employee, 4), 403, "KPI_NOT_PROJECT_MANAGER");
        rejected(pm, rating(pm, 4), 403, "KPI_SELF_RATING");
        rejected(pm, rating(manager, 4), 403, "KPI_NOT_RATABLE");
        rejected(pm, rating(employee, 6), 400, "VALIDATION_ERROR");
        assertNotification(pm, "KPI_RATING_OPENED", "/kpi/ratings");
    }

    @Test
    void onlyDirectManagerCanAdjustAndLockAfterTimesheetLock() throws Exception {
        startReview();
        String review = reviewPath(employee);
        api(manager, get(REVIEWS + "/team").param("month", MONTH.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].employeeId", hasItem(employee.getEmployeeId().toString())))
                .andExpect(jsonPath("$.data.items[*].employeeId", not(hasItem(manager.getEmployeeId().toString()))));
        rejected(pm, post(review + "/lock"), 403, "KPI_NOT_DIRECT_MANAGER");
        rejected(manager, post(reviewPath(manager) + "/lock"), 403, "KPI_SELF_REVIEW");
        rejected(manager, put(review + "/adjustment").content("{\"coefficient\":1.2}"), 400,
                "KPI_ADJUST_REASON_REQUIRED");
        rejected(manager, put(review + "/adjustment").content("{\"coefficient\":1.6,\"reason\":\"Release\"}"),
                400, "KPI_ADJUST_OUT_OF_RANGE");
        api(manager, put(review + "/adjustment").content("{\"coefficient\":1.2,\"reason\":\"Release\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.adjustedCoefficient").value(1.2));
        lockTimesheet();
        api(manager, post(review + "/lock")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.finalCoefficient").value(1.2));
        rejected(pm, rating(employee, 2), 409, "KPI_REVIEW_LOCKED");
        assertNotification(manager, "KPI_REVIEW_READY", "/kpi/reviews");
        assertNotification(employee, "KPI_LOCKED", "/kpi/me");
    }

    @Test
    void openTimesheetBlocksReviewAndPeriodLocking() throws Exception {
        startReview();
        rejected(manager, post(reviewPath(employee) + "/lock"), 409, "KPI_TIMESHEET_NOT_LOCKED");
        rejected(companyHr, post(PERIOD + "/transition").content("{\"status\":\"LOCKED\"}"), 409,
                "KPI_TIMESHEET_NOT_LOCKED");
    }

    @Test
    void employeesSeeOnlyTheirLockedReviewAndRecomputePreservesTheSnapshot() throws Exception {
        startReview();
        String review = reviewPath(employee);
        api(employee, get(REVIEWS + "/me").param("month", MONTH.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.visible").value(false));
        rejected(employee, get(review), 403, "FORBIDDEN");
        rejected(officeHr, get(review), 403, "FORBIDDEN");
        rejected(employee, get(reviewPath(pm)), 403, "FORBIDDEN");
        rejected(employee, get(PERIOD), 403, "FORBIDDEN");
        lockTimesheet();
        api(manager, post(review + "/lock")).andExpect(status().isOk());
        Long version = jdbc.queryForObject("select version from kpi_reviews where employee_id = ?",
                Long.class, employee.getEmployeeId());
        jdbc.update("update work_items set status = 'CANCELLED' where project_id = ?", project);
        api(companyHr, post(PERIOD + "/recompute")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lockedSkipped").value(1));
        assertThat(jdbc.queryForObject("select version from kpi_reviews where employee_id = ?",
                Long.class, employee.getEmployeeId())).isEqualTo(version);
        api(employee, get(REVIEWS + "/me").param("month", MONTH.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.visible").value(true))
                .andExpect(jsonPath("$.data.review.employeeId").value(employee.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.tasks.length()").value(1));
        moveTo("LOCKED");
        api(pm, get(REVIEWS + "/me").param("month", MONTH.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.visible").value(false));
    }

    @Test
    void companyHrUnlocksWithReasonUntilPayrollSubmission() throws Exception {
        startReview();
        lockTimesheet();
        String review = reviewPath(employee);
        api(manager, post(review + "/lock")).andExpect(status().isOk());
        moveTo("LOCKED");
        rejected(officeHr, post(review + "/unlock").content("{\"reason\":\"Correction\"}"), 403, "FORBIDDEN");
        rejected(companyHr, post(review + "/unlock"), 400, "KPI_UNLOCK_REASON_REQUIRED");
        api(companyHr, post(PERIOD + "/unlock").content("{\"reason\":\"Correction\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REVIEW"));
        api(companyHr, get(review)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.review.status").value("LOCKED"));
        moveTo("LOCKED");
        api(companyHr, post(review + "/unlock").content("{\"reason\":\"Correction\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("IN_REVIEW"));
        api(companyHr, get(PERIOD)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.period.status").value("REVIEW"))
                .andExpect(jsonPath("$.data.period.timesheetLocked").value(true));
        entityManager.flush();
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_logs where action = 'KPI_REVIEW_UNLOCKED'
                    and metadata ->> 'reason' = 'Correction'
                """, Integer.class)).isEqualTo(1);
        api(manager, post(review + "/lock")).andExpect(status().isOk());
        moveTo("LOCKED");
        submitPayroll();
        rejected(companyHr, post(review + "/unlock").content("{\"reason\":\"Correction\"}"), 409,
                "KPI_PAYROLL_SUBMITTED");
        rejected(companyHr, post(PERIOD + "/unlock").content("{\"reason\":\"Correction\"}"), 409,
                "KPI_PAYROLL_SUBMITTED");
    }

    private void startReview() throws Exception {
        moveTo("RATING");
        moveTo("REVIEW");
    }

    private void moveTo(String next) throws Exception {
        api(companyHr, post(PERIOD + "/transition").content("{\"status\":\"" + next + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value(next));
    }

    private String reviewPath(User user) {
        UUID id = jdbc.queryForObject("""
                select r.id from kpi_reviews r join kpi_periods p on p.id = r.period_id
                where r.employee_id = ? and p.period_month = ?
                """, UUID.class, user.getEmployeeId(), MONTH.atDay(1));
        return REVIEWS + "/" + id;
    }

    private MockHttpServletRequestBuilder rating(User target, int value) {
        return put(RATINGS).content("""
                {"month":"%s","projectId":"%s","employeeId":"%s","rating":%d}
                """.formatted(MONTH, project, target.getEmployeeId(), value));
    }

    private void lockTimesheet() {
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                """, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(), companyHr.getId());
    }

    private void submitPayroll() {
        UUID payroll = jdbc.queryForObject("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by,
                    calculated_at, calculated_by)
                values (?, ?, ?, 'CALCULATED', now(), ?, now(), ?) returning id
                """, UUID.class, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(),
                companyHr.getId(), companyHr.getId());
        UUID request = jdbc.queryForObject("""
                insert into approval_requests (type, ref_id, requester_user_id, title, status, submitted_at)
                values ('PAYROLL_APPROVAL', ?, ?, 'Payroll', 'PENDING', now()) returning id
                """, UUID.class, payroll, companyHr.getId());
        jdbc.update("update payroll_periods set approval_request_id = ? where id = ?", request, payroll);
    }

    private void assertNotification(User user, String type, String link) {
        assertThat(jdbc.queryForList("""
                select link from notifications where recipient_user_id = ? and type = ?
                """, String.class, user.getId(), type)).containsExactly(link + "?month=" + MONTH);
    }

    private ResultActions api(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user))
                .contentType(MediaType.APPLICATION_JSON));
    }

    private void rejected(User user, MockHttpServletRequestBuilder request, int statusCode, String code)
            throws Exception {
        api(user, request).andExpect(status().is(statusCode)).andExpect(jsonPath("$.code").value(code));
    }
}
