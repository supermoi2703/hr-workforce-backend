package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.CreatedDeviceResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.DeviceResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.OfficeOption;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.PairResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.PairingResponse;
import com.hrmworkforce.backend.modules.attendance.entity.KioskDevice;
import com.hrmworkforce.backend.modules.attendance.entity.KioskDevice.Status;
import com.hrmworkforce.backend.modules.attendance.repository.KioskDeviceRepository;
import com.hrmworkforce.backend.modules.attendance.security.KioskDevicePrincipal;
import com.hrmworkforce.backend.modules.auth.security.OtpProperties;
import com.hrmworkforce.backend.modules.organization.service.OfficeAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class KioskDeviceService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 8;
    private static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    private static final int PAIR_LIMIT = 10;
    private static final Duration PAIR_WINDOW = Duration.ofMinutes(1);
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final KioskDeviceRepository devices;
    private final KioskOfficeScope scope;
    private final OfficeAdminService offices;
    private final OtpProperties otpProperties;
    private final RedisRateLimiter rateLimiter;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<OfficeOption> listOffices() {
        Optional<UUID> restriction = scope.officeRestriction();
        return offices.list(false).stream()
                .filter(office -> restriction.isEmpty() || restriction.get().equals(office.id()))
                .map(office -> new OfficeOption(office.id(), office.name(), office.code(), office.address()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> list(UUID officeId) {
        Optional<UUID> restriction = scope.officeRestriction();
        if (officeId != null && restriction.filter(office -> !office.equals(officeId)).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        UUID selected = officeId == null ? restriction.orElse(null) : officeId;
        List<KioskDevice> found = selected == null ? devices.findAllByDeletedAtIsNullOrderByNameAscIdAsc()
                : devices.findByOfficeIdAndDeletedAtIsNullOrderByNameAscIdAsc(selected);
        return found.stream().map(DeviceResponse::of).toList();
    }

    @Transactional
    public CreatedDeviceResponse create(UUID officeId, String name) {
        scope.requireActiveOffice(officeId);
        KioskDevice device = new KioskDevice();
        device.setOfficeId(officeId);
        device.setName(name.strip());
        PairingResponse pairing = preparePairing(device);
        return new CreatedDeviceResponse(DeviceResponse.of(devices.save(device)), pairing.pairingCode(),
                pairing.expiresAt());
    }

    @Transactional
    public PairingResponse reissue(UUID id) {
        KioskDevice device = manageLockedDevice(id);
        return preparePairing(device);
    }

    @Transactional
    public void revoke(UUID id) {
        KioskDevice device = manageLockedDevice(id);
        device.setStatus(Status.REVOKED);
        device.setPairingCodeHash(null);
        device.setPairingCodeExpiresAt(null);
        device.setTokenHash(null);
    }

    @Transactional
    public DeviceResponse rename(UUID id, String name) {
        KioskDevice device = manageLockedDevice(id);
        device.setName(name.strip());
        return DeviceResponse.of(device);
    }

    // Chỉ thiết bị đã thu hồi mới xóa được; dòng được ẩn, không xóa vì lượt chấm công cũ còn tham chiếu.
    @Transactional
    public void delete(UUID id) {
        KioskDevice device = manageLockedDevice(id);
        if (device.getStatus() != Status.REVOKED) {
            throw new BusinessException(ErrorCode.KIOSK_DEVICE_NOT_REVOKED);
        }
        device.setDeletedAt(clock.instant());
    }

    @Transactional
    public PairResponse pair(String rawCode, String clientIp) {
        String bucket = "ratelimit:kiosk-pair:" + ClientIpResolver.rateLimitBucket(clientIp);
        if (!rateLimiter.tryAcquire(bucket, PAIR_LIMIT, PAIR_WINDOW)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }

        String code = rawCode == null ? "" : rawCode.strip().toUpperCase(Locale.ROOT);
        if (code.length() != CODE_LENGTH || !code.chars().allMatch(ch -> CODE_ALPHABET.indexOf(ch) >= 0)) {
            throw invalidCode();
        }
        KioskDevice device = devices.findByPairingCodeHash(hashCode(code))
                .filter(found -> found.getPairingCodeExpiresAt().isAfter(clock.instant()))
                .orElseThrow(KioskDeviceService::invalidCode);
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        device.setStatus(Status.ACTIVE);
        device.setPairingCodeHash(null);
        device.setPairingCodeExpiresAt(null);
        device.setTokenHash(hashToken(token));
        return new PairResponse(token);
    }

    @Transactional(readOnly = true)
    public Optional<KioskDevicePrincipal> authenticate(String token) {
        if (token == null || !TOKEN_PATTERN.matcher(token).matches()) {
            return Optional.empty();
        }
        return devices.findByTokenHash(hashToken(token))
                .map(device -> new KioskDevicePrincipal(device.getId(), device.getOfficeId(), device.getVersion()));
    }

    // Khóa đến lúc ghi chấm công xong để thao tác thu hồi và ghi lần chấm có thứ tự rõ ràng.
    void requireActiveForPunch(KioskDevicePrincipal device) {
        devices.findForUpdate(device.deviceId())
                .filter(stored -> stored.getStatus() == Status.ACTIVE && stored.getVersion() == device.version())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private KioskDevice manageLockedDevice(UUID id) {
        KioskDevice device = devices.findForUpdate(id)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        scope.require(device.getOfficeId());
        return device;
    }

    private PairingResponse preparePairing(KioskDevice device) {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        String rawCode = code.toString();
        Instant expiresAt = clock.instant().plus(CODE_LIFETIME);
        device.setStatus(Status.UNPAIRED);
        device.setTokenHash(null);
        device.setPairingCodeHash(hashCode(rawCode));
        device.setPairingCodeExpiresAt(expiresAt);
        return new PairingResponse(rawCode, expiresAt);
    }

    private String hashCode(String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(otpProperties.hmacKey());
            mac.update("kiosk-pairing-code:".getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(code.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot hash a kiosk pairing code", ex);
        }
    }

    private static String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot hash a kiosk token", ex);
        }
    }

    private static BusinessException invalidCode() {
        return new BusinessException(ErrorCode.KIOSK_PAIRING_CODE_INVALID);
    }
}
