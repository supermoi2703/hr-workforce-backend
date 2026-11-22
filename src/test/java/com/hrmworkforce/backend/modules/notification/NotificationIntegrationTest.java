package com.hrmworkforce.backend.modules.notification;

import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementAudience;
import com.hrmworkforce.backend.modules.announcement.event.AnnouncementPublishedEvent;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ReassignReason;
import com.hrmworkforce.backend.modules.approval.event.ApprovalCompletedEvent;
import com.hrmworkforce.backend.modules.approval.event.ApprovalReassignedEvent;
import com.hrmworkforce.backend.modules.approval.event.ApprovalStepStartedEvent;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.job.NotificationCleanupJob;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.event.AllocationChangedEvent;
import com.hrmworkforce.backend.modules.project.event.ProjectManagerChangedEvent;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillConfirmedEvent;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillDeclaredEvent;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Event của module khác → thông báo; API chuông; chống trùng; dọn.
 * KHÔNG @Transactional: listener chạy AFTER_COMMIT nên phải commit thật → dọn thủ công (email "ntf.*@test.com").
 */
class NotificationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private NotificationService notificationService;
    @Autowired
    private NotificationCleanupJob cleanupJob;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private OrgQueryService orgQueryService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID office = UUID.randomUUID();
    private final UUID department = UUID.randomUUID();
    private final UUID team = UUID.randomUUID();
    private TransactionTemplate tx;
    private User an;
    private User binh;
    private User lan;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        cleanUp();
        tx.executeWithoutResult(status -> {
            // Trưởng team phải thuộc chính team đó mới được tính là quản lý (ManagerResolver)
            people.department(department, "Ntf department", null, false);
            people.team(team, "Ntf team", department, null);
            binh = people.member("ntf.binh@test.com", RoleCodes.MANAGER, department, team, office);
            people.team(team, "Ntf team", department, binh);
            an = people.member("ntf.an@test.com", RoleCodes.EMPLOYEE, department, team, office);
            lan = people.person("ntf.lan@test.com", RoleCodes.EMPLOYEE, office);
        });
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    // ===== Bộ máy duyệt =====

    @Test
    void stepStartedNotifiesApproversWithLinkToRequest() {
        UUID requestId = UUID.randomUUID();
        publish(new ApprovalStepStartedEvent(requestId, ApprovalType.LEAVE, UUID.randomUUID(), "Nghỉ phép 20/11", 1,
                List.of(binh.getId(), lan.getId())));

        assertThat(types(binh)).containsExactly("APPROVAL_PENDING");
        assertThat(types(lan)).containsExactly("APPROVAL_PENDING");
        Map<String, Object> row = jdbc.queryForMap(
                "select link, params->>'title' title, params->>'approvalType' approval_type from notifications"
                        + " where recipient_user_id = ?", binh.getId());
        assertThat(row).containsEntry("link", "/approvals/" + requestId)
                .containsEntry("title", "Nghỉ phép 20/11")
                .containsEntry("approval_type", "LEAVE");
    }

    @Test
    void completedNotifiesRequesterAndWatchersButNotTheDecider() {
        UUID decider = UUID.randomUUID(); // người duyệt cuối, không nằm trong danh sách
        publish(new ApprovalCompletedEvent(UUID.randomUUID(), ApprovalType.ALLOCATION, UUID.randomUUID(), "Phân bổ",
                ApprovalStatus.APPROVED, lan.getId(), List.of(an.getId(), binh.getId()), decider, null));

        assertThat(types(lan)).containsExactly("APPROVAL_COMPLETED");
        assertThat(types(an)).containsExactly("APPROVAL_COMPLETED");
        assertThat(types(binh)).containsExactly("APPROVAL_COMPLETED");
        assertThat(jdbc.queryForObject("select params->>'status' from notifications where recipient_user_id = ?",
                String.class, lan.getId())).isEqualTo("APPROVED");
    }

    @Test
    void rejectionCarriesTheReasonAndSkipsTheWatcherWhoRejected() {
        publish(new ApprovalCompletedEvent(UUID.randomUUID(), ApprovalType.ALLOCATION, UUID.randomUUID(), "Phân bổ",
                ApprovalStatus.REJECTED, lan.getId(), List.of(an.getId(), binh.getId()), binh.getId(),
                "Đang thiếu người ở dự án khác"));

        assertThat(types(binh)).isEmpty();
        assertThat(jdbc.queryForObject("select params->>'comment' from notifications where recipient_user_id = ?",
                String.class, lan.getId())).isEqualTo("Đang thiếu người ở dự án khác");
    }

    @Test
    void withdrawnByTheRequesterDoesNotNotifyThem() {
        publish(new ApprovalCompletedEvent(UUID.randomUUID(), ApprovalType.ALLOCATION, UUID.randomUUID(), "Phân bổ",
                ApprovalStatus.WITHDRAWN, lan.getId(), List.of(an.getId()), lan.getId(), null));

        assertThat(types(lan)).isEmpty();
        assertThat(types(an)).containsExactly("APPROVAL_COMPLETED");
    }

    @Test
    void withdrawnByAModuleOnSomeoneElsesActionStillNotifiesTheRequester() {
        // vd đổi PM: module rút mọi đề xuất đang chờ, người thao tác là HR (binh), không phải người tạo (lan)
        publish(new ApprovalCompletedEvent(UUID.randomUUID(), ApprovalType.ALLOCATION, UUID.randomUUID(), "Phân bổ",
                ApprovalStatus.WITHDRAWN, lan.getId(), List.of(), binh.getId(), "Project manager changed"));

        assertThat(types(lan)).containsExactly("APPROVAL_COMPLETED");
    }

    @Test
    void reassignedNotifiesOnlyTheNewApprovers() {
        publish(new ApprovalReassignedEvent(UUID.randomUUID(), ApprovalType.LEAVE, UUID.randomUUID(), "Nghỉ", 1,
                ReassignReason.ACCOUNT_REVOKED, List.of(lan.getId())));

        assertThat(types(lan)).containsExactly("APPROVAL_REASSIGNED");
        assertThat(types(binh)).isEmpty();
    }

    @Test
    void rolledBackBusinessTransactionSendsNothing() {
        tx.executeWithoutResult(status -> {
            events.publishEvent(new ApprovalStepStartedEvent(UUID.randomUUID(), ApprovalType.LEAVE,
                    UUID.randomUUID(), "Nghỉ", 1, List.of(binh.getId())));
            status.setRollbackOnly();
        });

        assertThat(types(binh)).isEmpty();
    }

    // ===== Kỹ năng, dự án =====

    @Test
    void declaredSkillNotifiesTheDirectManager() {
        publish(new EmployeeSkillDeclaredEvent(an.getEmployeeId(), UUID.randomUUID(), "JAVA", 3));

        assertThat(types(binh)).containsExactly("SKILL_DECLARED");
        assertThat(jdbc.queryForObject("select params->>'employeeName' from notifications where recipient_user_id = ?",
                String.class, binh.getId())).isEqualTo("Test ntf.an@test.com");
        assertThat(types(an)).isEmpty();
    }

    @Test
    void declaredSkillWithManagerDoesNotNotifyHr() {
        User ha = tx.execute(status -> people.person("ntf.ha@test.com", RoleCodes.HR, office));
        publish(new EmployeeSkillDeclaredEvent(an.getEmployeeId(), UUID.randomUUID(), "JAVA", 3));

        assertThat(types(binh)).containsExactly("SKILL_DECLARED");
        assertThat(types(ha)).isEmpty();
    }

    @Test
    void declaredSkillWithoutManagerNotifiesOfficeHr() {
        assertThat(orgQueryService.managerOf(lan.getEmployeeId())).isEmpty(); // Lan không có quản lý trên sơ đồ
        User ha = tx.execute(status -> people.person("ntf.ha@test.com", RoleCodes.HR, office));
        User companyHr = tx.execute(status -> users.createCompanyHr("ntf.hrc@test.com"));

        publish(new EmployeeSkillDeclaredEvent(lan.getEmployeeId(), UUID.randomUUID(), "SQL", 2));

        assertThat(types(ha)).containsExactly("SKILL_DECLARED");
        assertThat(jdbc.queryForObject("select link from notifications where recipient_user_id = ?", String.class,
                ha.getId())).isEqualTo("/skills?tab=pending");
        assertThat(types(companyHr)).isEmpty(); // văn phòng đã có HR: không đẩy lên HR toàn công ty
        assertThat(types(binh)).isEmpty();
    }

    @Test
    void declaredSkillWithoutManagerOrOfficeHrFallsBackToCompanyHr() {
        User companyHr = tx.execute(status -> users.createCompanyHr("ntf.hrc@test.com"));

        publish(new EmployeeSkillDeclaredEvent(lan.getEmployeeId(), UUID.randomUUID(), "SQL", 2));

        assertThat(types(companyHr)).containsExactly("SKILL_DECLARED");
    }

    @Test
    void officeHrDeclaringOwnSkillIsNotNotified() {
        User ha = tx.execute(status -> people.person("ntf.ha@test.com", RoleCodes.HR, office));
        User hien = tx.execute(status -> people.person("ntf.hien@test.com", RoleCodes.HR, office));
        assertThat(orgQueryService.managerOf(ha.getEmployeeId())).isEmpty();

        publish(new EmployeeSkillDeclaredEvent(ha.getEmployeeId(), UUID.randomUUID(), "EXCEL", 3));

        assertThat(types(ha)).isEmpty();
        assertThat(types(hien)).containsExactly("SKILL_DECLARED");
    }

    @Test
    void confirmedSkillNotifiesTheEmployeeWithNote() {
        publish(new EmployeeSkillConfirmedEvent(an.getEmployeeId(), UUID.randomUUID(), "JAVA", 4, 3,
                binh.getEmployeeId(), "Chưa dẫn dự án nào"));

        assertThat(types(an)).containsExactly("SKILL_CONFIRMED");
        assertThat(jdbc.queryForObject("select params->>'note' from notifications where recipient_user_id = ?",
                String.class, an.getId())).isEqualTo("Chưa dẫn dự án nào");
    }

    @Test
    void endedAllocationNotifiesThePersonButStartedOneDoesNot() {
        publish(new AllocationChangedEvent(UUID.randomUUID(), "DEMO", an.getEmployeeId(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31), false));
        assertThat(types(an)).isEmpty(); // đã có APPROVAL_COMPLETED từ bộ máy duyệt

        publish(new AllocationChangedEvent(UUID.randomUUID(), "DEMO", an.getEmployeeId(), LocalDate.of(2026, 12, 16),
                null, true));
        assertThat(types(an)).containsExactly("ALLOCATION_ENDED");
        assertThat(jdbc.queryForMap("select link, params->>'lastDay' last_day from notifications"
                + " where recipient_user_id = ?", an.getId()))
                .containsEntry("link", "/projects/DEMO?tab=members")
                .containsEntry("last_day", "2026-12-15");
    }

    @Test
    void managerChangeNotifiesNewAndPreviousPm() {
        publish(new ProjectManagerChangedEvent(UUID.randomUUID(), "DEMO", binh.getEmployeeId(), lan.getEmployeeId(),
                LocalDate.of(2026, 12, 1)));

        assertThat(types(lan)).containsExactly("PROJECT_MANAGER_ASSIGNED");
        assertThat(types(binh)).containsExactly("PROJECT_MANAGER_REMOVED");
    }

    // ===== Bảng tin =====

    @Test
    void officeAnnouncementNotifiesTheOfficeButNotThePublisher() {
        User elsewhere = tx.execute(status -> people.person("ntf.khac@test.com", RoleCodes.EMPLOYEE,
                UUID.randomUUID()));
        UUID announcementId = UUID.randomUUID();
        publish(announcement(announcementId, AnnouncementAudience.OFFICE, office, null, binh.getId()));

        assertThat(types(an)).containsExactly("ANNOUNCEMENT_PUBLISHED");
        assertThat(types(lan)).containsExactly("ANNOUNCEMENT_PUBLISHED");
        assertThat(types(binh)).isEmpty(); // người đăng
        assertThat(types(elsewhere)).isEmpty(); // văn phòng khác
        Map<String, Object> row = jdbc.queryForMap("select link, params->>'title' title,"
                + " params->>'announcementId' announcement_id from notifications where recipient_user_id = ?",
                an.getId());
        assertThat(row).containsEntry("link", "/announcements/" + announcementId)
                .containsEntry("title", "Ntf lịch nghỉ Tết")
                .containsEntry("announcement_id", announcementId.toString());
    }

    @Test
    void departmentAnnouncementNotifiesOnlyTheDepartment() {
        publish(announcement(UUID.randomUUID(), AnnouncementAudience.DEPARTMENT, null, department, UUID.randomUUID()));

        assertThat(types(an)).containsExactly("ANNOUNCEMENT_PUBLISHED");
        assertThat(types(binh)).containsExactly("ANNOUNCEMENT_PUBLISHED");
        assertThat(types(lan)).isEmpty(); // cùng văn phòng, không thuộc phòng ban
    }

    @Test
    void companyAnnouncementNotifiesEveryActiveAccount() {
        jdbc.update("update users set status = 'LOCKED' where id = ?", lan.getId());
        publish(announcement(UUID.randomUUID(), AnnouncementAudience.COMPANY, null, null, UUID.randomUUID()));

        assertThat(types(an)).containsExactly("ANNOUNCEMENT_PUBLISHED");
        assertThat(types(binh)).containsExactly("ANNOUNCEMENT_PUBLISHED");
        assertThat(types(lan)).isEmpty(); // tài khoản bị khóa
    }

    @Test
    void rolledBackPublishSendsNoAnnouncementNotification() {
        tx.executeWithoutResult(status -> {
            events.publishEvent(announcement(UUID.randomUUID(), AnnouncementAudience.OFFICE, office, null,
                    UUID.randomUUID()));
            status.setRollbackOnly();
        });

        assertThat(types(an)).isEmpty();
    }

    // ===== Service =====

    @Test
    void dedupKeySendsOncePerRecipient() {
        int first = notificationService.notifyUsers(NotificationType.CONTRACT_EXPIRING, List.of(binh.getId()),
                NotificationParams.of("contractId", "c1"), "/contracts", "CONTRACT_EXPIRING:c1");
        int second = notificationService.notifyUsers(NotificationType.CONTRACT_EXPIRING,
                List.of(binh.getId(), lan.getId()), NotificationParams.of("contractId", "c1"), "/contracts",
                "CONTRACT_EXPIRING:c1");

        assertThat(first).isEqualTo(1);
        assertThat(second).isEqualTo(1); // chỉ Lan mới
        assertThat(types(binh)).hasSize(1);
        assertThat(types(lan)).hasSize(1);
    }

    @Test
    void cleanupDeletesOnlyOldReadNotifications() {
        notify(binh, 3);
        jdbc.update("""
                update notifications set read_at = now() - interval '100 days' where id = (
                    select id from notifications where recipient_user_id = ? order by id limit 1)
                """, binh.getId());
        jdbc.update("""
                update notifications set created_at = now() - interval '200 days' where id = (
                    select id from notifications where recipient_user_id = ? and read_at is null order by id limit 1)
                """, binh.getId());

        cleanupJob.cleanup();

        assertThat(types(binh)).hasSize(2); // đã đọc lâu → xóa; chưa đọc dù cũ → giữ
    }

    // ===== API =====

    @Test
    void apiListsCountsAndMarksOnlyMyNotifications() throws Exception {
        notify(binh, 3);
        notify(lan, 1);
        String binhToken = tokens.bearer(binh);

        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", binhToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(3));
        mockMvc.perform(get("/api/notifications").param("size", "2").header("Authorization", binhToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].type").value("APPROVAL_PENDING"))
                .andExpect(jsonPath("$.data.content[0].params.title").value("Đơn 2"))
                .andExpect(jsonPath("$.data.content[0].readAt").doesNotExist());

        UUID mine = idOf(binh);
        mockMvc.perform(post("/api/notifications/{id}/read", mine).header("Authorization", binhToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/notifications/{id}/read", mine).header("Authorization", binhToken))
                .andExpect(status().isNoContent()); // bấm lại vẫn được
        mockMvc.perform(get("/api/notifications").param("unreadOnly", "true").header("Authorization", binhToken))
                .andExpect(jsonPath("$.data.totalElements").value(2));

        // Không đọc / đánh dấu được thông báo của người khác
        mockMvc.perform(post("/api/notifications/{id}/read", idOf(lan)).header("Authorization", binhToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/notifications/read-all").header("Authorization", binhToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", binhToken))
                .andExpect(jsonPath("$.data.count").value(0));
        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", tokens.bearer(lan)))
                .andExpect(jsonPath("$.data.count").value(1));
    }

    @Test
    void apiRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/notifications/unread-count")).andExpect(status().isUnauthorized());
    }

    // ===== Hỗ trợ =====

    private void publish(Object event) {
        tx.executeWithoutResult(status -> events.publishEvent(event));
    }

    private static AnnouncementPublishedEvent announcement(UUID id, AnnouncementAudience audience, UUID officeId,
                                                           UUID departmentId, UUID publishedBy) {
        return new AnnouncementPublishedEvent(id, "Ntf lịch nghỉ Tết", audience, officeId, departmentId, publishedBy);
    }

    private void notify(User user, int count) {
        for (int i = 0; i < count; i++) {
            notificationService.notifyUsers(NotificationType.APPROVAL_PENDING, List.of(user.getId()),
                    NotificationParams.of("title", "Đơn " + i), "/approvals/x");
        }
    }

    private List<String> types(User user) {
        return jdbc.queryForList("select type from notifications where recipient_user_id = ? order by id",
                String.class, user.getId());
    }

    private UUID idOf(User user) {
        return jdbc.queryForObject("select id from notifications where recipient_user_id = ? order by id limit 1",
                UUID.class, user.getId());
    }

    private void cleanUp() {
        // Bài toàn công ty báo cả người của test khác: xóa theo tiêu đề của lớp này
        jdbc.update("delete from notifications where type = 'ANNOUNCEMENT_PUBLISHED'"
                + " and params->>'title' = 'Ntf lịch nghỉ Tết'");
        jdbc.update("delete from notifications where recipient_user_id in"
                + " (select id from users where email like 'ntf.%@test.com')");
        // teams.lead_employee_id ↔ employees.team_id trỏ vào nhau: gỡ liên kết trước khi xóa
        jdbc.update("update employees set team_id = null where work_email like 'ntf.%@test.com'");
        jdbc.update("delete from teams where name = 'Ntf team'");
        jdbc.update("delete from users where email like 'ntf.%@test.com'");
        jdbc.update("delete from employees where work_email like 'ntf.%@test.com'");
        jdbc.update("delete from departments where name = 'Ntf department'");
    }
}
