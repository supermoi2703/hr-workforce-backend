package com.hrmworkforce.backend.modules.project;

import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Kịch bản T1–T26 ở đặc tả mục 12, đi qua HTTP thật. Mã T ghi ở tên hoặc comment của từng test.
@Transactional
class ProjectFlowIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private OrgTestData org;
    @Autowired
    private OrgQueryService orgQueryService;
    @Autowired
    private JdbcTemplate jdbc;

    private String manager;
    private String lan;
    private String an;
    private String binh;
    private String viewer;
    private String outsider;
    private String hr;
    private UUID lanId;
    private UUID anId;
    private UUID binhId;
    private UUID viewerId;
    private String projectId;
    private LocalDate nextMonday;

    @BeforeEach
    void setUp() throws Exception {
        rolePermissionService.evictAll();
        UUID office = org.office("PF-HN");
        manager = token("pf.manager@test.com", RoleCodes.MANAGER, office, null);
        User lanUser = people.person("pf.lan@test.com", RoleCodes.EMPLOYEE, office);
        lanId = lanUser.getEmployeeId();
        lan = tokens.bearer(lanUser);
        User anUser = people.person("pf.an@test.com", RoleCodes.EMPLOYEE, office);
        anId = anUser.getEmployeeId();
        an = tokens.bearer(anUser);
        User binhUser = people.person("pf.binh@test.com", RoleCodes.EMPLOYEE, office);
        binhId = binhUser.getEmployeeId();
        binh = tokens.bearer(binhUser);
        User viewerUser = people.person("pf.viewer@test.com", RoleCodes.EMPLOYEE, office);
        viewerId = viewerUser.getEmployeeId();
        viewer = tokens.bearer(viewerUser);
        outsider = token("pf.out@test.com", RoleCodes.EMPLOYEE, office, null);
        hr = token("pf.hr@test.com", RoleCodes.HR, office, null);
        nextMonday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusWeeks(2)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        projectId = id(call(post("/api/projects"), manager, """
                {"code":"PF","name":"Demo","type":"INTERNAL","pmEmployeeId":"%s","sprintEnabled":true}
                """.formatted(lanId)).andExpect(status().isCreated()));
        member(anId, "MEMBER");
        member(binhId, "MEMBER");
        member(viewerId, "VIEWER");
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    private String token(String email, String role, UUID office, UUID team) {
        return tokens.bearer(people.person(email, role, office));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        request.header("Authorization", token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token) throws Exception {
        return call(request, token, null);
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.data.id");
    }

    private static <T> T read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private void member(UUID employee, String role) throws Exception {
        call(post("/api/projects/" + projectId + "/members"), lan,
                "{\"employeeId\":\"%s\",\"role\":\"%s\"}".formatted(employee, role)).andExpect(status().isOk());
    }

    private ResultActions task(String token, String extra) throws Exception {
        return call(post("/api/projects/" + projectId + "/tasks"), token, "{\"title\":\"Việc\"%s}".formatted(extra));
    }

    private String taskId(String extra) throws Exception {
        return read(task(lan, extra).andExpect(status().isCreated()), "$.data.card.id");
    }

    private int version(String key) throws Exception {
        return read(call(get("/api/tasks/by-key/" + key), lan), "$.data.card.version");
    }

    private void leave(UUID employee, LocalDate day) {
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'ANNUAL', ?, ?, 'FULL_DAY', 1, 'test', 'APPROVED')
                """, employee, day, day);
    }

    @Test
    void t1_employeeCannotCreateProjectOrTeam() throws Exception {
        call(post("/api/projects"), an, "{\"code\":\"NO\",\"name\":\"x\",\"type\":\"INTERNAL\",\"pmEmployeeId\":\"%s\"}".formatted(anId))
                .andExpect(status().isForbidden());
        call(post("/api/work-teams"), an, "{\"code\":\"NO\",\"name\":\"x\"}").andExpect(status().isForbidden());
    }

    @Test
    void t2_duplicateProjectCode() throws Exception {
        call(post("/api/projects"), manager, "{\"code\":\"PF\",\"name\":\"x\",\"type\":\"INTERNAL\",\"pmEmployeeId\":\"%s\"}".formatted(lanId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CODE_EXISTS"));
    }

    @Test
    void pmBecomesMemberWithPmRole() throws Exception {
        call(get("/api/projects/by-code/PF"), lan)
                .andExpect(jsonPath("$.data.myRole").value("PM"))
                .andExpect(jsonPath("$.data.can.manageMembers").value(true));
        call(get("/api/projects/by-code/PF"), an).andExpect(jsonPath("$.data.can.manageMembers").value(false));
    }

    @Test
    void t3_attachTeamKeepsExistingRole_t4_personInTwoTeamsStays() throws Exception {
        String teamA = id2(call(post("/api/work-teams"), manager, "{\"code\":\"TEAM-A\",\"name\":\"A\"}"));
        String teamB = id2(call(post("/api/work-teams"), manager, "{\"code\":\"TEAM-B\",\"name\":\"B\"}"));
        User chi = people.person("pf.chi@test.com", RoleCodes.EMPLOYEE, org.office("PF-DN"));
        for (UUID person : List.of(viewerId, chi.getEmployeeId())) {
            call(put("/api/work-teams/" + teamA + "/members/" + person), manager).andExpect(status().isOk());
        }
        call(put("/api/work-teams/" + teamB + "/members/" + chi.getEmployeeId()), manager).andExpect(status().isOk());

        call(post("/api/projects/" + projectId + "/teams"), lan, "{\"workTeamId\":\"%s\"}".formatted(teamA))
                .andExpect(status().isOk());
        call(post("/api/projects/" + projectId + "/teams"), lan, "{\"workTeamId\":\"%s\"}".formatted(teamB))
                .andExpect(status().isOk());
        call(get("/api/projects/" + projectId + "/members"), lan)
                .andExpect(jsonPath("$.data.teams", hasSize(2)))
                .andExpect(jsonPath("$.data.members[?(@.person.id=='%s')].role".formatted(viewerId), contains("VIEWER")))
                .andExpect(jsonPath("$.data.members[?(@.person.id=='%s')].role".formatted(chi.getEmployeeId()), contains("MEMBER")));

        call(delete("/api/projects/" + projectId + "/teams/" + teamA), lan).andExpect(status().isOk());
        call(get("/api/projects/" + projectId + "/members"), lan)
                .andExpect(jsonPath("$.data.members[?(@.person.id=='%s')].role".formatted(chi.getEmployeeId()), contains("MEMBER")));

        call(delete("/api/projects/" + projectId + "/teams/" + teamB), lan).andExpect(status().isOk());
        call(get("/api/projects/" + projectId + "/members"), lan)
                .andExpect(jsonPath("$.data.members[?(@.person.id=='%s')]".formatted(chi.getEmployeeId()), hasSize(0)));
    }

    private static String id2(ResultActions result) throws Exception {
        return read(result.andExpect(status().isCreated()), "$.data.team.id");
    }

    @Test
    void t26_workTeamDoesNotChangeDirectManager() throws Exception {
        var before = orgQueryService.managerOf(anId);
        String team = id2(call(post("/api/work-teams"), manager, "{\"code\":\"TEAM-C\",\"name\":\"C\"}"));
        call(put("/api/work-teams/" + team + "/members/" + anId), manager).andExpect(status().isOk());
        call(post("/api/projects/" + projectId + "/teams"), lan, "{\"workTeamId\":\"%s\"}".formatted(team));
        assertThat(orgQueryService.managerOf(anId)).isEqualTo(before);
    }

    @Test
    void outsiderCannotManageTeam() throws Exception {
        String team = id2(call(post("/api/work-teams"), manager, "{\"code\":\"TEAM-D\",\"name\":\"D\"}"));
        call(put("/api/work-teams/" + team + "/members/" + anId), outsider).andExpect(status().isForbidden());
    }

    @Test
    void t5_removingMemberUnassignsTheirOpenTasks() throws Exception {
        String key = read(task(lan, ",\"assigneeId\":\"%s\"".formatted(anId)), "$.data.card.key");
        call(delete("/api/projects/" + projectId + "/members/" + anId), lan).andExpect(status().isOk());
        call(get("/api/tasks/by-key/" + key), lan).andExpect(jsonPath("$.data.card.assignee").doesNotExist());
        call(delete("/api/projects/" + projectId + "/members/" + lanId), manager)
                .andExpect(jsonPath("$.code").value("PROJECT_PM_REMOVAL"));
    }

    @Test
    void t6_outsiderGets404() throws Exception {
        String key = read(task(lan, ""), "$.data.card.key");
        call(get("/api/projects/by-code/PF"), outsider).andExpect(status().isNotFound());
        call(get("/api/tasks/by-key/" + key), outsider).andExpect(status().isNotFound());
    }

    @Test
    void t7_hrSeesOverviewButNotTasks() throws Exception {
        String key = read(task(lan, ""), "$.data.card.key");
        call(get("/api/projects/" + projectId + "/overview"), hr).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recentEvents", hasSize(0)));
        call(get("/api/projects/" + projectId + "/board"), hr).andExpect(status().isNotFound());
        call(get("/api/tasks/by-key/" + key), hr).andExpect(status().isNotFound());
    }

    @Test
    void t8_viewerCannotCreateTaskButCanComment() throws Exception {
        task(viewer, "").andExpect(status().isForbidden());
        String id = taskId("");
        call(post("/api/tasks/" + id + "/comments"), viewer, "{\"body\":\"ok\"}").andExpect(status().isCreated());
    }

    @Test
    void t9_memberCannotEditSomeoneElsesTask_t10_norCancel() throws Exception {
        ResultActions created = task(lan, ",\"assigneeId\":\"%s\"".formatted(binhId));
        String id = read(created, "$.data.card.id");
        int version = read(created, "$.data.card.version");
        String move = "{\"to\":\"IN_PROGRESS\",\"version\":%d}".formatted(version);
        call(post("/api/tasks/" + id + "/transitions"), an, move).andExpect(status().isForbidden());
        ResultActions moved = call(post("/api/tasks/" + id + "/transitions"), binh, move).andExpect(status().isOk());
        int next = read(moved, "$.data.card.version");
        call(post("/api/tasks/" + id + "/transitions"), binh, "{\"to\":\"CANCELLED\",\"version\":%d}".formatted(next))
                .andExpect(status().isForbidden());
    }

    @Test
    void t11_taskNumbersIncrease() throws Exception {
        String first = read(task(lan, ""), "$.data.card.key");
        String second = read(task(an, ""), "$.data.card.key");
        assertThat(first).isEqualTo("PF-1");
        assertThat(second).isEqualTo("PF-2");
    }

    @Test
    void t12_staleVersionIsRejected() throws Exception {
        ResultActions created = task(lan, "");
        String id = read(created, "$.data.card.id");
        int version = read(created, "$.data.card.version");
        call(post("/api/tasks/" + id + "/transitions"), lan, "{\"to\":\"IN_PROGRESS\",\"version\":%d}".formatted(version))
                .andExpect(status().isOk());
        call(post("/api/tasks/" + id + "/transitions"), lan, "{\"to\":\"DONE\",\"version\":%d}".formatted(version))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void t13_transitionsMaintainTimestampsAndRemaining() throws Exception {
        ResultActions created = task(lan, ",\"estimateMinutes\":480");
        String id = read(created, "$.data.card.id");
        int v = read(created, "$.data.card.version");
        ResultActions started = call(post("/api/tasks/" + id + "/transitions"), lan, "{\"to\":\"IN_PROGRESS\",\"version\":%d}".formatted(v));
        started.andExpect(jsonPath("$.data.startedAt").exists());
        v = read(started, "$.data.card.version");
        ResultActions done = call(post("/api/tasks/" + id + "/transitions"), lan, "{\"to\":\"DONE\",\"version\":%d}".formatted(v));
        done.andExpect(jsonPath("$.data.completedAt").exists()).andExpect(jsonPath("$.data.card.remainingMinutes").value(0));
        v = read(done, "$.data.card.version");
        call(post("/api/tasks/" + id + "/transitions"), lan, "{\"to\":\"TODO\",\"version\":%d}".formatted(v))
                .andExpect(jsonPath("$.data.completedAt").doesNotExist())
                .andExpect(jsonPath("$.data.startedAt").exists())
                .andExpect(jsonPath("$.data.card.remainingMinutes").value(480));
    }

    @Test
    void t14_linkCycleIsRejected_blockedFlagFollowsBlocker() throws Exception {
        ResultActions a = task(lan, "");
        ResultActions b = task(lan, "");
        String idA = read(a, "$.data.card.id");
        String keyA = read(a, "$.data.card.key");
        String keyB = read(b, "$.data.card.key");
        call(post("/api/tasks/" + idA + "/links"), lan, "{\"targetKey\":\"%s\",\"direction\":\"BLOCKS\"}".formatted(keyB))
                .andExpect(status().isOk());
        call(post("/api/tasks/" + idA + "/links"), lan, "{\"targetKey\":\"%s\",\"direction\":\"BLOCKED_BY\"}".formatted(keyB))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TASK_LINK_CYCLE"));
        call(get("/api/tasks/by-key/" + keyB), lan).andExpect(jsonPath("$.data.card.blocked").value(true));
        call(post("/api/tasks/" + idA + "/transitions"), lan, "{\"to\":\"DONE\",\"version\":%d}".formatted(version(keyA)));
        call(get("/api/tasks/by-key/" + keyB), lan).andExpect(jsonPath("$.data.card.blocked").value(false));
    }

    @Test
    void t15_assigneeMustBeWorkingMember() throws Exception {
        task(lan, ",\"assigneeId\":\"%s\"".formatted(UUID.randomUUID()))
                .andExpect(jsonPath("$.code").value("PROJECT_MEMBER_INVALID"));
        task(lan, ",\"assigneeId\":\"%s\"".formatted(viewerId))
                .andExpect(jsonPath("$.code").value("PROJECT_MEMBER_INVALID"));
    }

    @Test
    void t16_oneActiveSprint_t17_closeReturnsOpenTasksToBacklog() throws Exception {
        String body = "{\"name\":\"S\",\"startDate\":\"%s\",\"endDate\":\"%s\"}".formatted(nextMonday, nextMonday.plusDays(4));
        String first = id(call(post("/api/projects/" + projectId + "/sprints"), lan, body).andExpect(status().isCreated()));
        String second = id(call(post("/api/projects/" + projectId + "/sprints"), lan, body));
        ResultActions created = task(lan, ",\"estimateMinutes\":120,\"sprintId\":\"%s\"".formatted(first));
        String key = read(created, "$.data.card.key");

        call(post("/api/sprints/" + first + "/start"), lan).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.committedMinutes").value(120));
        call(post("/api/sprints/" + second + "/start"), lan).andExpect(jsonPath("$.code").value("SPRINT_ALREADY_ACTIVE"));
        call(post("/api/sprints/" + first + "/start"), an).andExpect(status().isForbidden());

        call(post("/api/sprints/" + first + "/close"), lan).andExpect(status().isOk());
        call(get("/api/tasks/by-key/" + key), lan).andExpect(jsonPath("$.data.card.sprintId").doesNotExist());
    }

    @Test
    void sprintNeedsTheProjectSwitch() throws Exception {
        String other = id(call(post("/api/projects"), manager,
                "{\"code\":\"KB\",\"name\":\"x\",\"type\":\"INTERNAL\",\"pmEmployeeId\":\"%s\"}".formatted(lanId)));
        call(post("/api/projects/" + other + "/sprints"), lan,
                "{\"name\":\"S\",\"startDate\":\"%s\",\"endDate\":\"%s\"}".formatted(nextMonday, nextMonday.plusDays(4)))
                .andExpect(jsonPath("$.code").value("SPRINT_DISABLED"));
    }

    @Test
    void t20_leaveOnDueDateIsARisk_t21_reassignClearsIt_t22_suggestionRanksFreePeopleFirst() throws Exception {
        LocalDate due = nextMonday.plusDays(1);
        ResultActions created = task(lan, ",\"assigneeId\":\"%s\",\"dueDate\":\"%s\",\"estimateMinutes\":240".formatted(anId, due));
        String id = read(created, "$.data.card.id");
        call(get("/api/projects/" + projectId + "/risks"), lan).andExpect(jsonPath("$.data", hasSize(0)));

        leave(anId, due);
        leave(binhId, due);
        call(get("/api/projects/" + projectId + "/risks"), lan)
                .andExpect(jsonPath("$.data[0].codes", hasItem("DUE_ON_LEAVE")))
                .andExpect(jsonPath("$.data[0].high").value(true));

        ResultActions suggestions = call(get("/api/tasks/" + id + "/assignee-suggestions"), lan).andExpect(status().isOk());
        suggestions.andExpect(jsonPath("$.data[0].person.id").value(lanId.toString()))
                .andExpect(jsonPath("$.data[?(@.person.id=='%s')].onLeaveOnDue".formatted(binhId), contains(true)));
        call(get("/api/tasks/" + id + "/assignee-suggestions"), an).andExpect(status().isForbidden());

        int version = read(created, "$.data.card.version");
        call(post("/api/tasks/" + id + "/assign"), lan, "{\"assigneeId\":\"%s\",\"version\":%d}".formatted(lanId, version))
                .andExpect(status().isOk());
        call(get("/api/projects/" + projectId + "/risks"), lan).andExpect(jsonPath("$.data", hasSize(0)));
        call(get("/api/tasks/" + id + "/events"), lan)
                .andExpect(jsonPath("$.data[?(@.kind=='ASSIGNEE_CHANGED')]", hasSize(2)));
        call(get("/api/projects/" + projectId + "/metrics"), lan).andExpect(jsonPath("$.data.reassignCount").value(1));
    }

    @Test
    void capacityGridSubtractsApprovedLeave() throws Exception {
        task(lan, ",\"assigneeId\":\"%s\",\"dueDate\":\"%s\",\"estimateMinutes\":2400".formatted(anId, nextMonday.plusDays(4)));
        leave(anId, nextMonday.plusDays(3));
        ResultActions grid = call(get("/api/projects/" + projectId + "/capacity").param("from", nextMonday.toString()).param("weeks", "1"), lan)
                .andExpect(status().isOk());
        grid.andExpect(jsonPath("$.data.people[?(@.person.id=='%s')].weeks[0].capacityMinutes".formatted(anId), contains(1920)))
                .andExpect(jsonPath("$.data.people[?(@.person.id=='%s')].weeks[0].loadMinutes".formatted(anId), contains(2400)))
                .andExpect(jsonPath("$.data.people[?(@.person.id=='%s')].weeks[0].flags[0]".formatted(anId), contains("OVERLOADED")));
    }

    @Test
    void t23_cannotLogFutureOrFullLeaveDay_t24_logAndUndo_t25_cannotDeleteTaskWithTime() throws Exception {
        String id = taskId(",\"assigneeId\":\"%s\",\"estimateMinutes\":480".formatted(anId));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        call(post("/api/tasks/" + id + "/worklogs"), an, "{\"workDate\":\"%s\",\"minutes\":60}".formatted(today.plusDays(1)))
                .andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED"));
        call(post("/api/tasks/" + id + "/worklogs"), an, "{\"workDate\":\"%s\",\"minutes\":50}".formatted(today))
                .andExpect(jsonPath("$.code").value("WORKLOG_STEP"));
        call(post("/api/tasks/" + id + "/worklogs"), viewer, "{\"workDate\":\"%s\",\"minutes\":60}".formatted(today))
                .andExpect(status().isForbidden());
        LocalDate yesterday = today.minusDays(1);
        leave(anId, yesterday);
        call(post("/api/tasks/" + id + "/worklogs"), an, "{\"workDate\":\"%s\",\"minutes\":60}".formatted(yesterday))
                .andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED"));

        String worklog = id(call(post("/api/tasks/" + id + "/worklogs"), an, "{\"workDate\":\"%s\",\"minutes\":120}".formatted(today))
                .andExpect(status().isCreated()));
        String key = "PF-1";
        call(get("/api/tasks/by-key/" + key), an)
                .andExpect(jsonPath("$.data.card.loggedMinutes").value(120))
                .andExpect(jsonPath("$.data.card.remainingMinutes").value(360));
        call(delete("/api/tasks/" + id), lan).andExpect(jsonPath("$.code").value("TASK_HAS_WORKLOG"));

        call(delete("/api/worklogs/" + worklog), binh).andExpect(status().isForbidden());
        call(delete("/api/worklogs/" + worklog), an).andExpect(status().isOk());
        call(get("/api/tasks/by-key/" + key), an)
                .andExpect(jsonPath("$.data.card.loggedMinutes").value(0))
                .andExpect(jsonPath("$.data.card.remainingMinutes").value(480));
        call(delete("/api/tasks/" + id), lan).andExpect(status().isOk());
    }

    @Test
    void myWorkListsOpenTasksAcrossProjects() throws Exception {
        task(lan, ",\"assigneeId\":\"%s\",\"dueDate\":\"%s\"".formatted(anId, nextMonday));
        call(get("/api/my-work"), an).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tasks", hasSize(1)))
                .andExpect(jsonPath("$.data.tasks[0].projectCode").value("PF"));
    }

    @Test
    void closedProjectIsReadOnly() throws Exception {
        call(post("/api/projects/" + projectId + "/close"), lan).andExpect(status().isOk());
        task(lan, "").andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        call(post("/api/projects/" + projectId + "/close"), an).andExpect(status().isForbidden());
        call(post("/api/projects/" + projectId + "/reopen"), lan).andExpect(status().isOk());
    }

    @Test
    void listShowsOnlyVisibleProjects() throws Exception {
        call(get("/api/projects"), an).andExpect(jsonPath("$.data.content", hasSize(1)));
        call(get("/api/projects"), outsider).andExpect(jsonPath("$.data.content", hasSize(0)));
        call(get("/api/projects"), hr).andExpect(jsonPath("$.data.content[?(@.code=='PF')]", hasSize(1)));
    }
}
