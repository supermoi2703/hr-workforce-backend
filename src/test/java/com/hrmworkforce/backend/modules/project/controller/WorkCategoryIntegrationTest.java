package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Danh mục nhóm công việc (workload bước 1): mọi người xem, ADMIN và MANAGER sửa; xoá chỉ nhóm chưa việc nào dùng. */
@Transactional
class WorkCategoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private OrgTestData org;

    private String adminToken;
    private String hrToken;
    private String managerToken;
    private String employeeToken;
    private UUID java;

    @BeforeEach
    void setUp() {
        adminToken = tokens.bearer(users.create("admin@wc.test", UserStatus.ACTIVE, RoleCodes.ADMIN));
        hrToken = tokens.bearer(users.create("hr@wc.test", UserStatus.ACTIVE, RoleCodes.HR));
        managerToken = tokens.bearer(users.create("manager@wc.test", UserStatus.ACTIVE, RoleCodes.MANAGER));
        employeeToken = tokens.bearer(users.create("an@wc.test", UserStatus.ACTIVE, RoleCodes.EMPLOYEE));
        java = jdbc.queryForObject("insert into skills (code, name, category) values ('WCJAVA', 'Java WC', "
                + "'PROGRAMMING_LANGUAGE') returning id", UUID.class);
    }

    @Test
    void everyoneSeesTheTenSeededCategoriesInLifecycleOrder() throws Exception {
        send(get("/api/work-categories"), employeeToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(10)))
                .andExpect(jsonPath("$.data[0].code").value("REQUIREMENT"))
                .andExpect(jsonPath("$.data[0].phase").value("ANALYSIS_DESIGN"))
                .andExpect(jsonPath("$.data[?(@.code == 'API')].defaultMinutes", contains(480)))
                .andExpect(jsonPath("$.data[9].code").value("DEPLOYMENT"));
    }

    @Test
    void adminCreatesUpdatesDeactivatesAndActivates() throws Exception {
        String id = read(send(post("/api/work-categories"), adminToken, body("mobile_screen", 3))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("MOBILE_SCREEN"))
                .andExpect(jsonPath("$.data.skills[0].skillId").value(java.toString()))
                .andExpect(jsonPath("$.data.skills[0].minLevel").value(3)), "$.data.id");

        send(put("/api/work-categories/" + id), adminToken, body("MOBILE_SCREEN", 4))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skills", hasSize(1)))
                .andExpect(jsonPath("$.data.skills[0].minLevel").value(4));

        send(post("/api/work-categories/" + id + "/deactivate"), adminToken, null)
                .andExpect(jsonPath("$.data.active").value(false));
        send(get("/api/work-categories"), employeeToken, null)
                .andExpect(jsonPath("$.data[*].code", not(hasItem("MOBILE_SCREEN"))));
        send(get("/api/work-categories").param("includeInactive", "true"), adminToken, null)
                .andExpect(jsonPath("$.data[*].code", hasItem("MOBILE_SCREEN")));
        send(post("/api/work-categories/" + id + "/activate"), adminToken, null)
                .andExpect(jsonPath("$.data.active").value(true));

        entityManager.flush();
        Integer audits = jdbc.queryForObject(
                "select count(*) from audit_logs where target_type = 'WORK_CATEGORY' and target_id = ?",
                Integer.class, id);
        assertThat(audits).isEqualTo(4);
    }

    @Test
    void adminAndManagerChangeTheCatalogOthersCannot() throws Exception {
        String id = read(send(post("/api/work-categories"), managerToken, body("X1", 2))
                .andExpect(status().isCreated()), "$.data.id");
        send(put("/api/work-categories/" + id), managerToken, body("X1", 3)).andExpect(status().isOk());
        send(post("/api/work-categories"), hrToken, body("X2", 2)).andExpect(status().isForbidden());
        send(post("/api/work-categories"), employeeToken, body("X2", 2)).andExpect(status().isForbidden());
        send(delete("/api/work-categories/" + id), employeeToken, null).andExpect(status().isForbidden());
        send(post("/api/work-categories/" + id + "/deactivate"), hrToken, null).andExpect(status().isForbidden());
    }

    @Test
    void unusedCategoryIsDeletedWithItsSkillsAndAudited() throws Exception {
        String id = read(send(post("/api/work-categories"), managerToken, body("TYPO_GROUP", 2))
                .andExpect(jsonPath("$.data.taskCount").value(0)), "$.data.id");

        send(delete("/api/work-categories/" + id), managerToken, null).andExpect(status().isOk());

        send(get("/api/work-categories/" + id), employeeToken, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WORK_CATEGORY_NOT_FOUND"));
        entityManager.flush();
        assertThat(jdbc.queryForObject("select count(*) from work_category_skills where work_category_id = ?::uuid",
                Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where target_type = 'WORK_CATEGORY' "
                + "and target_id = ? and action = 'WORK_CATEGORY_DELETED'", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void categoryUsedByATaskShowsItsCountAndCannotBeDeleted() throws Exception {
        UUID api = jdbc.queryForObject("select id from work_categories where code = 'API'", UUID.class);
        UUID project = UUID.randomUUID();
        jdbc.update("""
                insert into projects (id, code, name, type, owner_department_id, office_id, start_date)
                values (?, 'WCP', 'Dự án WC', 'INTERNAL', ?, ?, date '2026-01-01')
                """, project, org.department("WCDEV", false), org.office("WCHN"));
        // Việc đã xong vẫn tính: xoá nhóm thì việc cũ mất thông tin
        jdbc.update("""
                insert into work_items (project_id, number, task_key, title, status, work_category_id)
                values (?, 1, 'WCP-1', 'API đơn', 'DONE', ?)
                """, project, api);

        send(get("/api/work-categories"), employeeToken, null)
                .andExpect(jsonPath("$.data[?(@.code == 'API')].taskCount", contains(1)))
                .andExpect(jsonPath("$.data[?(@.code == 'SCREEN')].taskCount", contains(0)));
        send(get("/api/work-categories/" + api), employeeToken, null).andExpect(jsonPath("$.data.taskCount").value(1));

        send(delete("/api/work-categories/" + api), adminToken, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WORK_CATEGORY_IN_USE"));
        send(get("/api/work-categories/" + api), employeeToken, null).andExpect(status().isOk());
    }

    @Test
    void managementAndSupportIsAFourthPhase() throws Exception {
        send(post("/api/work-categories"), managerToken, """
                {"code": "MEETING", "name": "Họp, quản lý dự án", "phase": "MANAGEMENT_SUPPORT", "defaultMinutes": 60}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.phase").value("MANAGEMENT_SUPPORT"));
        send(post("/api/work-categories"), managerToken, """
                {"code": "X4", "name": "X", "phase": "OTHER", "defaultMinutes": 60}
                """).andExpect(status().isBadRequest());
    }

    @Test
    void invalidInputIsRejected() throws Exception {
        send(post("/api/work-categories"), adminToken, body("API", 2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WORK_CATEGORY_CODE_EXISTS"));
        send(post("/api/work-categories"), adminToken, body("X2", 6)).andExpect(status().isBadRequest());
        send(post("/api/work-categories"), adminToken, """
                {"code": "X3", "name": "X", "phase": "DEVELOPMENT", "defaultMinutes": 60,
                 "skills": [{"skillId": "%s", "minLevel": 2}]}
                """.formatted(UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SKILL_NOT_FOUND"));
    }

    private String body(String code, int level) {
        return """
                {"code": "%s", "name": "Màn hình di động", "phase": "DEVELOPMENT", "defaultMinutes": 720,
                 "sortOrder": 11, "skills": [{"skillId": "%s", "minLevel": %d}]}
                """.formatted(code, java, level);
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
