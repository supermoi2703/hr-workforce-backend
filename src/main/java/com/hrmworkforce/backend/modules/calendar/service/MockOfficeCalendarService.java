package com.hrmworkforce.backend.modules.calendar.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.util.matcher.InetAddressMatcher;
import org.springframework.security.util.matcher.InetAddressMatchers;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bản giả lập của {@link OfficeCalendarService}: mọi văn phòng có thật (hỏi {@link OrgQueryService}) dùng chung một
 * lịch cố định. Các giá trị dưới đây chỉ để chạy thử, <b>không phải chính sách</b>; lịch thật do HR khai ở việc 2.1,
 * khi đó lớp này chuyển sang {@code src/test} hoặc bị xóa.
 */
@Slf4j
@Service
public class MockOfficeCalendarService implements OfficeCalendarService {

    // Giờ làm lấy theo ví dụ văn phòng Đà Nẵng trong docs/06 mục 4 (8:30–12:00, 13:30–17:30).
    static final LocalTime MORNING_START = LocalTime.of(8, 30);
    static final LocalTime MORNING_END = LocalTime.of(12, 0);
    static final LocalTime AFTERNOON_START = LocalTime.of(13, 30);
    static final LocalTime AFTERNOON_END = LocalTime.of(17, 30);

    static final Set<DayOfWeek> WEEKLY_OFF_DAYS = Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

    // Chỉ vài ngày lễ dương lịch cố định để thử nhánh "ngày lễ"; chưa có Tết, Giỗ Tổ, ngày nghỉ bù.
    static final Set<LocalDate> HOLIDAYS = Set.of(
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 4, 30),
            LocalDate.of(2026, 5, 1),
            LocalDate.of(2026, 9, 2),
            LocalDate.of(2027, 1, 1));

    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Loopback, link-local và dải IP nội bộ (10/8, 172.16/12, 192.168/16, fc00::/7) đều coi là IP văn phòng. */
    private static final InetAddressMatcher INTERNAL_NETWORK = InetAddressMatchers.matchInternal().build();

    private final OrgQueryService orgQueryService;

    public MockOfficeCalendarService(OrgQueryService orgQueryService) {
        this.orgQueryService = orgQueryService;
    }

    /** Nhắc khi ứng dụng khởi động là đang chạy bản giả lập (không chạy khi test tự {@code new}). */
    @PostConstruct
    void warnMockInUse() {
        log.warn("OfficeCalendarService is the in-memory MOCK (one fixed schedule for every office); the real implementation comes with task 2.1");
    }

    @Override
    public Optional<WorkSchedule> scheduleOf(UUID officeId, LocalDate date) {
        Objects.requireNonNull(date, "date");
        if (!orgQueryService.officeExists(officeId)) {
            return Optional.empty();
        }
        return Optional.of(new WorkSchedule(dayTypeOf(date), MORNING_START, MORNING_END, AFTERNOON_START, AFTERNOON_END));
    }

    @Override
    public boolean isHoliday(UUID officeId, LocalDate date) {
        Objects.requireNonNull(date, "date");
        return orgQueryService.officeExists(officeId) && HOLIDAYS.contains(date);
    }

    @Override
    public boolean isOfficeIp(UUID officeId, String ipAddress) {
        Objects.requireNonNull(ipAddress, "ipAddress");
        if (!orgQueryService.officeExists(officeId) || ipAddress.isBlank()) {
            return false;
        }
        try {
            return INTERNAL_NETWORK.matches(ipAddress.strip());
        } catch (IllegalArgumentException notAnIpAddress) {
            // Tên miền hoặc chuỗi không phải IP: matcher từ chối mà không phân giải DNS → không thuộc văn phòng.
            return false;
        }
    }

    @Override
    public Optional<ZoneId> zoneOf(UUID officeId) {
        return orgQueryService.officeExists(officeId) ? Optional.of(ZONE) : Optional.empty();
    }

    private static DayType dayTypeOf(LocalDate date) {
        if (HOLIDAYS.contains(date)) {
            return DayType.HOLIDAY;
        }
        return WEEKLY_OFF_DAYS.contains(date.getDayOfWeek()) ? DayType.WEEKLY_OFF : DayType.WORKING_DAY;
    }
}
