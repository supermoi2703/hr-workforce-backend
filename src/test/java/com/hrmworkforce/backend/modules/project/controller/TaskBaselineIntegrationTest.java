package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.dto.KpiTaskRef;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Bước K0 (docs/agent/tasks/kpi.md): mốc của việc, PM sửa mốc, chụp lại khi đổi người, migration dựng mốc, kpiTasksOf.
 Lan là PM dự án BL, An và Binh là thành viên.
 */
@Transactional
class TaskBaselineIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = OrgConstants.BUSINESS_ZONE;

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private ProjectMemberRepository memberRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private TaskQueryService taskQueryService;
    @Autowired
    private Clock clock;

    private UUID an;
    private UUID binh;
    private String lanToken;
    private String anToken;
    private UUID project;
    private LocalDate today;
    private int nextNumber = 100;

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(ZONE));
        UUID office = org.office("BLHN");
        UUID dept = org.department("BLDEV", false);
        UUID chi = org.employee("Chi", office, dept, null);
        UUID lan = org.employee("Lan", office, dept, null);
        an = org.employee("An", office, dept, null);
        binh = org.employee("Binh", office, dept, null);
        org.head(dept, chi);
        String chiToken = token("chi@baseline.test", RoleCodes.MANAGER, chi);
        lanToken = token("lan@baseline.test", RoleCodes.EMPLOYEE, lan);
        anToken = token("an@baseline.test", RoleCodes.EMPLOYEE, an);
        project = UUID.fromString(read(send(post("/api/projects"), chiToken, """
                {"code": "BL", "name": "Baseline", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50, "startDate": "%s"}
                """.formatted(dept, office, lan, today.minusDays(400))).andExpect(status().isCreated()), "$.data.id"));
        member(an);
        member(binh);
    }

    // ===== Mốc khi làm việc

    @Test
    void firstInProgressSetsBaselineAndLaterEditsByAssigneeDoNotChangeIt() throws Exception {
        LocalDate due = today.plusDays(5);
        String id = createTask(an, 480, due);
        detail(id).andExpect(jsonPath("$.data.baseline.setAt").value(nullValue()));

        move(anToken, id, "IN_PROGRESS");
        detail(id).andExpect(jsonPath("$.data.baseline.estimateMinutes").value(480))
                .andExpect(jsonPath("$.data.baseline.dueDate").value(due.toString()))
                .andExpect(jsonPath("$.data.baseline.canEdit").value(true));
        String key = jdbc.queryForObject("select task_key from work_items where id = ?::uuid", String.class, id);
        send(get("/api/tasks/by-key/" + key), anToken, null).andExpect(jsonPath("$.data.baseline.canEdit").value(false));

        // Người làm dời hạn, tăng ước lượng: mốc giữ nguyên
        edit(anToken, id, an, 900, due.plusDays(10), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.dueDate").value(due.plusDays(10).toString()))
                .andExpect(jsonPath("$.data.baseline.estimateMinutes").value(480))
                .andExpect(jsonPath("$.data.baseline.dueDate").value(due.toString()));
        // Đổi trạng thái sau đó không chụp lại
        move(anToken, id, "IN_REVIEW");
        move(anToken, id, "IN_PROGRESS");
        detail(id).andExpect(jsonPath("$.data.baseline.estimateMinutes").value(480));
        assertThat(kinds(id)).filteredOn("BASELINE_SET"::equals).hasSize(1);
    }

    @Test
    void onlyThePmChangesTheBaselineAndMustGiveAReason() throws Exception {
        LocalDate due = today.plusDays(5);
        String id = createTask(an, 480, due);
        move(anToken, id, "IN_PROGRESS");

        String body = "{\"estimateMinutes\": 720, \"dueDate\": \"%s\", \"reason\": \"%s\"}";
        send(put("/api/tasks/" + id + "/baseline"), anToken, body.formatted(due.plusDays(3), "Khách đổi yêu cầu"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_BASELINE_FORBIDDEN"));
        send(put("/api/tasks/" + id + "/baseline"), lanToken, body.formatted(due.plusDays(3), "  "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TASK_BASELINE_REASON_REQUIRED"));
        send(put("/api/tasks/" + id + "/baseline"), lanToken, "{\"estimateMinutes\": 720}")
                .andExpect(status().isBadRequest());

        send(put("/api/tasks/" + id + "/baseline"), lanToken, body.formatted(due.plusDays(3), "Khách đổi yêu cầu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseline.estimateMinutes").value(720))
                .andExpect(jsonPath("$.data.baseline.dueDate").value(due.plusDays(3).toString()))
                .andExpect(jsonPath("$.data.baseline.canEdit").value(true))
                .andExpect(jsonPath("$.data.card.estimateMinutes").value(480));
        send(get("/api/tasks/" + id + "/events"), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.kind == 'BASELINE_CHANGED')]", hasSize(1)))
                .andExpect(jsonPath("$.data[?(@.kind == 'BASELINE_CHANGED')].from")
                        .value("480|" + due))
                .andExpect(jsonPath("$.data[?(@.kind == 'BASELINE_CHANGED')].to")
                        .value("720|" + due.plusDays(3)))
                .andExpect(jsonPath("$.data[?(@.kind == 'BASELINE_CHANGED')].note").value("Khách đổi yêu cầu"));
    }

    @Test
    void reassigningRetakesTheBaselineForTheNewPerson() throws Exception {
        LocalDate due = today.plusDays(5);
        String id = createTask(an, 480, due);
        move(anToken, id, "IN_PROGRESS");
        // PM sửa ước lượng thường: mốc chưa đổi
        edit(lanToken, id, an, 720, due.plusDays(2), null)
                .andExpect(jsonPath("$.data.baseline.estimateMinutes").value(480));

        send(post("/api/tasks/" + id + "/assign"), lanToken,
                "{\"assigneeId\": \"%s\", \"version\": %d}".formatted(binh, version(id))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseline.estimateMinutes").value(720))
                .andExpect(jsonPath("$.data.baseline.dueDate").value(due.plusDays(2).toString()));
        send(get("/api/tasks/" + id + "/events"), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.kind == 'BASELINE_SET' && @.note == 'reassigned')]", hasSize(1)));
    }

    @Test
    void typingRemainingTimeIsRecorded() throws Exception {
        String id = createTask(an, 480, today.plusDays(5));
        edit(anToken, id, an, 480, today.plusDays(5), 300).andExpect(status().isOk());
        send(get("/api/tasks/" + id + "/events"), anToken, null)
                .andExpect(jsonPath("$.data[?(@.kind == 'REMAINING_CHANGED')].to").value("300"));
    }

    // ===== Migration dựng mốc

    @Test
    void backfillTakesTheValuesInForceWhenTheTaskFirstStarted() {
        Instant t = Instant.parse("2026-03-10T03:00:00Z");
        LocalDate d1 = LocalDate.of(2026, 3, 20);
        LocalDate d2 = LocalDate.of(2026, 3, 31);
        // Ước lượng đổi trước T (480 -> 600) và sau T (600 -> 900); hạn chỉ đổi sau T (d1 -> d2)
        UUID changed = rawTask(900, d2, "DONE", null, null);
        event(changed, "CREATED", null, "TODO", t.minusSeconds(7200));
        event(changed, "ESTIMATE_CHANGED", "480", "600", t.minusSeconds(3600));
        event(changed, "STATUS_CHANGED", "TODO", "IN_PROGRESS", t);
        event(changed, "STATUS_CHANGED", "IN_PROGRESS", "TODO", t.plusSeconds(60));
        event(changed, "STATUS_CHANGED", "TODO", "IN_PROGRESS", t.plusSeconds(120));
        event(changed, "ESTIMATE_CHANGED", "600", "900", t.plusSeconds(3600));
        event(changed, "DUE_CHANGED", d1.toString(), d2.toString(), t.plusSeconds(7200));
        // Không có lịch sử, chỉ started_at: lấy giá trị hiện tại
        UUID seeded = rawTask(300, d1, "IN_PROGRESS", t, null);
        // Chưa bắt đầu: để trống
        UUID notStarted = rawTask(300, d1, "TODO", null, null);
        // Đã có mốc: không đụng
        UUID kept = rawTask(300, d1, "IN_PROGRESS", t, null);
        jdbc.update("update work_items set baseline_estimate_minutes = 111, baseline_set_at = ? where id = ?",
                Timestamp.from(t), kept);

        ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource), new EncodedResource(
                new ClassPathResource("db/migration/V20261127_2__backfill_task_baselines.sql"), StandardCharsets.UTF_8));

        assertThat(baseline(changed)).containsEntry("baseline_estimate_minutes", 600)
                .containsEntry("baseline_due_date", java.sql.Date.valueOf(d1))
                .containsEntry("baseline_set_at", Timestamp.from(t));
        assertThat(baseline(seeded)).containsEntry("baseline_estimate_minutes", 300)
                .containsEntry("baseline_due_date", java.sql.Date.valueOf(d1))
                .containsEntry("baseline_set_at", Timestamp.from(t));
        assertThat(baseline(notStarted).get("baseline_set_at")).isNull();
        assertThat(baseline(kept)).containsEntry("baseline_estimate_minutes", 111);
    }

    // ===== Đọc theo lô cho KPI

    @Test
    void kpiTasksCountLeafTasksOnceInTheirMonth() {
        YearMonth month = YearMonth.now(clock.withZone(ZONE)).minusMonths(3);
        YearMonth next = month.plusMonths(1);
        LocalDate d5 = month.atDay(5);
        LocalDate d15 = month.atDay(15);
        LocalDate d20 = month.atDay(20);

        UUID onTime = rawTask(600, d20, "DONE", null, null);
        baselineOf(onTime, 480, d20);
        done(onTime, an, at(month.atDay(10)));
        UUID late = rawTask(300, d5, "DONE", null, null);
        baselineOf(late, 300, d5);
        done(late, an, at(month.atDay(10)));
        UUID noBaseline = rawTask(240, d20, "DONE", null, null);
        done(noBaseline, an, at(month.atDay(12)));

        UUID parent = rawTask(600, d20, "DONE", null, null);
        done(parent, an, at(month.atDay(10)));
        UUID child = rawTask(120, null, "DONE", null, parent);
        done(child, an, at(month.atDay(9)));
        UUID common = rawTask(60, d20, "DONE", null, null);
        jdbc.update("update work_items set is_common = true where id = ?", common);
        done(common, an, at(month.atDay(10)));
        UUID cancelled = rawTask(60, d15, "CANCELLED", null, null);
        assign(cancelled, an);

        UUID overdue = rawTask(480, d15, "IN_PROGRESS", null, null);
        baselineOf(overdue, 480, d15);
        assign(overdue, an);
        // Xong lần đầu trong tháng, mở lại, xong lần nữa tháng sau
        UUID reopened = rawTask(480, d20, "DONE", null, null);
        baselineOf(reopened, 480, d20);
        done(reopened, an, at(month.atDay(18)));
        event(reopened, "STATUS_CHANGED", "DONE", "IN_PROGRESS", at(next.atDay(2)));
        event(reopened, "STATUS_CHANGED", "IN_PROGRESS", "DONE", at(next.atDay(4)));
        // Hạn trong tháng, xong tháng sau: trễ ở tháng của hạn, không tính lại tháng sau
        UUID doneNextMonth = rawTask(480, month.atEndOfMonth(), "DONE", null, null);
        done(doneNextMonth, an, at(next.atDay(3)));
        // Xong khi giao cho Binh, sau đó giao lại cho An: tính cho Binh
        UUID binhs = rawTask(120, d20, "DONE", null, null);
        done(binhs, binh, at(month.atDay(11)));
        assign(binhs, an);

        Map<UUID, KpiTaskRef> anMonth = byTask(taskQueryService.kpiTasksOf(List.of(an), month));
        assertThat(anMonth.keySet()).containsExactlyInAnyOrder(onTime, late, noBaseline, overdue,
                reopened, doneNextMonth);
        assertThat(anMonth.get(onTime)).satisfies(r -> {
            assertThat(r.onTime()).isTrue();
            assertThat(r.baselineEstimateMinutes()).isEqualTo(480);
            assertThat(r.noBaseline()).isFalse();
            assertThat(r.projectId()).isEqualTo(project);
        });
        assertThat(anMonth.get(late).onTime()).isFalse();
        assertThat(anMonth.get(noBaseline)).satisfies(r -> {
            assertThat(r.noBaseline()).isTrue();
            assertThat(r.baselineEstimateMinutes()).isEqualTo(240);
        });
        assertThat(anMonth.get(overdue)).satisfies(r -> {
            assertThat(r.onTime()).isFalse();
            assertThat(r.firstCompletedAt()).isNull();
        });
        assertThat(anMonth.get(reopened).onTime()).isTrue();
        assertThat(anMonth.get(doneNextMonth).onTime()).isFalse();

        assertThat(byTask(taskQueryService.kpiTasksOf(List.of(an), next))).isEmpty();
        assertThat(byTask(taskQueryService.kpiTasksOf(List.of(binh), month)).keySet()).containsExactly(binhs);
        assertThat(byTask(taskQueryService.kpiTasksOf(List.of(an, binh), month))).hasSize(7);
    }

    // ===== Hàm phụ

    private String createTask(UUID assignee, int estimate, LocalDate due) throws Exception {
        return read(send(post("/api/projects/" + project + "/tasks"), lanToken,
                "{\"title\": \"Việc\", \"assigneeId\": \"%s\", \"estimateMinutes\": %d, \"dueDate\": \"%s\"}"
                        .formatted(assignee, estimate, due)).andExpect(status().isCreated()), "$.data.card.id");
    }

    private ResultActions edit(String token, String id, UUID assignee, int estimate, LocalDate due, Integer remaining)
            throws Exception {
        return send(put("/api/tasks/" + id), token, """
                {"title": "Việc", "assigneeId": "%s", "estimateMinutes": %d, "dueDate": "%s", "remainingMinutes": %s,
                 "version": %d}
                """.formatted(assignee, estimate, due, remaining, version(id)));
    }

    private void move(String token, String id, String to) throws Exception {
        send(post("/api/tasks/" + id + "/transitions"), token,
                "{\"to\": \"%s\", \"version\": %d}".formatted(to, version(id))).andExpect(status().isOk());
    }

    private ResultActions detail(String id) throws Exception {
        String key = jdbc.queryForObject("select task_key from work_items where id = ?::uuid", String.class, id);
        return send(get("/api/tasks/by-key/" + key), lanToken, null).andExpect(status().isOk());
    }

    private int version(String id) {
        return jdbc.queryForObject("select version from work_items where id = ?::uuid", Integer.class, id);
    }

    private List<String> kinds(String id) {
        return jdbc.queryForList("select kind from work_item_history where work_item_id = ?::uuid", String.class, id);
    }

    private UUID rawTask(Integer estimate, LocalDate due, String status, Instant startedAt, UUID parent) {
        int number = nextNumber++;
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into work_items (id, project_id, number, task_key, parent_id, title, status, estimate_minutes,
                                        due_date, started_at)
                values (?, ?, ?, ?, ?, 'Việc', ?, ?, ?, ?)
                """, id, project, number, "BL-" + number, parent, status, estimate,
                due == null ? null : java.sql.Date.valueOf(due), startedAt == null ? null : Timestamp.from(startedAt));
        return id;
    }

    private void baselineOf(UUID task, int estimate, LocalDate due) {
        jdbc.update("""
                update work_items set baseline_estimate_minutes = ?, baseline_due_date = ?, baseline_set_at = now()
                where id = ?
                """, estimate, java.sql.Date.valueOf(due), task);
    }

    private void assign(UUID task, UUID employee) {
        jdbc.update("update work_items set assignee_employee_id = ? where id = ?", employee, task);
        event(task, "ASSIGNEE_CHANGED", null, employee.toString(), Instant.now(clock));
    }

    // Giao cho người đó trước lúc xong, rồi chuyển DONE; completed_at như ứng dụng ghi.
    private void done(UUID task, UUID employee, Instant when) {
        jdbc.update("update work_items set assignee_employee_id = ?, completed_at = ? where id = ?", employee,
                Timestamp.from(when), task);
        event(task, "ASSIGNEE_CHANGED", null, employee.toString(), when.minusSeconds(86400));
        event(task, "STATUS_CHANGED", "IN_PROGRESS", "DONE", when);
    }

    private void event(UUID task, String kind, String from, String to, Instant when) {
        jdbc.update("""
                insert into work_item_history (work_item_id, project_id, kind, from_value, to_value, occurred_at)
                values (?, ?, ?, ?, ?, ?)
                """, task, project, kind, from, to, Timestamp.from(when));
    }

    private Map<String, Object> baseline(UUID task) {
        return jdbc.queryForMap("""
                select baseline_estimate_minutes, baseline_due_date, baseline_set_at from work_items where id = ?
                """, task);
    }

    private static Instant at(LocalDate day) {
        return day.atTime(10, 0).atZone(ZONE).toInstant();
    }

    private static Map<UUID, KpiTaskRef> byTask(List<KpiTaskRef> rows) {
        assertThat(rows.stream().map(KpiTaskRef::taskId).distinct().count()).isEqualTo(rows.size());
        return rows.stream().collect(java.util.stream.Collectors.toMap(KpiTaskRef::taskId, r -> r));
    }

    private void member(UUID employee) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(project);
        row.setEmployeeId(employee);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(50);
        row.setFromDate(today.minusDays(400));
        memberRepository.saveAndFlush(row);
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
