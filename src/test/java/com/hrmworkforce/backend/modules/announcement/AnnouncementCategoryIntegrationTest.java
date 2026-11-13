package com.hrmworkforce.backend.modules.announcement;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Loại bài bảng tin: bốn loại có sẵn, chỉ HR toàn công ty và Admin quản lý, tên duy nhất, ngừng dùng thay vì xóa.
 * Sơ đồ: HR Hà (HR, văn phòng Hà Nội), HR Tổng (HR + HR_COMPANY), Admin (không hồ sơ), An (nhân viên).
 */
@Transactional
class AnnouncementCategoryIntegrationTest extends AbstractIntegrationTest {

    private static final String API = "/api/announcement-categories";

    private final UUID hanoi = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private EntityManager entityManager;

    private User hrHanoi;
    private User hrCompany;
    private User admin;
    private User an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, null, null);
        hrHanoi = people.member("cat.hr-hn@test.com", RoleCodes.HR, ptpm, null, hanoi);
        hrCompany = people.member("cat.hr-company@test.com", RoleCodes.HR, ptpm, null, hanoi);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        admin = people.person("cat.admin@test.com", RoleCodes.ADMIN, null);
        an = people.member("cat.an@test.com", RoleCodes.EMPLOYEE, ptpm, null, hanoi);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void theFourStartingCategoriesAreThereInOrderWithTheirColours() throws Exception {
        String json = send(get(API), an, null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(JsonPath.<List<String>>read(json, "$.data[*].name"))
                .containsExactly("Chính sách", "Sự kiện", "Sức khỏe", "Khác");
        assertThat(JsonPath.<List<String>>read(json, "$.data[*].color"))
                .containsExactly("BLUE", "GREEN", "AMBER", "SLATE");
    }

    @Test
    void theStartingCategoriesHaveEnglishNames() throws Exception {
        String json = send(get(API), an, null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(JsonPath.<List<String>>read(json, "$.data[*].nameEn"))
                .containsExactly("Policy", "Event", "Health", "Other");
    }

    @Test
    void theEnglishNameIsOptionalAndBlankCountsAsNone() throws Exception {
        send(post(API), hrCompany, createEn("Đào tạo", "  Training  ", "VIOLET", 50)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.nameEn").value("Training")); // cắt khoảng trắng
        send(post(API), hrCompany, createEn("Chúc mừng", "   ", "ROSE", 51)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.nameEn").doesNotExist()); // toàn khoảng trắng: không có
        send(post(API), hrCompany, create("Tuyển dụng", "BLUE", 52)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.nameEn").doesNotExist()); // không gửi: không có
        // Nhiều loại chưa có tên tiếng Anh cùng tồn tại được (ràng buộc duy nhất chỉ áp khi có tên)
        send(post(API), hrCompany, create("Khen thưởng", "GREEN", 53)).andExpect(status().isCreated());
        send(post(API), hrCompany, createEn("Dài", "x".repeat(51), "ROSE", 54)).andExpect(status().isBadRequest());
    }

    @Test
    void theEnglishNameIsUniqueIgnoringCaseWithItsOwnErrorCode() throws Exception {
        createCategory(hrCompany, "Đào tạo", "VIOLET", 50, "Training");

        send(post(API), hrCompany, createEn("Học tập", "TRAINING", "ROSE", 51)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS"));
        // Cả tên tiếng Anh của bốn loại có sẵn
        send(post(API), hrCompany, createEn("Quy định", " policy ", "ROSE", 52)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS"));
        // Tên tiếng Việt trùng vẫn báo mã cũ
        send(post(API), hrCompany, createEn("đào TẠO", "Learning", "ROSE", 53)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_NAME_EXISTS"));
    }

    @Test
    void theEnglishNameCanBeAddedChangedAndRemovedWhileEditing() throws Exception {
        String created = send(post(API), hrCompany, create("Tuyển dụng", "BLUE", 90)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(created, "$.data.id"));
        long version = JsonPath.parse(created).read("$.data.version", Long.class);

        Map<String, Object> edit = createEn("Tuyển dụng", "Recruitment", "BLUE", 90);
        edit.put("version", version);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nameEn").value("Recruitment"));

        edit.put("nameEn", "Hiring");
        edit.put("version", version + 1);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nameEn").value("Hiring"));

        edit.put("nameEn", null);
        edit.put("version", version + 2);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nameEn").doesNotExist());

        // Đặt lại đúng tên tiếng Anh của chính loại này không bị coi là trùng với chính nó
        edit.put("nameEn", "Recruitment");
        edit.put("version", version + 3);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk());
        edit.put("nameEn", "Recruitment");
        edit.put("name", "Tuyển dụng 2");
        edit.put("version", version + 4);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk());

        // Đổi sang tên tiếng Anh của loại khác thì báo trùng
        edit.put("nameEn", "Event");
        edit.put("version", version + 5);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS"));

        // Ghi vào nhật ký: tên các trường đã đổi, có nameEn
        entityManager.flush();
        assertThat(jdbcTemplate.queryForList("""
                select metadata::text from audit_logs
                where action = 'ANNOUNCEMENT_CATEGORY_UPDATED' and target_id = ?
                """, String.class, id.toString())).anyMatch(metadata -> metadata.contains("nameEn"));
    }

    @Test
    void companyWideHrAndAdminManageCategoriesButOfficeHrAndEmployeesDoNot() throws Exception {
        for (User actor : List.of(hrCompany, admin)) {
            String name = "Đào tạo " + actor.getEmail();
            send(post(API), actor, create(name, "VIOLET", 50)).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.name").value(name))
                    .andExpect(jsonPath("$.data.color").value("VIOLET"))
                    .andExpect(jsonPath("$.data.active").value(true));
        }

        // HR văn phòng chỉ chọn loại khi đăng bài; nhân viên không quản lý được
        send(post(API), hrHanoi, create("Của HR văn phòng", "ROSE", 1)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_FORBIDDEN"));
        send(post(API), an, create("Của nhân viên", "ROSE", 1)).andExpect(status().isForbidden());
        send(get(API + "/all"), an, null).andExpect(status().isForbidden());
        send(get(API + "/all"), hrHanoi, null).andExpect(status().isOk()); // xem được để chọn khi đăng bài
    }

    @Test
    void theNameIsUniqueIgnoringCaseAndTheColourMustBeInTheList() throws Exception {
        send(post(API), hrCompany, create("  chính SÁCH ", "ROSE", 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_NAME_EXISTS"));
        send(post(API), hrCompany, create("Màu lạ", "HOT_PINK", 1)).andExpect(status().isBadRequest());
        send(post(API), hrCompany, create("   ", "ROSE", 1)).andExpect(status().isBadRequest());
        send(post(API), hrCompany, create("x".repeat(51), "ROSE", 1)).andExpect(status().isBadRequest());
    }

    @Test
    void editingChangesTheNameColourAndOrderAndAnOldVersionIsRejected() throws Exception {
        String created = send(post(API), hrCompany, create("Tuyển dụng", "BLUE", 90)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(created, "$.data.id"));
        long version = JsonPath.parse(created).read("$.data.version", Long.class);

        Map<String, Object> edit = create("Tuyển dụng nội bộ", "TEAL_NOT_ALLOWED", 5);
        edit.put("version", version);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isBadRequest()); // màu ngoài danh sách

        edit.put("color", "GREEN");
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Tuyển dụng nội bộ"))
                .andExpect(jsonPath("$.data.color").value("GREEN"))
                .andExpect(jsonPath("$.data.sortOrder").value(5));

        // Gửi lại version cũ: người khác vừa sửa
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_VERSION_CONFLICT"));
        // Đổi sang tên của loại khác
        edit.put("version", version + 1);
        edit.put("name", "sự KIỆN");
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_NAME_EXISTS"));
        send(put(API + "/" + UUID.randomUUID()), hrCompany, edit).andExpect(status().isNotFound());
    }

    @Test
    void deactivatingHidesTheCategoryFromReadersButNotFromManagersAndItCanComeBack() throws Exception {
        UUID id = createCategory(hrCompany, "Tạm dùng", "ROSE", 60);
        send(get(API), an, null).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]", hasSize(1)));

        send(post(API + "/" + id + "/deactivate"), hrCompany, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
        send(get(API), an, null).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]", hasSize(0)));
        send(get(API + "/all"), hrCompany, null).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]", hasSize(1)));
        send(post(API + "/" + id + "/deactivate"), hrCompany, null).andExpect(status().isOk()); // làm lại: không lỗi

        send(post(API + "/" + id + "/activate"), hrCompany, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true));
        send(get(API), an, null).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]", hasSize(1)));

        send(post(API + "/" + id + "/deactivate"), hrHanoi, null).andExpect(status().isForbidden());
        send(post(API + "/" + UUID.randomUUID() + "/deactivate"), hrCompany, null).andExpect(status().isNotFound());
    }

    @Test
    void everyChangeIsAudited() throws Exception {
        UUID id = createCategory(hrCompany, "Có nhật ký", "BLUE", 70);
        Map<String, Object> edit = create("Có nhật ký 2", "BLUE", 70);
        edit.put("version", 0);
        send(put(API + "/" + id), hrCompany, edit).andExpect(status().isOk());
        send(post(API + "/" + id + "/deactivate"), hrCompany, null).andExpect(status().isOk());

        entityManager.flush();
        assertThat(jdbcTemplate.queryForList("""
                select action from audit_logs where target_type = 'ANNOUNCEMENT_CATEGORY' and target_id = ?
                """, String.class, id.toString()))
                .containsExactlyInAnyOrder("ANNOUNCEMENT_CATEGORY_CREATED", "ANNOUNCEMENT_CATEGORY_UPDATED",
                        "ANNOUNCEMENT_CATEGORY_UPDATED");
    }

    // ===== Hỗ trợ =====

    private ResultActions send(MockHttpServletRequestBuilder request, User actor, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private Map<String, Object> create(String name, String color, int sortOrder) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("color", color);
        body.put("sortOrder", sortOrder);
        return body;
    }

    private Map<String, Object> createEn(String name, String nameEn, String color, int sortOrder) {
        Map<String, Object> body = create(name, color, sortOrder);
        body.put("nameEn", nameEn);
        return body;
    }

    private UUID createCategory(User actor, String name, String color, int sortOrder) throws Exception {
        return createCategory(actor, name, color, sortOrder, null);
    }

    private UUID createCategory(User actor, String name, String color, int sortOrder, String nameEn) throws Exception {
        String json = send(post(API), actor, createEn(name, nameEn, color, sortOrder)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.data.id"));
    }
}
