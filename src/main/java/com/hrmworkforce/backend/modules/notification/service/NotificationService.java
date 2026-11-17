package com.hrmworkforce.backend.modules.notification.service;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.event.NotificationsCreatedEvent;
import com.hrmworkforce.backend.modules.notification.repository.NotificationRepository;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Service public để mọi module gửi thông báo trong ứng dụng (1.7). Gọi trong transaction của module gốc thì thông báo
 * lưu / quay lại cùng nghiệp vụ; tín hiệu realtime chỉ đẩy sau commit.
 *
 * <p>Người gọi chỉ truyền loại, tham số và đường dẫn; câu chữ do frontend dịch ({@code Notifications.types.<TYPE>}).
 * Thêm loại mới: thêm vào {@link NotificationType} và câu dịch ở frontend (README module mục 5).
 *
 * <p>Không có {@code dedupKey} thì ghi mọi người nhận bằng một lô JDBC (bài bảng tin toàn công ty, phát hành phiếu
 * lương: khoảng 1.000 dòng); có {@code dedupKey} thì ghi từng dòng để biết dòng nào bị bỏ vì trùng.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final String INSERT_SQL = """
            INSERT INTO notifications (recipient_user_id, type, params, link, created_at)
            VALUES (?, ?, CAST(? AS jsonb), ?, ?)
            """;
    private static final int BATCH_SIZE = 500;

    private final NotificationRepository repository;
    private final JdbcTemplate jdbcTemplate;
    private final UserDirectoryService userDirectory;
    private final ApplicationEventPublisher eventPublisher;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /** Gửi cho các tài khoản (user id). Bỏ null, bỏ trùng; danh sách rỗng thì không làm gì. */
    @Transactional
    public int notifyUsers(NotificationType type, Collection<UUID> userIds, Map<String, ?> params, String link) {
        return notifyUsers(type, userIds, params, link, null);
    }

    /**
     * Như {@link #notifyUsers(NotificationType, Collection, Map, String)}, nhưng mỗi người chỉ nhận một lần cho mỗi
     * {@code dedupKey} (job nhắc theo lịch chạy lại không gửi trùng).
     *
     * @return số thông báo thực sự được thêm
     */
    @Transactional
    public int notifyUsers(NotificationType type, Collection<UUID> userIds, Map<String, ?> params, String link,
                           String dedupKey) {
        Objects.requireNonNull(type, "type");
        Set<UUID> recipients = new LinkedHashSet<>();
        if (userIds != null) {
            userIds.stream().filter(Objects::nonNull).forEach(recipients::add);
        }
        if (recipients.isEmpty()) {
            return 0;
        }
        String json = jsonMapper.writeValueAsString(params == null ? Map.of() : params);
        Instant now = clock.instant();
        Set<UUID> notified = new LinkedHashSet<>();
        if (dedupKey == null) {
            insertBatch(List.copyOf(recipients), type, json, link, now);
            notified.addAll(recipients);
        } else {
            for (UUID recipient : recipients) {
                if (repository.insertIgnoringDuplicate(recipient, type.name(), json, link, dedupKey, now) > 0) {
                    notified.add(recipient);
                }
            }
        }
        if (!notified.isEmpty()) {
            eventPublisher.publishEvent(new NotificationsCreatedEvent(Set.copyOf(notified)));
        }
        return notified.size();
    }

    private void insertBatch(List<UUID> recipients, NotificationType type, String json, String link, Instant now) {
        Timestamp createdAt = Timestamp.from(now);
        jdbcTemplate.batchUpdate(INSERT_SQL, recipients, BATCH_SIZE, (ps, recipient) -> {
            ps.setObject(1, recipient);
            ps.setString(2, type.name());
            ps.setString(3, json);
            ps.setString(4, link);
            ps.setTimestamp(5, createdAt);
        });
    }

    /** Gửi cho các nhân viên (employee id): chỉ ai có tài khoản đang hoạt động mới nhận. */
    @Transactional
    public int notifyEmployees(NotificationType type, Collection<UUID> employeeIds, Map<String, ?> params,
                               String link) {
        return notifyEmployees(type, employeeIds, params, link, null);
    }

    /** Như {@link #notifyEmployees(NotificationType, Collection, Map, String)}, có khóa chống trùng. */
    @Transactional
    public int notifyEmployees(NotificationType type, Collection<UUID> employeeIds, Map<String, ?> params, String link,
                               String dedupKey) {
        if (employeeIds == null || employeeIds.isEmpty()) {
            return 0;
        }
        Set<UUID> ids = new LinkedHashSet<>();
        employeeIds.stream().filter(Objects::nonNull).forEach(ids::add);
        if (ids.isEmpty()) {
            return 0;
        }
        return notifyUsers(type, userDirectory.activeAccountsOfEmployees(ids).stream().map(ActiveAccount::userId)
                .toList(), params, link, dedupKey);
    }
}
