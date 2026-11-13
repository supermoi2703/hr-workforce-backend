package com.hrmworkforce.backend.modules.announcement;

import com.hrmworkforce.backend.modules.announcement.event.AnnouncementPublishedEvent;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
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
 * Bảng tin nội bộ: quyền đăng theo phạm vi, vòng đời nháp → đăng → gỡ, và ai thấy bài nào. Sơ đồ:
 * <pre>
 * Hà Nội: HR Hà (HR), An (Phòng PTPM), Cúc (Phòng Kinh doanh)
 * Đà Nẵng: HR Đà Nẵng (HR), HR Tổng (HR + HR_COMPANY), Bình (Phòng Kinh doanh)
 * Admin: không có hồ sơ nhân viên
 * </pre>
 */
@Transactional
@RecordApplicationEvents
class AnnouncementIntegrationTest extends AbstractIntegrationTest {

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();
    private final UUID sales = UUID.randomUUID();
    // Bốn loại có sẵn từ migration V20261115_2
    private static final UUID EVENT = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID HEALTH = UUID.fromString("00000000-0000-0000-0000-00000000c003");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000c004");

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
    @Autowired
    private ApplicationEvents events;

    private User hrHanoi;
    private User hrDanang;
    private User hrCompany;
    private User admin;
    private User an;
    private User cuc;
    private User binh;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, null, null);
        employees.ensureOrgUnits(hanoi, sales, null, null);
        employees.ensureOrgUnits(danang, sales, null, null);
        hrHanoi = people.member("an.hr-hn@test.com", RoleCodes.HR, ptpm, null, hanoi);
        hrDanang = people.member("an.hr-dn@test.com", RoleCodes.HR, ptpm, null, danang);
        hrCompany = people.member("an.hr-company@test.com", RoleCodes.HR, ptpm, null, danang);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        admin = people.person("an.admin@test.com", RoleCodes.ADMIN, null);
        an = people.member("an.an@test.com", RoleCodes.EMPLOYEE, ptpm, null, hanoi);
        cuc = people.member("an.cuc@test.com", RoleCodes.EMPLOYEE, sales, null, hanoi);
        binh = people.member("an.binh@test.com", RoleCodes.EMPLOYEE, sales, null, danang);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    // ===== Quyền đăng và đối tượng nhận =====

    @Test
    void hrCreatesADraftForTheirOwnOfficeAndTheOfficeDefaultsToIt() throws Exception {
        // Bỏ trống officeId: lấy văn phòng của HR
        send(post("/api/announcements"), hrHanoi, body("Khám sức khỏe", "OFFICE", null, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.audienceType").value("OFFICE"))
                .andExpect(jsonPath("$.data.officeId").value(hanoi.toString()))
                .andExpect(jsonPath("$.data.publishedAt").doesNotExist());
    }

    @Test
    void hrCannotTargetAnotherOfficeADepartmentOrTheWholeCompany() throws Exception {
        rejected(hrHanoi, body("Của Đà Nẵng", "OFFICE", danang, null), status().isForbidden(),
                "ANNOUNCEMENT_AUDIENCE_FORBIDDEN");
        rejected(hrHanoi, body("Cả công ty", "COMPANY", null, null), status().isForbidden(),
                "ANNOUNCEMENT_AUDIENCE_FORBIDDEN");
        rejected(hrHanoi, body("Của phòng", "DEPARTMENT", null, ptpm), status().isForbidden(),
                "ANNOUNCEMENT_AUDIENCE_FORBIDDEN");
    }

    @Test
    void hrCompanyAndAdminCanTargetAnyAudience() throws Exception {
        for (User actor : List.of(hrCompany, admin)) {
            send(post("/api/announcements"), actor, body("Cả công ty", "COMPANY", null, null))
                    .andExpect(status().isCreated());
            send(post("/api/announcements"), actor, body("Một văn phòng", "OFFICE", danang, null))
                    .andExpect(status().isCreated());
            send(post("/api/announcements"), actor, body("Một phòng", "DEPARTMENT", null, ptpm))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.audienceName").value("Test department"));
        }
    }

    @Test
    void employeesCannotManageAnnouncements() throws Exception {
        send(post("/api/announcements"), an, body("Thử", "COMPANY", null, null)).andExpect(status().isForbidden());
        send(get("/api/announcements/manage"), an, null).andExpect(status().isForbidden());
    }

    @Test
    void theAudienceAndTheTextAreValidated() throws Exception {
        rejected(admin, body("Cả công ty", "COMPANY", hanoi, null), status().isBadRequest(),
                "ANNOUNCEMENT_AUDIENCE_INVALID");
        rejected(admin, body("Thiếu văn phòng", "OFFICE", null, null), status().isBadRequest(),
                "ANNOUNCEMENT_AUDIENCE_INVALID");
        rejected(admin, body("Không có văn phòng này", "OFFICE", UUID.randomUUID(), null), status().isBadRequest(),
                "ANNOUNCEMENT_AUDIENCE_INVALID");
        rejected(admin, body(" ", "COMPANY", null, null), status().isBadRequest(), "VALIDATION_ERROR");
        rejected(admin, body("x".repeat(201), "COMPANY", null, null), status().isBadRequest(), "VALIDATION_ERROR");
        Map<String, Object> noContent = body("Rỗng", "COMPANY", null, null);
        noContent.put("content", "  ");
        rejected(admin, noContent, status().isBadRequest(), "VALIDATION_ERROR");
    }

    // ===== Vòng đời =====

    @Test
    void draftToPublishedToRemovedAndTheEventIsPublishedOnce() throws Exception {
        UUID id = create(hrCompany, body("Đổi cách tính phép", "COMPANY", null, null));
        assertThat(events.stream(AnnouncementPublishedEvent.class).count()).isZero();

        send(post("/api/announcements/" + id + "/publish"), hrCompany, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedAt").exists())
                .andExpect(jsonPath("$.data.publishedByName").isNotEmpty());
        assertThat(events.stream(AnnouncementPublishedEvent.class).toList()).singleElement().satisfies(event -> {
            assertThat(event.announcementId()).isEqualTo(id);
            assertThat(event.title()).isEqualTo("Đổi cách tính phép");
            assertThat(event.publishedBy()).isEqualTo(hrCompany.getId());
        });

        send(post("/api/announcements/" + id + "/publish"), hrCompany, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_INVALID_STATE"));
        assertThat(events.stream(AnnouncementPublishedEvent.class).count()).isEqualTo(1);

        send(post("/api/announcements/" + id + "/remove"), hrCompany, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REMOVED"));
        send(post("/api/announcements/" + id + "/remove"), hrCompany, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_INVALID_STATE"));
        send(post("/api/announcements/" + id + "/publish"), hrCompany, null)
                .andExpect(status().isConflict());
    }

    @Test
    void aDraftCanBeRemovedWithoutEverBeingPublished() throws Exception {
        UUID id = create(hrHanoi, body("Nháp bỏ đi", "OFFICE", null, null));

        send(post("/api/announcements/" + id + "/remove"), hrHanoi, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REMOVED"));
        assertThat(events.stream(AnnouncementPublishedEvent.class).count()).isZero();
    }

    @Test
    void aPublishedAnnouncementKeepsItsAudienceButTheTextCanChange() throws Exception {
        UUID id = create(hrCompany, body("Bản đầu", "OFFICE", hanoi, null));
        publish(hrCompany, id);
        long version = detailOf(hrCompany, id).read("$.data.version", Long.class);

        Map<String, Object> edit = body("Bản sửa", "OFFICE", hanoi, null);
        edit.put("content", "Nội dung mới");
        edit.put("pinned", true);
        edit.put("version", version);
        send(put("/api/announcements/" + id), hrCompany, edit)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Bản sửa"))
                .andExpect(jsonPath("$.data.pinned").value(true))
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // Đối tượng nhận bị khóa sau khi đăng
        Map<String, Object> move = body("Bản sửa", "COMPANY", null, null);
        move.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), hrCompany, move)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_AUDIENCE_LOCKED"));
    }

    @Test
    void aDraftCanChangeItsAudience() throws Exception {
        UUID id = create(hrCompany, body("Nháp", "OFFICE", hanoi, null));
        Map<String, Object> edit = body("Nháp", "DEPARTMENT", null, ptpm);
        edit.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));

        send(put("/api/announcements/" + id), hrCompany, edit)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audienceType").value("DEPARTMENT"))
                .andExpect(jsonPath("$.data.officeId").doesNotExist())
                .andExpect(jsonPath("$.data.departmentId").value(ptpm.toString()));
    }

    @Test
    void anOldVersionIsRejectedAndARemovedAnnouncementCannotBeEdited() throws Exception {
        UUID id = create(hrCompany, body("Bản gốc", "COMPANY", null, null));
        long oldVersion = detailOf(hrCompany, id).read("$.data.version", Long.class);
        Map<String, Object> first = body("Người A sửa", "COMPANY", null, null);
        first.put("version", oldVersion);
        send(put("/api/announcements/" + id), hrCompany, first).andExpect(status().isOk());

        Map<String, Object> second = body("Người B sửa", "COMPANY", null, null);
        second.put("version", oldVersion);
        send(put("/api/announcements/" + id), hrCompany, second)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_VERSION_CONFLICT"));

        send(post("/api/announcements/" + id + "/remove"), hrCompany, null).andExpect(status().isOk());
        Map<String, Object> third = body("Sửa bài đã gỡ", "COMPANY", null, null);
        third.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), hrCompany, third)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_INVALID_STATE"));
    }

    @Test
    void editingWithoutChangesLeavesNoAuditRow() throws Exception {
        UUID id = create(hrCompany, body("Giữ nguyên", "COMPANY", null, null));
        Map<String, Object> same = body("Giữ nguyên", "COMPANY", null, null);
        same.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));

        send(put("/api/announcements/" + id), hrCompany, same).andExpect(status().isOk());

        assertThat(actionsOf(id)).containsExactly("ANNOUNCEMENT_CREATED");
    }

    @Test
    void everyStepIsAudited() throws Exception {
        UUID id = create(hrCompany, body("Có nhật ký", "COMPANY", null, null));
        Map<String, Object> edit = body("Có nhật ký, đã sửa", "COMPANY", null, null);
        edit.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), hrCompany, edit).andExpect(status().isOk());
        publish(hrCompany, id);
        send(post("/api/announcements/" + id + "/remove"), hrCompany, null).andExpect(status().isOk());

        // Cả bốn bước nằm trong một transaction của test nên không so thứ tự
        assertThat(actionsOf(id)).containsExactlyInAnyOrder("ANNOUNCEMENT_CREATED", "ANNOUNCEMENT_UPDATED",
                "ANNOUNCEMENT_PUBLISHED", "ANNOUNCEMENT_REMOVED");
    }

    // ===== Phạm vi quản lý =====

    @Test
    void hrOnlyManagesAnnouncementsOfTheirOwnOffice() throws Exception {
        UUID ofHanoi = create(hrHanoi, body("Hà Nội", "OFFICE", null, null));
        UUID ofDanang = create(hrCompany, body("Đà Nẵng", "OFFICE", danang, null));
        UUID ofCompany = create(hrCompany, body("Cả công ty", "COMPANY", null, null));

        // HR Hà Nội chỉ thấy bài của văn phòng mình; bài khác trả 404 như không tồn tại
        send(get("/api/announcements/manage"), hrHanoi, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].id").value(ofHanoi.toString()));
        for (UUID other : List.of(ofDanang, ofCompany)) {
            send(get("/api/announcements/manage/" + other), hrHanoi, null).andExpect(status().isNotFound());
            send(post("/api/announcements/" + other + "/publish"), hrHanoi, null).andExpect(status().isNotFound());
            send(post("/api/announcements/" + other + "/remove"), hrHanoi, null).andExpect(status().isNotFound());
        }
        // HR Đà Nẵng không động được vào bài của Hà Nội
        send(get("/api/announcements/manage/" + ofHanoi), hrDanang, null).andExpect(status().isNotFound());

        // HR_COMPANY thấy cả ba
        send(get("/api/announcements/manage"), hrCompany, null)
                .andExpect(jsonPath("$.data.content", hasSize(3)));
        send(get("/api/announcements/manage?status=PUBLISHED"), hrCompany, null)
                .andExpect(jsonPath("$.data.content", hasSize(0)));
    }

    // ===== Ai thấy bài nào =====

    @Test
    void readersOnlySeePublishedAnnouncementsAddressedToThem() throws Exception {
        UUID company = publishedPost(hrCompany, body("Cả công ty", "COMPANY", null, null));
        UUID ofHanoi = publishedPost(hrCompany, body("Hà Nội", "OFFICE", hanoi, null));
        UUID ofDanang = publishedPost(hrCompany, body("Đà Nẵng", "OFFICE", danang, null));
        UUID ofPtpm = publishedPost(hrCompany, body("Phòng PTPM", "DEPARTMENT", null, ptpm));
        UUID ofSales = publishedPost(hrCompany, body("Phòng Kinh doanh", "DEPARTMENT", null, sales));
        create(hrCompany, body("Còn là nháp", "COMPANY", null, null));
        UUID removed = publishedPost(hrCompany, body("Đã gỡ", "COMPANY", null, null));
        send(post("/api/announcements/" + removed + "/remove"), hrCompany, null).andExpect(status().isOk());

        // An: Hà Nội, phòng PTPM
        assertThat(idsSeenBy(an)).containsExactlyInAnyOrder(company, ofHanoi, ofPtpm);
        // Cúc: Hà Nội, phòng Kinh doanh
        assertThat(idsSeenBy(cuc)).containsExactlyInAnyOrder(company, ofHanoi, ofSales);
        // Bình: Đà Nẵng, phòng Kinh doanh
        assertThat(idsSeenBy(binh)).containsExactlyInAnyOrder(company, ofDanang, ofSales);

        // Bài ngoài đối tượng nhận, nháp và đã gỡ đều là 404, kể cả khi biết đường dẫn
        send(get("/api/announcements/" + ofDanang), an, null).andExpect(status().isNotFound());
        send(get("/api/announcements/" + ofSales), an, null).andExpect(status().isNotFound());
        send(get("/api/announcements/" + removed), an, null).andExpect(status().isNotFound());
        send(get("/api/announcements/" + ofHanoi), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("Nội dung của Hà Nội"));
    }

    @Test
    void anAccountWithoutAnEmployeeProfileOnlySeesCompanyWideAnnouncements() throws Exception {
        UUID company = publishedPost(hrCompany, body("Cả công ty", "COMPANY", null, null));
        publishedPost(hrCompany, body("Hà Nội", "OFFICE", hanoi, null));
        publishedPost(hrCompany, body("Phòng PTPM", "DEPARTMENT", null, ptpm));

        assertThat(idsSeenBy(admin)).containsExactly(company);
    }

    @Test
    void pinnedComeFirstThenNewestFirstAndTheResponseCarriesNames() throws Exception {
        UUID oldPost = publishedPost(hrCompany, body("Cũ", "COMPANY", null, null));
        UUID newPost = publishedPost(hrCompany, body("Mới", "COMPANY", null, null));
        Map<String, Object> pinned = body("Ghim", "OFFICE", hanoi, null);
        pinned.put("pinned", true);
        UUID pinnedPost = publishedPost(hrCompany, pinned);
        // published_at do transaction quyết định; tách ba bài ra để thứ tự không phụ thuộc đồng hồ
        jdbcTemplate.update("update announcements set published_at = now() - interval '3 days' where id = ?", oldPost);
        jdbcTemplate.update("update announcements set published_at = now() - interval '2 days' where id = ?", newPost);
        jdbcTemplate.update("update announcements set published_at = now() - interval '5 days' where id = ?",
                pinnedPost);
        entityManager.clear();

        String json = send(get("/api/announcements"), an, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(json, "$.data.content[*].id"))
                .containsExactly(pinnedPost.toString(), newPost.toString(), oldPost.toString());
        assertThat(JsonPath.<String>read(json, "$.data.content[0].audienceName")).isEqualTo("Test office");
        assertThat(JsonPath.<String>read(json, "$.data.content[0].publishedByName")).isNotBlank();
        assertThat(JsonPath.<String>read(json, "$.data.content[1].audienceName")).isNull();
    }

    @Test
    void searchByTitleFilterByCategoryAndThePageSizeIsCapped() throws Exception {
        publishedPost(hrCompany, body("Khám sức khỏe định kỳ", "COMPANY", null, null), HEALTH);
        publishedPost(hrCompany, body("Du lịch hè", "COMPANY", null, null), EVENT);
        publishedPost(hrCompany, body("Giảm 100% phí gửi xe", "COMPANY", null, null), OTHER);

        send(get("/api/announcements?q=KHÁM"), an, null)
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].title").value("Khám sức khỏe định kỳ"));
        send(get("/api/announcements").param("categoryId", EVENT.toString()), an, null)
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].category.name").value("Sự kiện"))
                .andExpect(jsonPath("$.data.content[0].category.color").value("GREEN"));
        // % và _ trong từ khóa là chữ thường, không phải ký tự thay thế của LIKE
        // (.param thay vì chuỗi URL: MockMvc mã hóa lại chuỗi URL nên "%25" thành "%2525")
        send(get("/api/announcements").param("q", "100%"), an, null)
                .andExpect(jsonPath("$.data.content", hasSize(1)));
        send(get("/api/announcements").param("q", "%"), an, null).andExpect(jsonPath("$.data.content", hasSize(1)));
        send(get("/api/announcements").param("q", "_"), an, null).andExpect(jsonPath("$.data.content", hasSize(0)));
        send(get("/api/announcements?size=500"), an, null).andExpect(jsonPath("$.data.size").value(50));
    }

    // ===== Loại bài =====

    @Test
    void aCategoryThatIsNotInUseCannotBePickedButOldPostsKeepIt() throws Exception {
        UUID id = create(hrCompany, body("Bài cũ", "COMPANY", null, null));
        jdbcTemplate.update("update announcement_categories set active = false where id = ?", OTHER);
        entityManager.clear();

        // Bài mới không chọn được loại đã ngừng dùng
        rejected(hrCompany, body("Bài mới", "COMPANY", null, null), status().isBadRequest(),
                "ANNOUNCEMENT_CATEGORY_INVALID");
        Map<String, Object> unknown = body("Loại lạ", "COMPANY", null, null);
        unknown.put("categoryId", UUID.randomUUID());
        rejected(hrCompany, unknown, status().isBadRequest(), "ANNOUNCEMENT_CATEGORY_INVALID");

        // Bài cũ vẫn sửa được khi giữ nguyên loại, và vẫn hiện đúng loại
        Map<String, Object> edit = body("Bài cũ, đã sửa", "COMPANY", null, null);
        edit.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), hrCompany, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category.name").value("Khác"));

        // ... nhưng không đổi sang loại đã ngừng dùng khác được
        jdbcTemplate.update("update announcement_categories set active = false where id = ?", EVENT);
        entityManager.clear();
        Map<String, Object> change = body("Bài cũ, đã sửa", "COMPANY", null, null);
        change.put("categoryId", EVENT);
        change.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), hrCompany, change).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CATEGORY_INVALID"));
    }

    @Test
    void changingTheCategoryIsAudited() throws Exception {
        UUID id = create(hrCompany, body("Đổi loại", "COMPANY", null, null));
        Map<String, Object> edit = body("Đổi loại", "COMPANY", null, null);
        edit.put("categoryId", HEALTH);
        edit.put("version", detailOf(hrCompany, id).read("$.data.version", Long.class));

        send(put("/api/announcements/" + id), hrCompany, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category.name").value("Sức khỏe"))
                .andExpect(jsonPath("$.data.category.color").value("AMBER"));

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("""
                select metadata::text from audit_logs
                where action = 'ANNOUNCEMENT_UPDATED' and target_id = ?
                """, String.class, id.toString())).contains("category");
    }

    // ===== Ảnh bìa =====

    @Test
    void onlyYourOwnFinishedCoverImageIsAccepted() throws Exception {
        UUID mine = storedFile(hrCompany, "ANNOUNCEMENT_COVER", "ACTIVE");
        UUID someoneElses = storedFile(hrHanoi, "ANNOUNCEMENT_COVER", "ACTIVE");
        UUID unfinished = storedFile(hrCompany, "ANNOUNCEMENT_COVER", "PENDING");
        UUID wrongKind = storedFile(hrCompany, "LEAVE_ATTACHMENT", "ACTIVE");

        Map<String, Object> ok = body("Có ảnh bìa", "COMPANY", null, null);
        ok.put("coverFileId", mine);
        send(post("/api/announcements"), hrCompany, ok).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.coverFileId").value(mine.toString()));

        // File của người khác, chưa tải xong, sai loại hoặc không tồn tại: không dùng được (kể cả lấy link xem file riêng tư)
        for (UUID bad : List.of(someoneElses, unfinished, wrongKind, UUID.randomUUID())) {
            Map<String, Object> body = body("Ảnh không hợp lệ", "COMPANY", null, null);
            body.put("coverFileId", bad);
            rejected(hrCompany, body, status().isBadRequest(), "ANNOUNCEMENT_COVER_INVALID");
        }
    }

    @Test
    void theCoverStaysWhenAnotherHrEditsAndCanBeChangedOrRemoved() throws Exception {
        UUID first = storedFile(hrCompany, "ANNOUNCEMENT_COVER", "ACTIVE");
        Map<String, Object> create = body("Đổi ảnh bìa", "COMPANY", null, null);
        create.put("coverFileId", first);
        UUID id = create(hrCompany, create);
        publish(hrCompany, id);

        // Admin sửa chữ, giữ nguyên ảnh do HR_COMPANY tải lên: không bị kiểm tra lại, ảnh còn nguyên
        Map<String, Object> keep = body("Đổi ảnh bìa, sửa chữ", "COMPANY", null, null);
        keep.put("coverFileId", first);
        keep.put("version", detailOf(admin, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), admin, keep).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverFileId").value(first.toString()));

        // Đổi sang ảnh của mình
        UUID second = storedFile(admin, "ANNOUNCEMENT_COVER", "ACTIVE");
        Map<String, Object> change = body("Đổi ảnh bìa, sửa chữ", "COMPANY", null, null);
        change.put("coverFileId", second);
        change.put("version", detailOf(admin, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), admin, change).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverFileId").value(second.toString()))
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // Bỏ ảnh
        Map<String, Object> remove = body("Đổi ảnh bìa, sửa chữ", "COMPANY", null, null);
        remove.put("version", detailOf(admin, id).read("$.data.version", Long.class));
        send(put("/api/announcements/" + id), admin, remove).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverFileId").doesNotExist());
    }

    @Test
    void whenTheStorageIsDownThePostStillOpensJustWithoutTheImage() throws Exception {
        // Môi trường test tắt kho (app.storage.enabled=false): không ký được link, bài vẫn đọc được
        UUID cover = storedFile(hrCompany, "ANNOUNCEMENT_COVER", "ACTIVE");
        Map<String, Object> body = body("Kho tắt", "COMPANY", null, null);
        body.put("coverFileId", cover);
        UUID id = publishedPost(hrCompany, body);

        send(get("/api/announcements/" + id), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverFileId").value(cover.toString()))
                .andExpect(jsonPath("$.data.coverUrl").doesNotExist());
        send(get("/api/announcements"), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].coverUrl").doesNotExist());
    }

    // ===== Hỗ trợ =====

    /** Một dòng stored_files do người dùng này tải lên (chỉ metadata, không có object thật trên kho). */
    private UUID storedFile(User owner, String purpose, String fileStatus) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into stored_files (id, purpose, object_key, content_type, size_bytes, status, owner_user_id,
                                          uploaded_at)
                values (?, ?, ?, 'image/webp', 100, ?, ?, now())
                """, id, purpose, "test/covers/" + id + ".webp", fileStatus, owner.getId());
        return id;
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               User actor, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private void rejected(User actor, Map<String, Object> body, ResultMatcher httpStatus, String code)
            throws Exception {
        send(post("/api/announcements"), actor, body).andExpect(httpStatus).andExpect(jsonPath("$.code").value(code));
    }

    private Map<String, Object> body(String title, String audience, UUID officeId, UUID departmentId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("content", "Nội dung của " + title);
        body.put("categoryId", OTHER);
        body.put("coverFileId", null);
        body.put("pinned", false);
        body.put("audienceType", audience);
        body.put("officeId", officeId);
        body.put("departmentId", departmentId);
        return body;
    }

    private UUID create(User actor, Map<String, Object> body) throws Exception {
        String json = send(post("/api/announcements"), actor, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.data.id"));
    }

    private void publish(User actor, UUID id) throws Exception {
        send(post("/api/announcements/" + id + "/publish"), actor, null).andExpect(status().isOk());
    }

    private UUID publishedPost(User actor, Map<String, Object> body) throws Exception {
        UUID id = create(actor, body);
        publish(actor, id);
        return id;
    }

    private UUID publishedPost(User actor, Map<String, Object> body, UUID categoryId) throws Exception {
        body.put("categoryId", categoryId);
        return publishedPost(actor, body);
    }

    private com.jayway.jsonpath.DocumentContext detailOf(User actor, UUID id) throws Exception {
        return JsonPath.parse(send(get("/api/announcements/manage/" + id), actor, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private List<UUID> idsSeenBy(User reader) throws Exception {
        String json = send(get("/api/announcements"), reader, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<List<String>>read(json, "$.data.content[*].id").stream().map(UUID::fromString).toList();
    }

    private List<String> actionsOf(UUID id) {
        entityManager.flush();
        return jdbcTemplate.queryForList("""
                select action from audit_logs where target_type = 'ANNOUNCEMENT' and target_id = ?
                """, String.class, id.toString());
    }
}
