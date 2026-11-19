package com.hrmworkforce.backend.modules.policy.service;

import com.hrmworkforce.backend.modules.policy.entity.PolicyDefinition;
import com.hrmworkforce.backend.modules.policy.entity.PolicyValue;
import com.hrmworkforce.backend.modules.policy.enums.PolicyValueType;
import com.hrmworkforce.backend.modules.policy.event.PolicyChangedEvent;
import com.hrmworkforce.backend.modules.policy.repository.PolicyDefinitionRepository;
import com.hrmworkforce.backend.modules.policy.repository.PolicyValueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Đọc tham số chính sách — dùng ở mọi module. Không viết cứng quy tắc nghiệp vụ, đọc qua đây.
 * <p>
 * Thứ tự tìm giá trị cho (khóa, văn phòng, ngày):
 * <ol>
 *     <li>Giá trị của văn phòng có valid_from ≤ ngày, mới nhất (chỉ khi khóa cho phép ghi đè theo văn phòng);</li>
 *     <li>không có → giá trị toàn công ty có valid_from ≤ ngày, mới nhất;</li>
 *     <li>không có → {@link IllegalStateException} (lỗi cấu hình, không âm thầm trả mặc định).</li>
 * </ol>
 * Khóa không tồn tại hoặc gọi sai kiểu (vd getInt cho khóa BOOLEAN) cũng là {@link IllegalStateException}.
 * <p>
 * Cache toàn bộ hai bảng trong bộ nhớ (vài chục dòng); xóa khi có thay đổi (PolicyAdminService) và khi
 * transaction thay đổi kết thúc. Một instance; chạy nhiều instance cần broadcast evict (như RolePermissionService).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PolicySettings {

    private final PolicyDefinitionRepository definitionRepository;
    private final PolicyValueRepository valueRepository;
    private final Clock clock;
    private final AtomicReference<Map<String, CachedPolicy>> cache = new AtomicReference<>();

    // ===== Toàn công ty, hôm nay =====

    public int getInt(String key) {
        return getInt(key, null, today());
    }

    public BigDecimal getDecimal(String key) {
        return getDecimal(key, null, today());
    }

    public boolean getBoolean(String key) {
        return getBoolean(key, null, today());
    }

    public Duration getDuration(String key) {
        return getDuration(key, null, today());
    }

    public String getString(String key) {
        return getString(key, null, today());
    }

    public LocalTime getTime(String key) {
        return getTime(key, null, today());
    }

    // ===== Theo văn phòng (null = toàn công ty) và ngày =====

    public int getInt(String key, UUID officeId, LocalDate date) {
        return (Integer) resolve(key, PolicyValueType.INTEGER, officeId, date);
    }

    public BigDecimal getDecimal(String key, UUID officeId, LocalDate date) {
        return (BigDecimal) resolve(key, PolicyValueType.DECIMAL, officeId, date);
    }

    public boolean getBoolean(String key, UUID officeId, LocalDate date) {
        return (Boolean) resolve(key, PolicyValueType.BOOLEAN, officeId, date);
    }

    public Duration getDuration(String key, UUID officeId, LocalDate date) {
        return (Duration) resolve(key, PolicyValueType.DURATION, officeId, date);
    }

    /** Khóa TIME cũng đọc được bằng hàm này (trả "HH:mm"), để code đang đọc giờ dạng chuỗi không phải sửa. */
    public String getString(String key, UUID officeId, LocalDate date) {
        return find(key, Set.of(PolicyValueType.STRING, PolicyValueType.TIME), officeId, date).raw();
    }

    public LocalTime getTime(String key, UUID officeId, LocalDate date) {
        return (LocalTime) resolve(key, PolicyValueType.TIME, officeId, date);
    }

    /** Giá trị dạng chuỗi (để hiển thị), rỗng nếu chưa có giá trị hiệu lực. */
    public Optional<String> findRaw(String key, UUID officeId, LocalDate date) {
        CachedPolicy policy = snapshot().get(key);
        return policy == null ? Optional.empty() : policy.find(officeId, date).map(CachedValue::raw);
    }

    /**
     * Lần đổi giá trị gần nhất SAU ngày {@code date} cho văn phòng này (null = toàn công ty): ngày hiệu lực và giá
     * trị mới (dạng chuỗi). Rỗng nếu khóa không tồn tại hoặc không có thay đổi nào được lên lịch.
     * Chỉ tính thay đổi làm giá trị thật sự khác (một giá trị riêng của văn phòng đứng trước giá trị toàn công ty
     * mới thì giá trị toàn công ty mới không làm văn phòng đó đổi).
     */
    public Optional<UpcomingValue> nextChange(String key, UUID officeId, LocalDate date) {
        CachedPolicy policy = snapshot().get(key);
        return policy == null ? Optional.empty() : upcoming(policy, officeId, date);
    }

    static Optional<UpcomingValue> upcoming(CachedPolicy policy, UUID officeId, LocalDate date) {
        Optional<CachedValue> current = policy.find(officeId, date);
        return policy.values().stream()
                .map(CachedValue::validFrom)
                .filter(from -> from.isAfter(date))
                .distinct()
                .sorted()
                .map(from -> policy.find(officeId, from).filter(v -> current.isEmpty() || !v.raw().equals(current.get().raw()))
                        .map(v -> new UpcomingValue(from, v.raw())))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /** Giá trị sẽ có hiệu lực từ {@code validFrom}. */
    public record UpcomingValue(LocalDate validFrom, String value) {
    }

    public void evict() {
        cache.set(null);
    }

    /**
     * AFTER_COMPLETION (cả commit lẫn rollback): request trong transaction ghi có thể đã nạp cache với dữ liệu chưa
     * commit; rollback thì phải xóa để không giữ giá trị không tồn tại.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMPLETION, fallbackExecution = true)
    public void onPolicyChanged(PolicyChangedEvent event) {
        evict();
    }

    /**
     * Mọi khóa phải có giá trị toàn công ty hiệu lực từ hôm nay trở về trước — thiếu (migration seed quên giá trị
     * ban đầu) thì app KHÔNG khởi động, để lỗi lộ ngay thay vì nổ lúc người dùng check-in.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void validateOnStartup() {
        List<String> missing = missingCompanyWideValues(snapshot(), today());
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Policy keys without a company-wide value effective today: " + missing);
        }
        log.info("Policy settings loaded: {} keys", snapshot().size());
    }

    static List<String> missingCompanyWideValues(Map<String, CachedPolicy> policies, LocalDate today) {
        return policies.values().stream()
                .filter(policy -> policy.find(null, today).isEmpty())
                .map(CachedPolicy::key)
                .sorted()
                .toList();
    }

    private Object resolve(String key, PolicyValueType expectedType, UUID officeId, LocalDate date) {
        return find(key, Set.of(expectedType), officeId, date).parsed();
    }

    private CachedValue find(String key, Set<PolicyValueType> allowedTypes, UUID officeId, LocalDate date) {
        CachedPolicy policy = snapshot().get(key);
        if (policy == null) {
            throw new IllegalStateException("Unknown policy key: " + key);
        }
        if (!allowedTypes.contains(policy.type())) {
            throw new IllegalStateException(
                    "Policy " + key + " is " + policy.type() + ", not " + allowedTypes);
        }
        return policy.find(officeId, date)
                .orElseThrow(() -> new IllegalStateException(
                        "Policy " + key + " has no value effective on " + date));
    }

    private Map<String, CachedPolicy> snapshot() {
        Map<String, CachedPolicy> current = cache.get();
        if (current == null) {
            current = load();
            cache.set(current);
        }
        return current;
    }

    private Map<String, CachedPolicy> load() {
        Map<String, List<PolicyValue>> valuesByKey = new HashMap<>();
        for (PolicyValue value : valueRepository.findAll()) {
            valuesByKey.computeIfAbsent(value.getPolicyKey(), k -> new ArrayList<>()).add(value);
        }
        Map<String, CachedPolicy> result = new HashMap<>();
        for (PolicyDefinition definition : definitionRepository.findAll()) {
            List<CachedValue> values = valuesByKey.getOrDefault(definition.getPolicyKey(), List.of()).stream()
                    .map(v -> new CachedValue(v.getOfficeId(), v.getValidFrom(), v.getValue(),
                            definition.getValueType().parse(v.getValue())))
                    .sorted(Comparator.comparing(CachedValue::validFrom).reversed())
                    .toList();
            result.put(definition.getPolicyKey(), new CachedPolicy(definition.getPolicyKey(),
                    definition.getValueType(), definition.isOfficeOverridable(), values));
        }
        return Map.copyOf(result);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** values sắp xếp valid_from giảm dần. */
    record CachedPolicy(String key, PolicyValueType type, boolean officeOverridable, List<CachedValue> values) {

        Optional<CachedValue> find(UUID officeId, LocalDate date) {
            if (officeId != null && officeOverridable) {
                Optional<CachedValue> officeValue = latest(officeId, date);
                if (officeValue.isPresent()) {
                    return officeValue;
                }
            }
            return latest(null, date);
        }

        private Optional<CachedValue> latest(UUID officeId, LocalDate date) {
            return values.stream()
                    .filter(v -> Objects.equals(v.officeId(), officeId) && !v.validFrom().isAfter(date))
                    .findFirst();
        }
    }

    record CachedValue(UUID officeId, LocalDate validFrom, String raw, Object parsed) {
    }
}
