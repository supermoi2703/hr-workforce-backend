package com.hrmworkforce.backend.modules.notification.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.notification.dto.NotificationDtos.NotificationResponse;
import com.hrmworkforce.backend.modules.notification.entity.Notification;
import com.hrmworkforce.backend.modules.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/** Thông báo của người đang đăng nhập: xem, đếm chưa đọc, đánh dấu đã đọc. Không ai xem được thông báo của người khác. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationQueryService {

    private static final TypeReference<Map<String, Object>> PARAMS = new TypeReference<>() {
    };
    /** Luôn mới nhất trước, bỏ qua sort client gửi (chỉ có một cách sắp hợp lý, và khớp index). */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final NotificationRepository repository;
    private final CurrentUserProvider currentUser;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public Page<NotificationResponse> mine(boolean unreadOnly, Pageable pageable) {
        UUID me = currentUser.userId();
        Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        Page<Notification> result = unreadOnly
                ? repository.findByRecipientUserIdAndReadAtIsNull(me, page)
                : repository.findByRecipientUserId(me, page);
        return result.map(this::toResponse);
    }

    public long unreadCount() {
        return repository.countByRecipientUserIdAndReadAtIsNull(currentUser.userId());
    }

    /** Đọc rồi bấm lại vẫn 204. @throws BusinessException RESOURCE_NOT_FOUND nếu không phải thông báo của mình */
    @Transactional
    public void markRead(UUID id) {
        UUID me = currentUser.userId();
        if (repository.markRead(id, me, clock.instant()) == 0 && !repository.existsByIdAndRecipientUserId(id, me)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Notification not found");
        }
    }

    @Transactional
    public int markAllRead() {
        return repository.markAllRead(currentUser.userId(), clock.instant());
    }

    /** Số chưa đọc của một người (đẩy realtime, không có người đăng nhập). */
    public long unreadCountOf(UUID userId) {
        return repository.countByRecipientUserIdAndReadAtIsNull(userId);
    }

    private NotificationResponse toResponse(Notification n) {
        Map<String, Object> params = jsonMapper.readValue(n.getParams(), PARAMS);
        return new NotificationResponse(n.getId(), n.getType(), params, n.getLink(), n.getReadAt(), n.getCreatedAt());
    }
}
