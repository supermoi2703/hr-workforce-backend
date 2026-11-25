package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.modules.attendance.security.KioskDevicePrincipal;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/*
 Lần quét khớp vừa đang chờ người chấm bấm "Đúng là tôi" / "Không phải tôi" trên kiosk.
 Giữ trong RAM, hết hạn sau TTL (ảnh chưa được lưu cho tới khi xác nhận). Chạy nhiều instance thì chuyển sang Redis.
 */
@Component
public class PendingConfirmations {

    static final Duration TTL = Duration.ofSeconds(60);
    private static final int MAX_PENDING = 1000;

    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Clock clock;

    public PendingConfirmations(Clock clock) {
        this.clock = clock;
    }

    public record Pending(UUID id, UUID employeeId, double score, byte[] photoWebp, KioskDevicePrincipal device,
                          String clientIp, boolean outsideNetwork, Instant expiresAt) {
    }

    public Pending create(UUID employeeId, double score, byte[] photoWebp, KioskDevicePrincipal device, String clientIp,
                          boolean outsideNetwork) {
        Instant now = clock.instant();
        pending.values().removeIf(item -> !item.expiresAt().isAfter(now));
        if (pending.size() >= MAX_PENDING) {
            pending.clear();
        }
        Pending item = new Pending(UUID.randomUUID(), employeeId, score, photoWebp, device, clientIp, outsideNetwork,
                now.plus(TTL));
        pending.put(item.id(), item);
        return item;
    }

    // Chỉ phiên thiết bị tạo lần quét được phép lấy xác nhận. Xóa nguyên tử để không ghi hai lần.
    public Optional<Pending> take(UUID id, KioskDevicePrincipal device) {
        Pending item = pending.get(id);
        if (item == null || !item.device().equals(device) || !pending.remove(id, item)
                || !item.expiresAt().isAfter(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(item);
    }
}
