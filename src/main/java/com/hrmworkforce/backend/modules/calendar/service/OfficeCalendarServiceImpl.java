package com.hrmworkforce.backend.modules.calendar.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.entity.CalendarSpecialDay;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.calendar.enums.SpecialDayKind;
import com.hrmworkforce.backend.modules.calendar.repository.CalendarSpecialDayRepository;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.security.util.matcher.InetAddressMatcher;
import org.springframework.security.util.matcher.InetAddressMatchers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/*
 Lịch văn phòng bản thật (việc 2.1, phần giờ làm và ngày lễ):
  - thứ Hai–Sáu làm việc, thứ Bảy / Chủ nhật nghỉ; ngoại lệ là ngày lễ / nghỉ bù / làm bù trong calendar_special_days;
  - giờ bắt đầu = tham số calendar.work_start (theo văn phòng, có ngày hiệu lực); nghỉ trưa 12:00–13:00, ngày 8 giờ.
 Múi giờ: mọi văn phòng hiện ở Việt Nam. IP văn phòng chưa làm (hoãn): tạm giữ cách của bản giả lập, coi mạng nội
 bộ là văn phòng, để chạy local được.
 */
@Service
@RequiredArgsConstructor
public class OfficeCalendarServiceImpl implements OfficeCalendarService {

    static final String WORK_START = "calendar.work_start";
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_RANGE_DAYS = 400;
    private static final InetAddressMatcher INTERNAL_NETWORK = InetAddressMatchers.matchInternal().build();

    private final CalendarSpecialDayRepository specialDayRepository;
    private final OrgQueryService orgQueryService;
    private final PolicySettings policySettings;

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkSchedule> scheduleOf(UUID officeId, LocalDate date) {
        Objects.requireNonNull(date, "date");
        if (!orgQueryService.officeExists(officeId)) {
            return Optional.empty();
        }
        return Optional.of(schedulesOf(officeId, date, date).get(date));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<LocalDate, WorkSchedule> schedulesOf(UUID officeId, LocalDate from, LocalDate to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (to.isBefore(from) || from.plusDays(MAX_RANGE_DAYS).isBefore(to)) {
            throw new IllegalArgumentException("Invalid date range " + from + " - " + to);
        }
        UUID office = officeId != null && orgQueryService.officeExists(officeId) ? officeId : null;
        Map<LocalDate, SpecialDayKind> special = specialDays(office, from, to);
        Map<LocalDate, WorkSchedule> result = new LinkedHashMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            result.put(day, WorkSchedule.ofStart(dayTypeOf(day, special.get(day)), workStart(office, day)));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isHoliday(UUID officeId, LocalDate date) {
        return scheduleOf(officeId, date).map(s -> s.dayType() == DayType.HOLIDAY).orElse(false);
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
            // Tên miền hoặc chuỗi không phải IP: matcher từ chối mà không phân giải DNS.
            return false;
        }
    }

    @Override
    public Optional<ZoneId> zoneOf(UUID officeId) {
        return orgQueryService.officeExists(officeId) ? Optional.of(ZONE) : Optional.empty();
    }

    // Dòng của văn phòng đè dòng chung cùng ngày. Bỏ EVENT trước: sự kiện của văn phòng không được đè lễ chung.
    private Map<LocalDate, SpecialDayKind> specialDays(UUID officeId, LocalDate from, LocalDate to) {
        List<CalendarSpecialDay> rows = specialDayRepository.findApplicable(officeId, from, to).stream()
                .filter(d -> d.getKind() != SpecialDayKind.EVENT)
                .toList();
        Map<LocalDate, SpecialDayKind> result = new HashMap<>();
        rows.stream().filter(d -> d.getOfficeId() == null).forEach(d -> result.put(d.getDay(), d.getKind()));
        rows.stream().filter(d -> d.getOfficeId() != null).forEach(d -> result.put(d.getDay(), d.getKind()));
        return result;
    }

    private static DayType dayTypeOf(LocalDate day, SpecialDayKind special) {
        if (special == SpecialDayKind.HOLIDAY) {
            return DayType.HOLIDAY;
        }
        if (special == SpecialDayKind.WORKDAY) {
            return DayType.WORKING_DAY;
        }
        DayOfWeek dow = day.getDayOfWeek();
        return dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY ? DayType.WEEKLY_OFF : DayType.WORKING_DAY;
    }

    private LocalTime workStart(UUID officeId, LocalDate day) {
        String raw = policySettings.getString(WORK_START, officeId, day);
        try {
            return LocalTime.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("Policy " + WORK_START + " must be HH:mm, got '" + raw + "'", e);
        }
    }
}
