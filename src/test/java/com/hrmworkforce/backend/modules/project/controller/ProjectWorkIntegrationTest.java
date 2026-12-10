package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.worklog.event.WorklogDeletedEvent;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản ở docs/de-xuat/dieu-phoi-cong-viec.md mục 14: thành viên, việc, sprint, giờ, đóng dự án, người nghỉ.
 Công ty mẫu: Chi là trưởng phòng PTPM, Lan là PM dự án PW, An và Binh là thành viên, Viet quan sát, Dung ngoài dự án,
 Ha là HR. Dự án bắt đầu 60 ngày trước để có ngày đã qua mà log giờ.
 */
@Transactional
@RecordApplicationEvents
class ProjectWorkIntegrationTest extends AbstractIntegrationTest {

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
    private ApplicationEventPublisher publisher;
    @Autowired
    private Clock clock;
    @Autowired
    private ApplicationEvents events;

    private UUID hn;
    private UUID ptpm;
    private UUID backend;
    private UUID lan;
    private UUID an;
    private UUID binh;
    private UUID viet;
    private UUID dung;
    private String chiToken;
    private String lanToken;
    private String anToken;
    private String binhToken;
    private String vietToken;
    private String dungToken;
    private String hrToken;
    private String adminToken;
    private UUID project;
    private LocalDate today;
    private LocalDate workday;

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        // Thứ Hai gần nhất đã qua: ngày làm việc chắc chắn, không phụ thuộc hôm chạy test.
        workday = today.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        hn = org.office("PWHN");
        ptpm = org.department("PWDEV", false);
        UUID sales = org.department("PWSALE", false);
        backend = org.team("PWBACK", ptpm);
        UUID chi = org.employee("Chi", hn, ptpm, null);
        lan = org.employee("Lan", hn, sales, null);
        an = org.employee("An", hn, ptpm, backend);
        binh = org.employee("Binh", hn, ptpm, backend);
        viet = org.employee("Viet", hn, ptpm, null);
        dung = org.employee("Dung", hn, sales, null);
        UUID ha = org.employee("Ha", hn, sales, null);
        org.head(ptpm, chi);
        chiToken = token("chi@work.test", RoleCodes.MANAGER, chi);
        lanToken = token("lan@work.test", RoleCodes.EMPLOYEE, lan);
        anToken = token("an@work.test", RoleCodes.EMPLOYEE, an);
        binhToken = token("binh@work.test", RoleCodes.EMPLOYEE, binh);
        vietToken = token("viet@work.test", RoleCodes.EMPLOYEE, viet);
        dungToken = token("dung@work.test", RoleCodes.EMPLOYEE, dung);
        hrToken = token("ha@work.test", RoleCodes.HR, ha);
        adminToken = tokens.bearer(users.create("admin@work.test", UserStatus.ACTIVE, RoleCodes.ADMIN));

        project = uuid(send(post("/api/projects"), chiToken, """
                {"code": "PW", "name": "Work", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50, "startDate": "%s",
                 "sprintEnabled": true}
                """.formatted(ptpm, hn, lan, today.minusDays(60))).andExpect(status().isCreated()));
        member(an, 50);
        member(binh, 50);
        send(post("/api/projects/" + project + "/observers"), lanToken, "{\"employeeId\": \"" + viet + "\"}")
                .andExpect(status().isCreated());
    }

    // ===== Thêm người vào dự án

    @Test
    void t2_pickFromOrgTeamAndUntickWhoIsNotNeeded() throws Exception {
        UUID other = uuid(send(post("/api/projects"), chiToken, """
                {"code": "PWB", "name": "Next", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 25, "startDate": "%s"}
                """.formatted(ptpm, hn, lan, today)));

        send(get("/api/projects/" + other + "/member-candidates").param("sourceProjectId", project.toString()), lanToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')]".formatted(an), hasSize(1)))
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')]".formatted(viet), hasSize(0)));

        // Bỏ tick Binh: chỉ đề xuất An. Vào dự án qua đề xuất phân bổ có duyệt (3.4).
        send(post("/api/projects/" + other + "/allocation-requests"), lanToken, proposeJson(25, an))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].employee.id").value(an.toString()));

        send(get("/api/projects/" + project + "/members"), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')]".formatted(binh), hasSize(1)));
    }

    @Test
    void t3_personAlreadyInProjectIsMarkedWithTheirLoad() throws Exception {
        send(get("/api/projects/" + project + "/member-candidates").param("sourceTeamId", backend.toString())
                        .param("from", today.toString()), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')].alreadyInProject".formatted(an), contains(true)))
                // Tải tính từ task (workload bước 3): An chưa có việc nên xanh, 0 giờ
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')].load.zone".formatted(an), contains("GREEN")))
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')].load.peakWeek.loadMinutes".formatted(an),
                        contains(0)));
    }

    @Test
    void emptyPersonIdIsRejected() throws Exception {
        send(post("/api/projects/" + project + "/allocation-requests"), lanToken,
                "{\"employeeIds\": [null], \"percent\": 25, \"fromDate\": \"%s\"}".formatted(today))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyPmHeadAndAdminProposePeople() throws Exception {
        String body = proposeJson(25, dung);
        send(post("/api/projects/" + project + "/allocation-requests"), anToken, body).andExpect(status().isForbidden());
        send(post("/api/projects/" + project + "/allocation-requests"), hrToken, body).andExpect(status().isForbidden());
        send(post("/api/projects/" + project + "/allocation-requests"), chiToken, body).andExpect(status().isCreated());
    }

    @Test
    void t4_removingMemberUnassignsOpenTasksAndCutsAccessToday() throws Exception {
        String key = key(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)));
        send(post("/api/projects/" + project + "/members/" + an + "/end"), lanToken, null).andExpect(status().isOk());

        send(get("/api/tasks/by-key/" + key), lanToken, null).andExpect(jsonPath("$.data.card.assignee").value(nullValue()));
        send(get("/api/tasks/by-key/" + key), anToken, null).andExpect(status().isNotFound());
    }

    // ===== Lộ thông tin

    @Test
    void t5_t6_outsiderAndHrSeeOnlyWhatTheyShould() throws Exception {
        String key = key(task(lanToken, ""));
        send(get("/api/tasks/by-key/" + key), dungToken, null).andExpect(status().isNotFound());
        send(get("/api/projects/by-code/PW"), dungToken, null).andExpect(status().isOk());
        send(get("/api/projects/" + project + "/board"), dungToken, null).andExpect(status().isForbidden());
        send(get("/api/projects/" + project + "/overview"), dungToken, null).andExpect(status().isForbidden());

        // HR văn phòng không mở tổng quan dự án (có % của cả đội); HR toàn công ty mở được, không thấy nội dung việc
        send(get("/api/projects/" + project + "/overview"), hrToken, null).andExpect(status().isForbidden());
        send(get("/api/projects/" + project + "/overview"), companyHrToken(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.recentEvents", hasSize(0)));
        send(get("/api/tasks/by-key/" + key), hrToken, null).andExpect(status().isNotFound());
    }

    @Test
    void membersDoNotSeeColleaguesLeaveOrAllocation() throws Exception {
        String sprint = id2(send(post("/api/projects/" + project + "/sprints"), lanToken, sprintJson()));
        send(get("/api/projects/" + project + "/capacity"), anToken, null).andExpect(status().isForbidden());
        send(get("/api/projects/" + project + "/risks"), anToken, null).andExpect(status().isForbidden());
        send(get("/api/sprints/" + sprint + "/capacity"), anToken, null).andExpect(status().isForbidden());
        send(get("/api/projects/" + project + "/capacity"), lanToken, null).andExpect(status().isOk());
        send(get("/api/projects/" + project + "/capacity"), hrToken, null).andExpect(status().isForbidden());
        send(get("/api/projects/" + project + "/capacity"), companyHrToken(), null).andExpect(status().isOk());
        send(get("/api/projects/" + project + "/overview"), anToken, null).andExpect(jsonPath("$.data.risks").value(0));
    }

    @Test
    void sprintCapacityLeavesOutLoadInOtherProjects() throws Exception {
        // An còn 16 giờ việc ở dự án khác trong khoảng sprint
        UUID other = uuid(send(post("/api/projects"), chiToken, """
                {"code": "PWX", "name": "Other", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "startDate": "%s"}
                """.formatted(ptpm, hn, lan, today.minusDays(60))).andExpect(status().isCreated()));
        ProjectMember row = new ProjectMember();
        row.setProjectId(other);
        row.setEmployeeId(an);
        row.setRole(ProjectRole.MEMBER);
        row.setFromDate(today.minusDays(60));
        memberRepository.saveAndFlush(row);
        send(post("/api/projects/" + other + "/tasks"), lanToken, """
                {"title": "Việc khác", "assigneeId": "%s", "estimateMinutes": 960, "startDate": "%s", "dueDate": "%s"}
                """.formatted(an, today, today.plusDays(4))).andExpect(status().isCreated());
        String sprint = id2(send(post("/api/projects/" + project + "/sprints"), lanToken, sprintJson()));

        ResultActions result = send(get("/api/sprints/" + sprint + "/capacity"), lanToken, null)
                .andExpect(status().isOk());
        List<Integer> anMinutes = read(result, "$.data[?(@.person.id == '%s')].capacityMinutes".formatted(an));
        List<Integer> binhMinutes = read(result, "$.data[?(@.person.id == '%s')].capacityMinutes".formatted(binh));

        // Cùng văn phòng, không nghỉ: An còn ít hơn Bình đúng 16 giờ (không còn % phân bổ)
        assertThat(binhMinutes.getFirst()).isPositive();
        assertThat(binhMinutes.getFirst() - anMinutes.getFirst()).isEqualTo(960);
    }

    @Test
    void worklogNoteIsOnlyForTheAuthorAndManagers() throws Exception {
        String task = id3(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)));
        log(anToken, task, workday, 60, "Bí mật khách hàng").andExpect(status().isCreated());
        send(get("/api/tasks/" + task + "/worklogs"), anToken, null).andExpect(jsonPath("$.data[0].note").value("Bí mật khách hàng"));
        send(get("/api/tasks/" + task + "/worklogs"), lanToken, null).andExpect(jsonPath("$.data[0].note").value("Bí mật khách hàng"));
        send(get("/api/tasks/" + task + "/worklogs"), binhToken, null).andExpect(jsonPath("$.data[0].note").value(nullValue()));
        send(get("/api/tasks/" + task + "/worklogs"), vietToken, null).andExpect(jsonPath("$.data[0].note").value(nullValue()));
    }

    @Test
    void managerCanDeleteAnyLogAndTheAuthorIsTold() throws Exception {
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\", \"estimateMinutes\": 480".formatted(an));
        String task = id3(created);
        String anLog = id2(log(anToken, task, workday, 120, null).andExpect(status().isCreated()));
        log(binhToken, task, workday, 60, null).andExpect(status().isCreated());
        // Dòng mới nhất trước: [0] của Binh, [1] của An
        send(get("/api/tasks/" + task + "/worklogs"), binhToken, null)
                .andExpect(jsonPath("$.data[0].canDelete").value(true))
                .andExpect(jsonPath("$.data[1].canDelete").value(false));
        send(get("/api/tasks/" + task + "/worklogs"), lanToken, null)
                .andExpect(jsonPath("$.data[*].canDelete").value(contains(true, true)));
        send(get("/api/tasks/" + task + "/worklogs"), vietToken, null)
                .andExpect(jsonPath("$.data[*].canDelete").value(contains(false, false)));

        send(delete("/api/worklogs/" + anLog), binhToken, null).andExpect(status().isForbidden());
        send(delete("/api/worklogs/" + anLog), vietToken, null).andExpect(status().isForbidden());
        send(delete("/api/worklogs/" + anLog), lanToken, null).andExpect(status().isOk());
        send(get("/api/tasks/by-key/" + key(created)), lanToken, null)
                .andExpect(jsonPath("$.data.card.loggedMinutes").value(60));
        assertThat(events.stream(WorklogDeletedEvent.class).toList()).singleElement().satisfies(event -> {
            assertThat(event.employeeId()).isEqualTo(an);
            assertThat(event.taskKey()).isEqualTo(key(created));
            assertThat(event.workDate()).isEqualTo(workday);
            assertThat(event.minutes()).isEqualTo(120);
            assertThat(event.deletedByName()).isEqualTo("Lan");
        });
    }

    // ===== Quyền trên việc

    @Test
    void t7_t8_rolesOnTasks() throws Exception {
        task(vietToken, "").andExpect(status().isForbidden());
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\"".formatted(binh));
        String id = id3(created);
        int version = version(created);
        move(anToken, id, "IN_PROGRESS", version).andExpect(status().isForbidden());
        ResultActions moved = move(binhToken, id, "IN_PROGRESS", version).andExpect(status().isOk());
        move(binhToken, id, "CANCELLED", version(moved)).andExpect(status().isForbidden());
        move(lanToken, id, "CANCELLED", version(moved)).andExpect(status().isOk());
    }

    @Test
    void coordinatorsSeeMemberSkillsMembersDoNot() throws Exception {
        UUID java = skill("PWJAVA");
        UUID sql = skill("PWSQL");
        employeeSkill(an, java, 3, 4);
        employeeSkill(an, sql, 5, null);
        employeeSkill(dung, java, 5, 5);
        send(post("/api/projects/" + project + "/observers"), lanToken, "{\"employeeId\": \"" + dung + "\"}")
                .andExpect(status().isCreated());

        send(get("/api/projects/" + project + "/members"), lanToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].skills[*].name".formatted(an), contains("PWSQL", "PWJAVA")))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].skills[0].confirmed".formatted(an), contains(false)))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].skills[1].level".formatted(an), contains(4)))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].skills".formatted(binh), contains(empty())))
                // Người quan sát không nhận việc: không gửi kỹ năng của họ
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].skills".formatted(dung), contains(nullValue())));
        send(get("/api/projects/" + project + "/members"), anToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].skills").value(nullValue()));
    }

    @Test
    void membersAssignOnlyThemselvesOrNobody() throws Exception {
        // Tạo: cho người khác thì chặn; cho mình hoặc để trống thì được
        task(anToken, ",\"assigneeId\": \"%s\"".formatted(binh))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_ASSIGN_OTHERS_FORBIDDEN"));
        task(anToken, ",\"assigneeId\": \"%s\"".formatted(an)).andExpect(status().isCreated());
        ResultActions own = task(anToken, "").andExpect(status().isCreated());
        String id = id3(own);

        // Sửa / giao lại việc của mình sang người khác: chặn
        send(post("/api/tasks/" + id + "/assign"), anToken, "{\"assigneeId\": \"%s\", \"version\": %d}".formatted(binh, version(own)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_ASSIGN_OTHERS_FORBIDDEN"));
        send(put("/api/tasks/" + id), anToken, "{\"title\": \"Việc\", \"assigneeId\": \"%s\", \"version\": %d}"
                .formatted(binh, version(own)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_ASSIGN_OTHERS_FORBIDDEN"));
        ResultActions mine = send(post("/api/tasks/" + id + "/assign"), anToken,
                "{\"assigneeId\": \"%s\", \"version\": %d}".formatted(an, version(own))).andExpect(status().isOk());

        // PM giao cho người khác được; An (người tạo) vẫn sửa được việc đó nếu không đổi người làm
        ResultActions byPm = send(post("/api/tasks/" + id + "/assign"), lanToken,
                "{\"assigneeId\": \"%s\", \"version\": %d}".formatted(binh, version(mine))).andExpect(status().isOk());
        send(put("/api/tasks/" + id), anToken, "{\"title\": \"Việc đã đổi tên\", \"assigneeId\": \"%s\", \"version\": %d}"
                .formatted(binh, version(byPm)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.card.title").value("Việc đã đổi tên"));
    }

    @Test
    void t10_staleVersionIsRejected() throws Exception {
        ResultActions created = task(lanToken, "");
        move(lanToken, id3(created), "IN_PROGRESS", version(created)).andExpect(status().isOk());
        move(lanToken, id3(created), "DONE", version(created))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void t11_statusChangesKeepTimesAndRemaining() throws Exception {
        ResultActions created = task(lanToken, ",\"estimateMinutes\": 480");
        String id = id3(created);
        ResultActions started = move(lanToken, id, "IN_PROGRESS", version(created));
        started.andExpect(jsonPath("$.data.startedAt").exists());
        ResultActions done = move(lanToken, id, "DONE", version(started));
        done.andExpect(jsonPath("$.data.completedAt").exists()).andExpect(jsonPath("$.data.card.remainingMinutes").value(0));
        move(lanToken, id, "TODO", version(done))
                .andExpect(jsonPath("$.data.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.startedAt").exists())
                .andExpect(jsonPath("$.data.card.remainingMinutes").value(480));
    }

    // ===== Tiến độ việc ở danh sách dự án

    @Test
    void listShowsTaskSummaryOnlyToPeopleWhoSeeProjectNumbers() throws Exception {
        // 2 xong, 1 mở quá hạn, 1 mở chưa tới hạn; việc đã huỷ và việc chung không tính (cùng luật tab Tổng quan)
        String[] statuses = {"DONE", "DONE", "TODO", "IN_PROGRESS", "CANCELLED", "TODO"};
        for (int i = 0; i < statuses.length; i++) {
            task(lanToken, ",\"dueDate\": \"%s\"".formatted(today.plusDays(3))).andExpect(status().isCreated());
        }
        List<UUID> ids = jdbc.queryForList("select id from work_items where project_id = ? order by created_at, id",
                UUID.class, project);
        for (int i = 0; i < ids.size(); i++) {
            jdbc.update("update work_items set status = ? where id = ?", statuses[i], ids.get(i));
        }
        jdbc.update("update work_items set due_date = ? where id = ?", today.minusDays(1), ids.get(2));
        jdbc.update("update work_items set is_common = true, due_date = null where id = ?", ids.get(5));
        UUID empty = uuid(send(post("/api/projects"), chiToken, """
                {"code": "PWE", "name": "Empty", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 10, "startDate": "%s"}
                """.formatted(ptpm, hn, lan, today)).andExpect(status().isCreated()));

        for (String viewer : List.of(lanToken, anToken, vietToken, chiToken, adminToken)) {
            send(get("/api/projects").param("q", "PW"), viewer, null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content[?(@.code == 'PW')].taskSummary.total", contains(4)))
                    .andExpect(jsonPath("$.data.content[?(@.code == 'PW')].taskSummary.done", contains(2)))
                    .andExpect(jsonPath("$.data.content[?(@.code == 'PW')].taskSummary.overdue", contains(1)));
        }
        send(get("/api/projects").param("q", "PWE"), lanToken, null)
                .andExpect(jsonPath("$.data.content[0].id").value(empty.toString()))
                .andExpect(jsonPath("$.data.content[0].taskSummary.total").value(0))
                .andExpect(jsonPath("$.data.content[0].taskSummary.overdue").value(0));
        // Ngoài dự án, không phải trưởng phòng chủ quản: chỉ thấy thông tin chung
        send(get("/api/projects").param("q", "PW"), dungToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[?(@.code == 'PW')].taskSummary", contains(nullValue())));
    }

    @Test
    void metricsCountOnlyTheLastTwelveWeeks() throws Exception {
        // Việc xong hôm nay, đúng hạn: được tính.
        ResultActions recent = task(lanToken, ",\"dueDate\": \"%s\"".formatted(today.plusDays(5)));
        String recentId = id3(recent);
        move(lanToken, recentId, "DONE", version(move(lanToken, recentId, "IN_PROGRESS", version(recent))));
        // Việc xong 120 ngày trước, trễ hạn: ngoài cửa sổ 12 tuần nên không làm tỉ lệ đúng hạn giảm.
        ResultActions old = task(lanToken, ",\"dueDate\": \"%s\"".formatted(today.minusDays(200)));
        String oldId = id3(old);
        move(lanToken, oldId, "DONE", version(move(lanToken, oldId, "IN_PROGRESS", version(old))));
        jdbc.update("update work_items set started_at = now() - interval '130 days', completed_at = now() - interval '120 days'"
                + " where id = ?::uuid", oldId);
        // Hai lần đổi người: một lần trong cửa sổ, một lần 120 ngày trước.
        String history = "insert into work_item_history (work_item_id, project_id, kind, from_value, to_value, occurred_at)"
                + " values (?::uuid, ?, 'ASSIGNEE_CHANGED', 'A', 'B', now() - ?::interval)";
        jdbc.update(history, recentId, project, "1 day");
        jdbc.update(history, oldId, project, "120 days");

        LocalDate from = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(11);
        send(get("/api/projects/" + project + "/metrics"), lanToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value(from.toString()))
                .andExpect(jsonPath("$.data.onTimeRate").value(1.0))
                .andExpect(jsonPath("$.data.reassignCount").value(1))
                .andExpect(jsonPath("$.data.avgHoursInStatus.TODO").exists())
                .andExpect(jsonPath("$.data.avgHoursInStatus.IN_PROGRESS").exists())
                .andExpect(jsonPath("$.data.throughput.length()").value(8));
    }

    @Test
    void t12_linkCycleIsRejected() throws Exception {
        ResultActions a = task(lanToken, "");
        String keyB = key(task(lanToken, ""));
        send(post("/api/tasks/" + id3(a) + "/links"), lanToken, "{\"targetKey\": \"%s\", \"direction\": \"BLOCKS\"}".formatted(keyB))
                .andExpect(status().isOk());
        send(post("/api/tasks/" + id3(a) + "/links"), lanToken, "{\"targetKey\": \"%s\", \"direction\": \"BLOCKED_BY\"}".formatted(keyB))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TASK_LINK_CYCLE"));
    }

    @Test
    void t13_assigneeMustBeAWorkingMember() throws Exception {
        task(lanToken, ",\"assigneeId\": \"%s\"".formatted(dung)).andExpect(jsonPath("$.code").value("PROJECT_MEMBER_INVALID"));
        task(lanToken, ",\"assigneeId\": \"%s\"".formatted(viet)).andExpect(jsonPath("$.code").value("PROJECT_MEMBER_INVALID"));
    }

    // ===== Xoá

    @Test
    void onlyAFreshTaskCanBeDeleted() throws Exception {
        ResultActions commented = task(lanToken, "");
        send(post("/api/tasks/" + id3(commented) + "/comments"), lanToken, "{\"body\": \"ok\"}").andExpect(status().isCreated());
        send(delete("/api/tasks/" + id3(commented)), lanToken, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_NOT_DELETABLE"));

        ResultActions parent = task(lanToken, "");
        task(lanToken, ",\"parentId\": \"%s\"".formatted(id3(parent))).andExpect(status().isCreated());
        send(delete("/api/tasks/" + id3(parent)), lanToken, null).andExpect(jsonPath("$.code").value("TASK_NOT_DELETABLE"));

        ResultActions started = task(lanToken, "");
        move(lanToken, id3(started), "IN_PROGRESS", version(started)).andExpect(status().isOk());
        send(delete("/api/tasks/" + id3(started)), lanToken, null).andExpect(jsonPath("$.code").value("TASK_NOT_DELETABLE"));

        ResultActions fresh = task(lanToken, "");
        send(delete("/api/tasks/" + id3(fresh)), anToken, null).andExpect(status().isForbidden());
        send(delete("/api/tasks/" + id3(fresh)), lanToken, null).andExpect(status().isOk());
    }

    // ===== Sprint

    @Test
    void t14_t15_sprintLifecycle() throws Exception {
        String first = id2(send(post("/api/projects/" + project + "/sprints"), lanToken, sprintJson()));
        String second = id2(send(post("/api/projects/" + project + "/sprints"), lanToken, sprintJson()));
        String key = key(task(lanToken, ",\"estimateMinutes\": 120, \"sprintId\": \"%s\"".formatted(first)));
        send(post("/api/sprints/" + first + "/start"), lanToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.committedMinutes").value(120));
        send(post("/api/sprints/" + second + "/start"), lanToken, null).andExpect(jsonPath("$.code").value("SPRINT_ALREADY_ACTIVE"));
        send(put("/api/projects/" + project + "/sprint-mode"), lanToken, "{\"enabled\": false}")
                .andExpect(jsonPath("$.code").value("SPRINT_INVALID_STATE"));
        send(post("/api/sprints/" + first + "/close"), lanToken, null).andExpect(status().isOk());
        send(get("/api/tasks/by-key/" + key), lanToken, null).andExpect(jsonPath("$.data.card.sprintId").value(nullValue()));
        task(lanToken, ",\"sprintId\": \"%s\"".formatted(first)).andExpect(jsonPath("$.code").value("SPRINT_INVALID_STATE"));
    }

    // ===== Ngày bắt đầu, nhóm công việc, mức kỹ năng (workload bước 1)

    @Test
    void w1_taskKeepsStartDateCategoryAndSkillLevels() throws Exception {
        UUID java = skill("WTJAVA");
        UUID sql = skill("WTSQL");
        UUID api = category("API");
        ResultActions created = task(lanToken, """
                ,"startDate": "%s", "dueDate": "%s", "workCategoryId": "%s", "estimateMinutes": 480,
                 "skills": [{"skillId": "%s", "minLevel": 3}, {"skillId": "%s"}]
                """.formatted(today, today.plusDays(4), api, java, sql))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.card.startDate").value(today.toString()))
                .andExpect(jsonPath("$.data.card.workCategoryId").value(api.toString()))
                .andExpect(jsonPath("$.data.card.scheduledStart").value(today.toString()))
                .andExpect(jsonPath("$.data.card.scheduledEnd").value(today.plusDays(4).toString()))
                .andExpect(jsonPath("$.data.workCategory.code").value("API"))
                .andExpect(jsonPath("$.data.skills[?(@.id == '%s')].minLevel".formatted(java), contains(3)))
                .andExpect(jsonPath("$.data.skills[?(@.id == '%s')].minLevel".formatted(sql), contains(nullValue())))
                .andExpect(jsonPath("$.data.skillIds", hasSize(2)));
        String id = id3(created);

        // Client cũ chỉ gửi skillIds: kỹ năng còn lại giữ mức đã lưu
        send(put("/api/tasks/" + id), lanToken, """
                {"title": "Việc", "startDate": "%s", "dueDate": "%s", "workCategoryId": "%s", "estimateMinutes": 480,
                 "skillIds": ["%s"], "version": %d}
                """.formatted(today.plusDays(1), today.plusDays(4), api, java, version(created)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skills", hasSize(1)))
                .andExpect(jsonPath("$.data.skills[0].minLevel").value(3));
        send(get("/api/tasks/" + id + "/events"), lanToken, null)
                .andExpect(jsonPath("$.data[*].kind", hasItem("START_CHANGED")));
    }

    @Test
    void w2_startAfterDueAndInactiveCategoryAreRejected() throws Exception {
        task(lanToken, ",\"startDate\": \"%s\", \"dueDate\": \"%s\"".formatted(today.plusDays(2), today))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TASK_INVALID_DATES"));

        UUID bugFix = category("BUG_FIX");
        ResultActions withCategory = task(lanToken, ",\"workCategoryId\": \"%s\"".formatted(bugFix));
        String id = id3(withCategory);
        send(post("/api/work-categories/" + bugFix + "/deactivate"), adminToken, null).andExpect(status().isOk());
        task(lanToken, ",\"workCategoryId\": \"%s\"".formatted(bugFix))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WORK_CATEGORY_INACTIVE"));
        // Việc đã có nhóm đó vẫn sửa được mà giữ nguyên nhóm
        send(put("/api/tasks/" + id), lanToken, """
                {"title": "Đổi tên", "workCategoryId": "%s", "version": %d}
                """.formatted(bugFix, version(withCategory))).andExpect(status().isOk());
        task(lanToken, ",\"workCategoryId\": \"%s\"".formatted(UUID.randomUUID()))
                .andExpect(jsonPath("$.code").value("WORK_CATEGORY_NOT_FOUND"));
    }

    @Test
    void w3_taskWithoutDatesInASprintTakesTheSprintDates() throws Exception {
        String sprint = id2(send(post("/api/projects/" + project + "/sprints"), lanToken, sprintJson()));
        task(lanToken, ",\"sprintId\": \"%s\"".formatted(sprint))
                .andExpect(jsonPath("$.data.card.startDate").value(nullValue()))
                .andExpect(jsonPath("$.data.card.scheduledStart").value(today.toString()))
                .andExpect(jsonPath("$.data.card.scheduledEnd").value(today.plusDays(13).toString()));
        // Ngoài sprint, không có ngày: chưa lên lịch
        task(lanToken, "")
                .andExpect(jsonPath("$.data.card.scheduledStart").value(nullValue()))
                .andExpect(jsonPath("$.data.card.scheduledEnd").value(nullValue()));
    }

    // ===== Tải khi giao việc (workload bước 3)

    @Test
    void w4_assignPreviewWarnsButNeverBlocks() throws Exception {
        LocalDate monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        // An đã có 32 giờ việc trong tuần đó
        String existing = id3(task(lanToken, ", \"assigneeId\": \"%s\", \"estimateMinutes\": 1920, \"startDate\": \"%s\", \"dueDate\": \"%s\""
                .formatted(an, monday, monday.plusDays(4))));

        // Thêm 16 giờ: 48/40 = 120%, vàng (cần thỏa thuận)
        preview(lanToken, null, an, 960, monday, monday.plusDays(4))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scheduled").value(true))
                .andExpect(jsonPath("$.data.load.zone").value("YELLOW"))
                .andExpect(jsonPath("$.data.load.peakWeek.loadMinutes").value(2880))
                .andExpect(jsonPath("$.data.load.peakWeek.percent").value(120));
        // 40 giờ trong 3 ngày: ngày quá 12 giờ, đỏ
        preview(lanToken, null, an, 2400, monday, monday.plusDays(2))
                .andExpect(jsonPath("$.data.load.zone").value("RED"))
                .andExpect(jsonPath("$.data.load.reasons", hasItem("DAY_OVER_MAX")));
        // Sửa chính việc đang có: thay phần cũ, không cộng hai lần
        preview(lanToken, existing, an, 1920, monday, monday.plusDays(4))
                .andExpect(jsonPath("$.data.load.zone").value("GREEN"))
                .andExpect(jsonPath("$.data.load.peakWeek.loadMinutes").value(1920));
        // Không có hạn, không trong sprint: chưa lên lịch, không xét vùng
        preview(lanToken, null, an, 960, null, null)
                .andExpect(jsonPath("$.data.scheduled").value(false))
                .andExpect(jsonPath("$.data.load").value(nullValue()));
        // Người quan sát không giao việc nên không xem trước được
        preview(vietToken, null, an, 960, monday, monday.plusDays(4)).andExpect(status().isForbidden());

        // Server không chặn: đỏ vẫn lưu được (giao diện hỏi xác nhận)
        task(lanToken, ", \"assigneeId\": \"%s\", \"estimateMinutes\": 2400, \"startDate\": \"%s\", \"dueDate\": \"%s\""
                .formatted(an, monday, monday.plusDays(2))).andExpect(status().isCreated());
    }

    @Test
    void w5_capacityGridShowsZonesAndWeeksNotPlannedYet() throws Exception {
        LocalDate monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        task(lanToken, ", \"assigneeId\": \"%s\", \"estimateMinutes\": 2880, \"startDate\": \"%s\", \"dueDate\": \"%s\""
                .formatted(an, monday, monday.plusDays(4)));

        ResultActions grid = send(get("/api/projects/" + project + "/capacity")
                .param("from", monday.toString()).param("weeks", "3"), lanToken, null).andExpect(status().isOk());
        String path = "$.data.people[?(@.person.id == '%s')].weeks[%d].%s";
        grid.andExpect(jsonPath(path.formatted(an, 0, "zone"), contains("YELLOW")))
                .andExpect(jsonPath(path.formatted(an, 0, "flags"), contains(List.of("OVERLOADED"))))
                // Sau hạn xa nhất của các việc đã lên lịch: chưa lên lịch, không nói là rảnh
                .andExpect(jsonPath(path.formatted(an, 2, "flags"), contains(List.of("NOT_PLANNED"))))
                .andExpect(jsonPath(path.formatted(binh, 0, "flags"), contains(List.of("NOT_PLANNED"))));
    }

    // ===== Gợi ý người (workload bước 4)

    @Test
    void w6_suggestionsRankMembersAndPeopleOutsideBySkillAndLoad() throws Exception {
        LocalDate monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        UUID hcm = org.office("PWHCM");
        UUID em = org.employee("Em", hcm, ptpm, null);
        UUID java = skill("SGJAVA");
        employeeSkill(an, java, 3, 3);
        employeeSkill(binh, java, 2, 2);
        employeeSkill(dung, java, 4, null); // ngoài dự án, cùng văn phòng, tự khai
        employeeSkill(em, java, null, 3);   // ngoài dự án, văn phòng khác, đã xác nhận
        // An đã 60 giờ trong tuần đó (đỏ nếu nhận thêm), Binh 36 giờ (vàng nếu nhận thêm 10 giờ)
        task(lanToken, ", \"assigneeId\": \"%s\", \"estimateMinutes\": 3600, \"startDate\": \"%s\", \"dueDate\": \"%s\""
                .formatted(an, monday, monday.plusDays(4)));
        task(lanToken, ", \"assigneeId\": \"%s\", \"estimateMinutes\": 2160, \"startDate\": \"%s\", \"dueDate\": \"%s\""
                .formatted(binh, monday, monday.plusDays(4)));
        String id = id3(task(lanToken, """
                ,"estimateMinutes": 600, "startDate": "%s", "dueDate": "%s", "skills": [{"skillId": "%s", "minLevel": 2}]
                """.formatted(monday, monday.plusDays(4), java)));

        String url = "/api/tasks/" + id + "/assignee-suggestions";
        send(get(url), lanToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scheduled").value(true))
                .andExpect(jsonPath("$.data.missingEstimate").value(false))
                .andExpect(jsonPath("$.data.from").value(monday.toString()))
                .andExpect(jsonPath("$.data.members[*].person.id", contains(binh.toString())))
                .andExpect(jsonPath("$.data.members[0].load.zone").value("YELLOW"))
                .andExpect(jsonPath("$.data.members[0].load.peakWeek.loadMinutes").value(2760))
                .andExpect(jsonPath("$.data.members[0].skills[0].minLevel").value(2))
                // Lan (PM) thiếu Java; An đỏ: loại, PM xem được
                .andExpect(jsonPath("$.data.excluded.missingSkill").value(1))
                .andExpect(jsonPath("$.data.excluded.overloadedTotal").value(1))
                .andExpect(jsonPath("$.data.excluded.overloaded[0].person.id").value(an.toString()))
                // Ngoài dự án: đã xác nhận đứng trước tự khai
                .andExpect(jsonPath("$.data.outside[*].person.id", contains(em.toString(), dung.toString())))
                .andExpect(jsonPath("$.data.outside[0].member").value(false))
                .andExpect(jsonPath("$.data.outside[0].reasons[*].code", hasItem("NOT_MEMBER")))
                .andExpect(jsonPath("$.data.outside[1].reasons[*].code", hasItem("SKILL_UNCONFIRMED")))
                .andExpect(jsonPath("$.data.outsideTotal").value(2));

        send(get(url).param("officeId", hn.toString()), lanToken, null)
                .andExpect(jsonPath("$.data.outside[*].person.id", contains(dung.toString())));
        send(get(url).param("outsideLimit", "1"), lanToken, null)
                .andExpect(jsonPath("$.data.outside", hasSize(1)))
                .andExpect(jsonPath("$.data.outsideTotal").value(2));
        send(get(url).param("scope", "PROJECT"), lanToken, null)
                .andExpect(jsonPath("$.data.outside", hasSize(0)))
                .andExpect(jsonPath("$.data.outsideNeedsSkills").value(false));

        // Chỉ người được sửa mọi việc của dự án mới gợi ý được
        send(get(url), vietToken, null).andExpect(status().isForbidden());
        send(get(url), anToken, null).andExpect(status().isForbidden());
    }

    @Test
    void w7_taskWithoutSkillsHoursOrDatesFallsBackToCurrentLoad() throws Exception {
        String id = id3(task(lanToken, ""));

        send(get("/api/tasks/" + id + "/assignee-suggestions"), lanToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scheduled").value(false))
                .andExpect(jsonPath("$.data.missingEstimate").value(true))
                .andExpect(jsonPath("$.data.outsideNeedsSkills").value(true))
                .andExpect(jsonPath("$.data.from").value(today.toString()))
                .andExpect(jsonPath("$.data.to").value(today.plusDays(13).toString()))
                .andExpect(jsonPath("$.data.members[*].person.id",
                        containsInAnyOrder(lan.toString(), an.toString(), binh.toString())))
                .andExpect(jsonPath("$.data.outside", hasSize(0)));
    }

    // ===== Giờ làm

    @Test
    void t17_logRules() throws Exception {
        String task = id3(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)));
        log(anToken, task, today.plusDays(1), 60, null).andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED"));
        log(anToken, task, today.minusDays(40), 60, null).andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED"));
        log(anToken, task, workday.minusDays(1), 60, null).andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED")); // Chủ nhật
        log(anToken, task, workday, 50, null).andExpect(jsonPath("$.code").value("WORKLOG_STEP"));
        log(vietToken, task, workday, 60, null).andExpect(status().isForbidden());
        leave(an, workday, "FULL_DAY");
        log(anToken, task, workday, 60, null).andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED"));
    }

    @Test
    void dailyLimitCountsEveryTaskAndHalfDayLeave() throws Exception {
        String first = id3(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)));
        String second = id3(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)));
        // ot-kpi.md mục 1.5: vượt trần 8 giờ vẫn lưu, phần vượt chờ OT; chỉ chặn quá 12 giờ
        log(anToken, first, workday, 300, null).andExpect(status().isCreated());
        log(anToken, second, workday, 240, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.otState").value("WAIT")).andExpect(jsonPath("$.data.overCapMinutes").value(60));
        log(anToken, second, workday, 195, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORKLOG_DAY_LIMIT"));
        log(anToken, second, workday, 180, null).andExpect(status().isCreated());

        LocalDate tuesday = workday.plusDays(1).isBefore(today) ? workday.plusDays(1) : workday.minusDays(6);
        leave(an, tuesday, "MORNING");
        log(anToken, first, tuesday, 240, null).andExpect(status().isCreated()).andExpect(jsonPath("$.data.otState").value("NONE"));
        log(anToken, first, tuesday, 60, null).andExpect(status().isCreated()).andExpect(jsonPath("$.data.otState").value("WAIT"));
    }

    @Test
    void cannotLogForADayBeforeJoiningTheProject() throws Exception {
        member(dung, 25, today);
        String task = id3(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(dung)));
        log(dungToken, task, workday, 60, null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WORKLOG_NOT_MEMBER_ON_DAY"));
    }

    @Test
    void cannotLogOnACancelledTask() throws Exception {
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an));
        move(lanToken, id3(created), "CANCELLED", version(created)).andExpect(status().isOk());
        log(anToken, id3(created), workday, 60, null).andExpect(jsonPath("$.code").value("WORKLOG_TASK_CLOSED"));
    }

    @Test
    void t18_t19_logAndUndo() throws Exception {
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\", \"estimateMinutes\": 480".formatted(an));
        String id = id3(created);
        String key = key(created);
        String log = id2(log(anToken, id, workday, 120, null).andExpect(status().isCreated()));
        send(get("/api/tasks/by-key/" + key), anToken, null)
                .andExpect(jsonPath("$.data.card.loggedMinutes").value(120))
                .andExpect(jsonPath("$.data.card.remainingMinutes").value(360));
        send(delete("/api/tasks/" + id), lanToken, null).andExpect(jsonPath("$.code").value("TASK_HAS_WORKLOG"));
        send(delete("/api/worklogs/" + log), binhToken, null).andExpect(status().isForbidden());
        send(delete("/api/worklogs/" + log), anToken, null).andExpect(status().isOk());
        send(get("/api/tasks/by-key/" + key), anToken, null)
                .andExpect(jsonPath("$.data.card.loggedMinutes").value(0))
                .andExpect(jsonPath("$.data.card.remainingMinutes").value(480));
        // Tự xoá log của mình thì không báo ai
        assertThat(events.stream(WorklogDeletedEvent.class).count()).isZero();
    }

    // ===== Đóng dự án

    @Test
    void t20_closingNeedsNoOpenTasksAndThenEverythingIsReadOnly() throws Exception {
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an));
        String id = id3(created);
        String log = id2(log(anToken, id, workday, 60, null));
        String sprint = id2(send(post("/api/projects/" + project + "/sprints"), lanToken, sprintJson()));
        send(post("/api/sprints/" + sprint + "/start"), lanToken, null).andExpect(status().isOk());
        task(lanToken, ",\"common\": true, \"title\": \"Họp\"").andExpect(status().isCreated());

        send(post("/api/projects/" + project + "/close"), chiToken, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_HAS_OPEN_TASKS"));
        ResultActions current = send(get("/api/tasks/by-key/" + key(created)), lanToken, null);
        move(lanToken, id, "DONE", version(current)).andExpect(status().isOk());
        // Việc chung vẫn mở nhưng không chặn đóng dự án.
        send(post("/api/projects/" + project + "/close"), chiToken, null).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select status from sprints where id = ?::uuid", String.class, sprint)).isEqualTo("CLOSED");
        task(lanToken, "").andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        send(post("/api/tasks/" + id + "/comments"), lanToken, "{\"body\": \"x\"}").andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        send(delete("/api/worklogs/" + log), anToken, null).andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        send(post("/api/projects/" + project + "/allocation-requests"), chiToken, proposeJson(25, dung))
                .andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        send(put("/api/projects/" + project + "/sprint-mode"), chiToken, "{\"enabled\": false}").andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
    }

    // ===== Người nghỉ

    @Test
    void employeeWhoLeftTheCompanyKeepsNoTasks() throws Exception {
        String key = key(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)));
        org.status(an, EmployeeStatus.TERMINATED);
        publisher.publishEvent(new EmployeeStatusChangedEvent(an, EmployeeStatus.ACTIVE, EmployeeStatus.TERMINATED));

        send(get("/api/tasks/by-key/" + key), lanToken, null).andExpect(jsonPath("$.data.card.assignee").value(nullValue()));
        send(get("/api/projects/" + project + "/members"), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')]".formatted(an), hasSize(0)));
        send(get("/api/projects/" + project + "/capacity"), lanToken, null)
                .andExpect(jsonPath("$.data.people[?(@.person.id == '%s')]".formatted(an), hasSize(0)));
    }

    @Test
    void longLeaveFlagsTheTaskAndBlocksNewAssignment() throws Exception {
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\", \"dueDate\": \"%s\", \"estimateMinutes\": 60"
                .formatted(an, today.plusDays(10)));
        String id = id3(created);
        org.status(an, EmployeeStatus.ON_LEAVE);

        send(get("/api/projects/" + project + "/risks"), lanToken, null)
                .andExpect(jsonPath("$.data[0].codes", hasItem("ASSIGNEE_UNAVAILABLE")))
                .andExpect(jsonPath("$.data[0].high").value(true));
        send(get("/api/tasks/" + id + "/assignee-suggestions"), lanToken, null)
                .andExpect(jsonPath("$.data.members[*].person.id", not(hasItem(an.toString()))));
        task(lanToken, ",\"assigneeId\": \"%s\"".formatted(an)).andExpect(jsonPath("$.code").value("PROJECT_MEMBER_INVALID"));
    }

    @Test
    void formerPmKeepsNoOpenTasks() throws Exception {
        String key = key(task(lanToken, ",\"assigneeId\": \"%s\"".formatted(lan)));
        send(put("/api/projects/" + project + "/pm"), chiToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 25}".formatted(dung))
                .andExpect(status().isOk());
        send(get("/api/tasks/by-key/" + key), chiToken, null).andExpect(jsonPath("$.data.card.assignee").value(nullValue()));
    }

    // ===== Cảnh báo nghỉ phép (điểm nhấn demo)

    @Test
    void t16_leaveOnDueDateRaisesARiskUntilReassigned() throws Exception {
        LocalDate due = today.plusWeeks(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY));
        ResultActions created = task(lanToken, ",\"assigneeId\": \"%s\", \"dueDate\": \"%s\", \"estimateMinutes\": 60".formatted(an, due));
        String id = id3(created);
        send(get("/api/projects/" + project + "/risks"), lanToken, null).andExpect(jsonPath("$.data", hasSize(0)));
        leave(an, due, "FULL_DAY");
        send(get("/api/projects/" + project + "/risks"), lanToken, null).andExpect(jsonPath("$.data[0].codes", hasItem("DUE_ON_LEAVE")));
        send(post("/api/tasks/" + id + "/assign"), lanToken, "{\"assigneeId\": \"%s\", \"version\": %d}".formatted(binh, version(created)))
                .andExpect(status().isOk());
        send(get("/api/projects/" + project + "/risks"), lanToken, null).andExpect(jsonPath("$.data", hasSize(0)));
        send(get("/api/tasks/" + id + "/events"), lanToken, null).andExpect(jsonPath("$.data[?(@.kind == 'ASSIGNEE_CHANGED')]", hasSize(2)));
    }

    // ===== Việc chung

    @Test
    void commonTasksStayOutOfBoardAndCards() throws Exception {
        task(lanToken, ",\"common\": true, \"title\": \"Họp\"").andExpect(status().isCreated());
        send(get("/api/projects/" + project + "/board"), lanToken, null).andExpect(jsonPath("$.data", hasSize(0)));
        send(get("/api/projects/" + project + "/overview"), lanToken, null).andExpect(jsonPath("$.data.unassigned").value(0));
    }

    // ===== Hỗ trợ

    private void member(UUID employee, int percent) {
        member(employee, percent, today.minusDays(60));
    }

    /** Thành viên ghi thẳng; luồng thật là đề xuất phân bổ có duyệt (AllocationIntegrationTest). */
    private void member(UUID employee, int percent, LocalDate from) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(project);
        row.setEmployeeId(employee);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(percent);
        row.setFromDate(from);
        memberRepository.saveAndFlush(row);
    }

    private String proposeJson(int percent, UUID employee) {
        return "{\"employeeIds\": [\"%s\"], \"percent\": %d, \"fromDate\": \"%s\"}".formatted(employee, percent, today);
    }

    private void leave(UUID employee, LocalDate day, String part) {
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'ANNUAL', ?, ?, ?, 1, 'test', 'APPROVED')
                """, employee, day, day, part);
    }

    private UUID skill(String code) {
        return jdbc.queryForObject("insert into skills (code, name, category) values (?, ?, 'PROGRAMMING_LANGUAGE') returning id",
                UUID.class, code, code);
    }

    // Kỹ năng của nhân viên: tự khai và / hoặc mức đã xác nhận (mức hiệu lực = đã xác nhận nếu có)
    private void employeeSkill(UUID employee, UUID skill, Integer selfLevel, Integer confirmedLevel) {
        jdbc.update("""
                insert into employee_skills (employee_id, skill_id, self_level, confirmed_level, confirmed_at)
                values (?, ?, ?, ?, case when ? then now() end)
                """, employee, skill, selfLevel, confirmedLevel, confirmedLevel != null);
    }

    private UUID category(String code) {
        return jdbc.queryForObject("select id from work_categories where code = ?", UUID.class, code);
    }

    private ResultActions task(String token, String extra) throws Exception {
        String json = extra.contains("\"title\"") ? "{" + extra.substring(1) + "}" : "{\"title\": \"Việc\"" + extra + "}";
        return send(post("/api/projects/" + project + "/tasks"), token, json);
    }

    private ResultActions preview(String token, String taskId, UUID employee, int minutes, LocalDate start,
                                  LocalDate due) throws Exception {
        String json = "{\"taskId\": %s, \"employeeId\": \"%s\", \"estimateMinutes\": %d, \"startDate\": %s, \"dueDate\": %s}"
                .formatted(taskId == null ? "null" : "\"" + taskId + "\"", employee, minutes,
                        start == null ? "null" : "\"" + start + "\"", due == null ? "null" : "\"" + due + "\"");
        return send(post("/api/projects/" + project + "/tasks/assign-preview"), token, json);
    }

    private ResultActions move(String token, String id, String to, int version) throws Exception {
        return send(post("/api/tasks/" + id + "/transitions"), token, "{\"to\": \"%s\", \"version\": %d}".formatted(to, version));
    }

    private ResultActions log(String token, String task, LocalDate day, int minutes, String note) throws Exception {
        String json = "{\"workDate\": \"%s\", \"minutes\": %d%s}".formatted(day, minutes, note == null ? "" : ", \"note\": \"" + note + "\"");
        return send(post("/api/tasks/" + task + "/worklogs"), token, json);
    }

    private String sprintJson() {
        return "{\"name\": \"S\", \"startDate\": \"%s\", \"endDate\": \"%s\"}".formatted(today, today.plusDays(13));
    }

    private static <T> T read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private static UUID uuid(ResultActions result) throws Exception {
        return UUID.fromString(read(result, "$.data.id"));
    }

    private static String id2(ResultActions result) throws Exception {
        return read(result, "$.data.id");
    }

    private static String id3(ResultActions result) throws Exception {
        return read(result, "$.data.card.id");
    }

    private static String key(ResultActions result) throws Exception {
        return read(result, "$.data.card.key");
    }

    private static int version(ResultActions result) throws Exception {
        return read(result, "$.data.card.version");
    }

    /** HR trụ sở: HR + HR_COMPANY (phạm vi toàn công ty), không gắn hồ sơ. */
    private String companyHrToken() {
        return tokens.bearer(users.createCompanyHr("company.hr@work.test"));
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
