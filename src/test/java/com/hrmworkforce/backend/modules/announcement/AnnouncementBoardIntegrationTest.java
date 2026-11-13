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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trang chủ bảng tin trong một lần gọi: "tin nhanh" và mỗi loại đang dùng một khối. Sơ đồ: HR Tổng (HR + HR_COMPANY) đăng
 * bài; An ở Hà Nội đọc; Admin không có hồ sơ.
 */
@Transactional
class AnnouncementBoardIntegrationTest extends AbstractIntegrationTest {

    private static final String BOARD = "/api/announcements/board";
    // Bốn loại có sẵn từ migration V20261112_3, theo thứ tự hiển thị
    private static final UUID POLICY = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID EVENT = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID HEALTH = UUID.fromString("00000000-0000-0000-0000-00000000c003");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000c004");

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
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

    private User hrCompany;
    private User admin;
    private User an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, null, null);
        employees.ensureOrgUnits(danang, ptpm, null, null);
        hrCompany = people.member("board.hr-company@test.com", RoleCodes.HR, ptpm, null, danang);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        admin = people.person("board.admin@test.com", RoleCodes.ADMIN, null);
        an = people.member("board.an@test.com", RoleCodes.EMPLOYEE, ptpm, null, hanoi);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void sectionsFollowTheCategoryOrderAndACategoryWithoutPostsHasNoSection() throws Exception {
        published("Chính sách 1", POLICY, false);
        published("Sức khỏe 1", HEALTH, false);
        published("Chính sách 2", POLICY, false);

        String json = board(an, "");

        // Sự kiện và Khác không có bài nào: không có khối
        assertThat(JsonPath.<List<String>>read(json, "$.data.sections[*].category.name"))
                .containsExactly("Chính sách", "Sức khỏe");
        assertThat(JsonPath.<List<String>>read(json, "$.data.sections[*].category.color"))
                .containsExactly("BLUE", "AMBER");
        // Mỗi khối mang cả tên tiếng Anh để giao diện tiếng Anh dùng
        assertThat(JsonPath.<List<String>>read(json, "$.data.sections[*].category.nameEn"))
                .containsExactly("Policy", "Health");
        assertThat(JsonPath.<List<String>>read(json, "$.data.quickNews[*].category.nameEn")).contains("Policy", "Health");
        assertThat(JsonPath.<List<Integer>>read(json, "$.data.sections[*].total")).containsExactly(2, 1);
    }

    @Test
    void eachSectionIsCappedButTheTotalCountsEveryPost() throws Exception {
        for (int i = 1; i <= 5; i++) {
            published("Chính sách " + i, POLICY, false);
        }

        String json = board(an, "?perCategory=2");

        assertThat(JsonPath.<List<String>>read(json, "$.data.sections[0].items[*].title")).hasSize(2);
        assertThat(JsonPath.<Integer>read(json, "$.data.sections[0].total")).isEqualTo(5);
    }

    @Test
    void pinnedPostsComeFirstInASectionAndInTheQuickNews() throws Exception {
        UUID old = published("Cũ nhưng được ghim", POLICY, true);
        UUID newer = published("Mới", POLICY, false);
        UUID newest = published("Mới nhất", EVENT, false);
        jdbcTemplate.update("update announcements set published_at = now() - interval '5 days' where id = ?", old);
        jdbcTemplate.update("update announcements set published_at = now() - interval '2 days' where id = ?", newer);
        jdbcTemplate.update("update announcements set published_at = now() - interval '1 day' where id = ?", newest);
        entityManager.clear();

        String json = board(an, "");

        assertThat(JsonPath.<List<String>>read(json, "$.data.quickNews[*].id"))
                .containsExactly(old.toString(), newest.toString(), newer.toString());
        assertThat(JsonPath.<List<String>>read(json, "$.data.sections[0].items[*].id"))
                .containsExactly(old.toString(), newer.toString());
    }

    @Test
    void onlyPostsAddressedToTheReaderAppear() throws Exception {
        UUID company = published("Cả công ty", OTHER, false);
        UUID ofHanoi = postFor("Hà Nội", OTHER, "OFFICE", hanoi);
        postFor("Đà Nẵng", OTHER, "OFFICE", danang);
        create(body("Nháp", OTHER, false, "COMPANY", null));
        UUID removed = published("Đã gỡ", OTHER, false);
        send(post("/api/announcements/" + removed + "/remove"), hrCompany, null).andExpect(status().isOk());

        String json = board(an, "");

        assertThat(JsonPath.<List<String>>read(json, "$.data.quickNews[*].id"))
                .containsExactlyInAnyOrder(company.toString(), ofHanoi.toString());
        // Tổng của khối cũng chỉ đếm bài người đọc được xem
        assertThat(JsonPath.<Integer>read(json, "$.data.sections[0].total")).isEqualTo(2);
    }

    @Test
    void anAccountWithoutAnEmployeeProfileOnlySeesCompanyWidePosts() throws Exception {
        UUID company = published("Cả công ty", OTHER, false);
        postFor("Hà Nội", OTHER, "OFFICE", hanoi);

        String json = board(admin, "");

        assertThat(JsonPath.<List<String>>read(json, "$.data.quickNews[*].id")).containsExactly(company.toString());
    }

    @Test
    void aCategoryNoLongerInUseHasNoSectionButItsPostsStayInTheQuickNews() throws Exception {
        UUID retired = published("Của loại đã ngừng dùng", POLICY, false);
        published("Của loại còn dùng", EVENT, false);
        jdbcTemplate.update("update announcement_categories set active = false where id = ?", POLICY);
        entityManager.clear();

        String json = board(an, "");

        assertThat(JsonPath.<List<String>>read(json, "$.data.sections[*].category.name")).containsExactly("Sự kiện");
        assertThat(JsonPath.<List<String>>read(json, "$.data.quickNews[*].id")).contains(retired.toString());
    }

    @Test
    void theLimitsAreCappedInsteadOfRejected() throws Exception {
        for (int i = 1; i <= 9; i++) {
            published("Bài " + i, POLICY, false);
        }

        String huge = board(an, "?perCategory=100&quick=100");
        assertThat(JsonPath.<List<String>>read(huge, "$.data.sections[0].items[*].id")).hasSize(8); // tối đa 8
        assertThat(JsonPath.<Integer>read(huge, "$.data.sections[0].total")).isEqualTo(9);
        assertThat(JsonPath.<List<String>>read(huge, "$.data.quickNews[*].id")).hasSize(9);

        String tiny = board(an, "?perCategory=0&quick=-3");
        assertThat(JsonPath.<List<String>>read(tiny, "$.data.sections[0].items[*].id")).hasSize(1); // tối thiểu 1
        assertThat(JsonPath.<List<String>>read(tiny, "$.data.quickNews[*].id")).hasSize(1);
    }

    @Test
    void anEmptyBoardIsNotAnError() throws Exception {
        String json = board(an, "");

        assertThat(JsonPath.<List<String>>read(json, "$.data.quickNews")).isEmpty();
        assertThat(JsonPath.<List<String>>read(json, "$.data.sections")).isEmpty();
    }

    // ===== Hỗ trợ =====

    private String board(User reader, String query) throws Exception {
        return send(get(BOARD + query), reader, null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    private UUID published(String title, UUID categoryId, boolean pinned) throws Exception {
        return publish(create(body(title, categoryId, pinned, "COMPANY", null)));
    }

    private UUID postFor(String title, UUID categoryId, String audience, UUID officeId) throws Exception {
        return publish(create(body(title, categoryId, false, audience, officeId)));
    }

    private UUID publish(UUID id) throws Exception {
        send(post("/api/announcements/" + id + "/publish"), hrCompany, null).andExpect(status().isOk());
        return id;
    }

    private UUID create(Map<String, Object> body) throws Exception {
        String json = send(post("/api/announcements"), hrCompany, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.data.id"));
    }

    private Map<String, Object> body(String title, UUID categoryId, boolean pinned, String audience, UUID officeId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("content", "Nội dung của " + title);
        body.put("categoryId", categoryId);
        body.put("coverFileId", null);
        body.put("pinned", pinned);
        body.put("audienceType", audience);
        body.put("officeId", officeId);
        body.put("departmentId", null);
        return body;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, User actor, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }
}
