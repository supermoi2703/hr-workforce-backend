package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 T2 (tools/cards/T2-task-attachments.md): file đính kèm của task, kịch bản A-1..A-12. Kho giả lập (test tắt kho thật).
 Minh là PM dự án AT. Hoa tạo task, Minh giao cho An. Chi là thành viên khác. Bình không thuộc dự án.
 */
@Transactional
class TaskAttachmentIntegrationTest extends AbstractIntegrationTest {

    private static final String FILES = "https://files.test/";

    @MockitoBean
    private ObjectStorage storage;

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
    private Clock clock;
    @PersistenceContext
    private EntityManager entityManager;

    private Actor minh;
    private Actor hoa;
    private Actor an;
    private Actor chi;
    private Actor binh;
    private UUID project;
    private String task;
    private LocalDate today;

    private record Actor(UUID userId, String token) {
    }

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        when(storage.presignDownload(anyString(), any(), any())).thenAnswer(inv -> new ObjectStorage.PresignedDownload(
                URI.create(FILES + inv.getArgument(0)), Instant.now().plus(Duration.ofMinutes(10))));

        UUID office = org.office("ATHN");
        UUID dept = org.department("ATDEV", false);
        UUID tungId = org.employee("Tung", office, dept, null);
        UUID minhId = org.employee("Minh", office, dept, null);
        UUID hoaId = org.employee("Hoa", office, dept, null);
        UUID anId = org.employee("An", office, dept, null);
        UUID chiId = org.employee("Chi", office, dept, null);
        UUID binhId = org.employee("Binh", office, dept, null);
        org.head(dept, tungId);
        Actor tung = actor("tung@attach.test", RoleCodes.MANAGER, tungId);
        minh = actor("minh@attach.test", RoleCodes.EMPLOYEE, minhId);
        hoa = actor("hoa@attach.test", RoleCodes.EMPLOYEE, hoaId);
        an = actor("an@attach.test", RoleCodes.EMPLOYEE, anId);
        chi = actor("chi@attach.test", RoleCodes.EMPLOYEE, chiId);
        binh = actor("binh@attach.test", RoleCodes.EMPLOYEE, binhId);

        project = UUID.fromString(read(send(post("/api/projects"), tung, """
                {"code": "AT", "name": "Attach", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50, "startDate": "%s"}
                """.formatted(dept, office, minhId, today.minusDays(30))).andExpect(status().isCreated()), "$.data.id"));
        member(hoaId);
        member(anId);
        member(chiId);

        task = read(send(post("/api/projects/" + project + "/tasks"), hoa, "{\"title\": \"Thiết kế màn hình\"}")
                .andExpect(status().isCreated()), "$.data.card.id");
        long version = ((Number) JsonPath.read(send(get("/api/tasks/by-key/" + key()), hoa, null)
                .andReturn().getResponse().getContentAsString(), "$.data.card.version")).longValue();
        send(post("/api/tasks/" + task + "/assign"), minh,
                "{\"assigneeId\": \"%s\", \"version\": %d}".formatted(anId, version)).andExpect(status().isOk());
    }

    // A-1
    @Test
    void theTaskCreatorAttachesAFileAndItIsRecorded() throws Exception {
        UUID file = uploaded(hoa, "thiet-ke.png", "image/png", 2 * 1024 * 1024);

        attach(hoa, file).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fileName").value("thiet-ke.png"))
                .andExpect(jsonPath("$.data.uploadedBy.fullName").value("Hoa"))
                .andExpect(jsonPath("$.data.url").value(FILES + objectKey(file)));
        send(get(attachments()), hoa, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canManage").value(true))
                .andExpect(jsonPath("$.data.maxFiles").value(10))
                .andExpect(jsonPath("$.data.maxSizeBytes").value(10 * 1024 * 1024))
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].contentType").value("image/png"));
        send(get("/api/tasks/" + task + "/events"), hoa, null)
                .andExpect(jsonPath("$.data[?(@.kind == 'ATTACHMENT_ADDED')].to").value("thiet-ke.png"));
    }

    // A-2, A-11 (xóa)
    @Test
    void thePmAttachesAndRemovesAnyFileWhichIsThenDiscarded() throws Exception {
        UUID hoaFile = uploaded(hoa, "thiet-ke.png", "image/png", 1000);
        String hoaAttachment = read(attach(hoa, hoaFile).andExpect(status().isCreated()), "$.data.id");
        attach(minh, uploaded(minh, "spec.pdf", "application/pdf", 1000)).andExpect(status().isCreated());

        send(delete(attachments() + "/" + hoaAttachment), minh, null).andExpect(status().isOk());
        send(get(attachments()), minh, null).andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].fileName").value("spec.pdf"));
        assertThat(jdbc.queryForObject("select status from stored_files where id = ?", String.class, hoaFile))
                .isEqualTo("DELETED");
        verify(storage).delete(objectKey(hoaFile));
        send(get("/api/tasks/" + task + "/events"), minh, null)
                .andExpect(jsonPath("$.data[?(@.kind == 'ATTACHMENT_REMOVED')].from").value("thiet-ke.png"));
    }

    // A-3, A-4
    @Test
    void theAssigneeAndOtherMembersOnlyViewAndDownload() throws Exception {
        String attachment = read(attach(hoa, uploaded(hoa, "a.png", "image/png", 1000)), "$.data.id");

        for (Actor viewer : new Actor[] {an, chi}) {
            send(get(attachments()), viewer, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.canManage").value(false))
                    .andExpect(jsonPath("$.data.items[0].url").isNotEmpty());
            attach(viewer, uploaded(viewer, "b.png", "image/png", 1000)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PROJECT_ACTION_FORBIDDEN"));
            send(delete(attachments() + "/" + attachment), viewer, null).andExpect(status().isForbidden());
        }
    }

    // A-5
    @Test
    void peopleOutsideTheProjectDoNotSeeTheTask() throws Exception {
        attach(hoa, uploaded(hoa, "a.png", "image/png", 1000));

        send(get(attachments()), binh, null).andExpect(status().isNotFound());
        attach(binh, uploaded(binh, "b.png", "image/png", 1000)).andExpect(status().isNotFound());
    }

    // A-6
    @Test
    void aTaskHoldsAtMostTenFiles() throws Exception {
        for (int i = 0; i < 10; i++) {
            attach(hoa, uploaded(hoa, "f" + i + ".txt", "text/plain", 10)).andExpect(status().isCreated());
        }
        attach(hoa, uploaded(hoa, "f10.txt", "text/plain", 10)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TASK_ATTACHMENT_LIMIT"));
    }

    // A-7
    @Test
    void uploadUrlsRejectLargeFilesAndUnknownTypes() throws Exception {
        String body = "{\"purpose\": \"TASK_ATTACHMENT\", \"fileName\": \"%s\", \"contentType\": \"%s\", \"sizeBytes\": %d}";
        send(post("/api/files/upload-url"), hoa, body.formatted("lon.pdf", "application/pdf", 11L * 1024 * 1024))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
        send(post("/api/files/upload-url"), hoa, body.formatted("cai-dat.exe", "application/x-msdownload", 1000))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));
    }

    // A-8
    @Test
    void onlyFinishedTaskFilesUploadedByTheCallerCanBeAttached() throws Exception {
        UUID pending = insertFile(hoa, "TASK_ATTACHMENT", "PENDING", "a.png", "image/png", 1000);
        UUID leave = insertFile(hoa, "LEAVE_ATTACHMENT", "ACTIVE", "giay-kham.pdf", "application/pdf", 1000);
        UUID minhFile = uploaded(minh, "spec.pdf", "application/pdf", 1000);

        for (UUID file : new UUID[] {pending, leave, minhFile, UUID.randomUUID()}) {
            attach(hoa, file).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("TASK_ATTACHMENT_INVALID"));
        }
        send(get(attachments()), hoa, null).andExpect(jsonPath("$.data.items", hasSize(0)));
    }

    // A-9
    @Test
    void aFileIsAttachedOnlyOnce() throws Exception {
        UUID file = uploaded(hoa, "a.png", "image/png", 1000);
        attach(hoa, file).andExpect(status().isCreated());

        attach(hoa, file).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TASK_ATTACHMENT_DUPLICATE"));
    }

    // A-10
    @Test
    void aClosedProjectKeepsFilesReadOnly() throws Exception {
        String attachment = read(attach(hoa, uploaded(hoa, "a.png", "image/png", 1000)), "$.data.id");
        entityManager.flush();
        jdbc.update("update projects set status = 'CLOSED', closed_on = ? where id = ?", today, project);
        // Cùng một transaction với test: bỏ bản Project đã nạp để API đọc lại trạng thái đóng.
        entityManager.clear();

        send(get(attachments()), minh, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canManage").value(false))
                .andExpect(jsonPath("$.data.items", hasSize(1)));
        attach(minh, uploaded(minh, "b.png", "image/png", 1000)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        send(delete(attachments() + "/" + attachment), minh, null).andExpect(status().isConflict());
    }

    // A-11
    @Test
    void whenStorageIsDownTheListStillOpensWithoutLinks() throws Exception {
        attach(hoa, uploaded(hoa, "a.png", "image/png", 1000)).andExpect(status().isCreated());
        when(storage.presignDownload(anyString(), any(), any()))
                .thenThrow(new BusinessException(ErrorCode.STORAGE_UNAVAILABLE));
        when(storage.presignUpload(anyString(), anyString(), anyLong(), any()))
                .thenThrow(new BusinessException(ErrorCode.STORAGE_UNAVAILABLE));

        send(get(attachments()), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].url").value(nullValue()));
        send(post("/api/files/upload-url"), hoa, """
                {"purpose": "TASK_ATTACHMENT", "fileName": "b.png", "contentType": "image/png", "sizeBytes": 1000}
                """).andExpect(status().isServiceUnavailable());
    }

    // A-12
    @Test
    void linksKeepTheOriginalNameAndOpenImagesInline() throws Exception {
        UUID sheet = uploaded(hoa, "báo cáo.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", 1000);
        UUID image = uploaded(hoa, "anh.png", "image/png", 1000);
        attach(hoa, sheet).andExpect(status().isCreated());
        attach(hoa, image).andExpect(status().isCreated());

        verify(storage).presignDownload(eq(objectKey(sheet)), any(),
                eq("attachment; filename=\"b_o c_o.xlsx\"; filename*=UTF-8''b%C3%A1o%20c%C3%A1o.xlsx"));
        verify(storage).presignDownload(eq(objectKey(image)), any(),
                eq("inline; filename=\"anh.png\"; filename*=UTF-8''anh.png"));
    }

    // ===== Hỗ trợ

    private String attachments() {
        return "/api/tasks/" + task + "/attachments";
    }

    private ResultActions attach(Actor actor, UUID fileId) throws Exception {
        return send(post(attachments()), actor, "{\"fileId\": \"%s\"}".formatted(fileId));
    }

    // File đã tải xong qua /api/files (chỉ metadata; object nằm trên kho giả lập).
    private UUID uploaded(Actor owner, String name, String contentType, long size) {
        return insertFile(owner, "TASK_ATTACHMENT", "ACTIVE", name, contentType, size);
    }

    private UUID insertFile(Actor owner, String purpose, String status, String name, String contentType, long size) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into stored_files (id, purpose, object_key, original_name, content_type, size_bytes, status,
                                          owner_user_id, uploaded_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, now())
                """, id, purpose, "project/attachments/test/" + id, name, contentType, size, status, owner.userId());
        return id;
    }

    private String objectKey(UUID fileId) {
        return jdbc.queryForObject("select object_key from stored_files where id = ?", String.class, fileId);
    }

    private String key() {
        return jdbc.queryForObject("select task_key from work_items where id = ?::uuid", String.class, task);
    }

    private void member(UUID employee) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(project);
        row.setEmployeeId(employee);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(20);
        row.setFromDate(today.minusDays(30));
        memberRepository.saveAndFlush(row);
    }

    private Actor actor(String email, String role, UUID employeeId) {
        User user = employeeFactory.link(users.create(email, UserStatus.ACTIVE, role),
                employeeRepository.findById(employeeId).orElseThrow());
        return new Actor(user.getId(), tokens.bearer(user));
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Actor actor, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, actor.token());
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
