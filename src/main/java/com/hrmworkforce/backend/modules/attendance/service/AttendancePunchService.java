package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.PunchResponse;
import com.hrmworkforce.backend.modules.attendance.dto.DailyPunches;
import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import com.hrmworkforce.backend.modules.attendance.enums.PunchSource;
import com.hrmworkforce.backend.modules.attendance.event.AttendancePunchRecordedEvent;
import com.hrmworkforce.backend.modules.attendance.repository.AttendancePunchRepository;
import com.hrmworkforce.backend.modules.attendance.security.KioskDevicePrincipal;
import com.hrmworkforce.backend.modules.attendance.spi.OvertimeWindowSource;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/*
 Ghi và đọc các lần chấm công. Người gọi (FacePunchService) đã nhận diện xong; ở đây chỉ chặn chấm trùng,
 lưu ảnh và ghi dòng attendance_punches.
 */
@Service
@RequiredArgsConstructor
public class AttendancePunchService {

    public static final String READ_PERMISSION = PermissionCodes.ATTENDANCE_READ;
    static final String DUPLICATE_WINDOW = "attendance.duplicate_punch_window";
    // Văn phòng chưa có lịch (bản giả lập của calendar chỉ biết HN/ĐN) thì dùng giờ Việt Nam.
    static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_RANGE_DAYS = 62;

    private final AttendancePunchRepository repository;
    private final KioskDeviceService kiosks;
    private final AttendancePhotoAccess photoAccess;
    private final CurrentUserProvider currentUser;
    private final EmployeeQueryService employeeQueryService;
    private final OfficeCalendarService officeCalendarService;
    private final UserDirectoryService userDirectoryService;
    private final FileService fileService;
    private final PolicySettings policySettings;
    private final DataScopeService dataScopeService;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectProvider<OvertimeWindowSource> overtimeWindowSource;
    private final Clock clock;

    /*
     @param photoWebp ảnh vuông quanh mặt (từ face-service); null thì không lưu ảnh
     */
    public record NewPunch(UUID employeeId, PunchSource source, double score, MatchLevel level, boolean userConfirmed,
                           byte[] photoWebp, String clientIp, UUID recordedBy) {
    }

    public record Recorded(AttendancePunch punch, boolean duplicate) {
    }

    @Transactional
    public Recorded record(NewPunch command) {
        return record(command, null, false);
    }

    @Transactional
    public Recorded recordKiosk(NewPunch command, KioskDevicePrincipal device, boolean outsideNetwork) {
        kiosks.requireActiveForPunch(device);
        return record(command, device, outsideNetwork);
    }

    private Recorded record(NewPunch command, KioskDevicePrincipal device, boolean outsideNetwork) {
        // Khóa theo nhân viên trong transaction: hai lần quét gần như cùng lúc không tạo hai dòng.
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "attendance:" + command.employeeId());
        Instant now = clock.instant();

        EmployeeSummary employee = employeeQueryService.findById(command.employeeId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
        if (device != null && !device.officeId().equals(employee.officeId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        Optional<AttendancePunch> last = repository.findTopByEmployeeIdOrderByPunchedAtDesc(command.employeeId());
        Duration window = policySettings.getDuration(DUPLICATE_WINDOW);
        if (last.isPresent() && last.get().getPunchedAt().isAfter(now.minus(window))) {
            return new Recorded(last.get(), true);
        }

        ZoneId zone = employee.officeId() == null ? DEFAULT_ZONE
                : officeCalendarService.zoneOf(employee.officeId()).orElse(DEFAULT_ZONE);

        AttendancePunch punch = new AttendancePunch();
        punch.setEmployeeId(employee.id());
        punch.setOfficeId(employee.officeId());
        punch.setWorkDate(workDateOf(employee.id(), now, zone));
        punch.setPunchedAt(now);
        punch.setSource(command.source());
        punch.setMatchScore(BigDecimal.valueOf(command.score()).setScale(4, RoundingMode.HALF_UP));
        punch.setMatchLevel(command.level());
        punch.setUserConfirmed(command.userConfirmed());
        punch.setClientIp(command.clientIp());
        punch.setRecordedBy(command.recordedBy());
        if (device != null) {
            punch.setKioskDeviceId(device.deviceId());
            punch.setOutsideNetwork(outsideNetwork);
        }
        if (command.photoWebp() != null) {
            UUID owner = userDirectoryService.activeAccountsOfEmployees(List.of(employee.id())).stream()
                    .findFirst().map(ActiveAccount::userId).orElse(null);
            punch.setPhotoFileId(fileService.store(FilePurpose.CHECKIN_PHOTO, command.photoWebp(), "image/webp", owner).id());
        }
        AttendancePunch saved = repository.save(punch);
        eventPublisher.publishEvent(new AttendancePunchRecordedEvent(saved.getEmployeeId(), saved.getWorkDate()));
        return new Recorded(saved, false);
    }

    // Ngày công của lần chấm: ngày lịch, trừ khi lần chấm sau nửa đêm còn thuộc phiếu làm thêm của hôm trước.
    private LocalDate workDateOf(UUID employeeId, Instant punchedAt, ZoneId zone) {
        LocalDate calendarDay = LocalDate.ofInstant(punchedAt, zone);
        OvertimeWindowSource source = overtimeWindowSource.getIfAvailable();
        return source == null ? calendarDay
                : source.carryOverDay(employeeId, punchedAt, calendarDay).orElse(calendarDay);
    }

    // Mọi lần chấm của một người có ngày công là day, theo thứ tự giờ (module overtime ghép cặp).
    @Transactional(readOnly = true)
    public List<Instant> punchesOf(UUID employeeId, LocalDate day) {
        return repository.findByEmployeeIdAndWorkDateOrderByPunchedAtAsc(employeeId, day).stream()
                .map(AttendancePunch::getPunchedAt).toList();
    }

    /*
     Chuyển các lần chấm trong [from, to) sang ngày công day (phiếu làm thêm qua nửa đêm được duyệt sau khi đã chấm).
     Phát sự kiện cho ngày cũ và ngày mới để bảng công tính lại. Trả số lần chấm đã chuyển.
     */
    @Transactional
    public int moveToDay(UUID employeeId, Instant from, Instant to, LocalDate day) {
        Set<LocalDate> touched = new TreeSet<>();
        int moved = 0;
        for (AttendancePunch punch : repository
                .findByEmployeeIdAndPunchedAtGreaterThanEqualAndPunchedAtLessThanOrderByPunchedAtAsc(employeeId, from,
                        to)) {
            if (!punch.getWorkDate().equals(day)) {
                touched.add(punch.getWorkDate());
                punch.setWorkDate(day);
                moved++;
            }
        }
        if (!touched.isEmpty()) {
            touched.add(day);
            touched.forEach(d -> eventPublisher.publishEvent(new AttendancePunchRecordedEvent(employeeId, d)));
        }
        return moved;
    }

    /*
     Lần chấm đầu / cuối theo ngày của nhiều người (cho bảng công). Không kiểm tra phạm vi dữ liệu: người gọi
     (module timesheet) đã kiểm tra trước.
     */
    @Transactional(readOnly = true)
    public List<DailyPunches> dailyPunches(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        return employeeIds.isEmpty() ? List.of() : repository.summarizeByDay(employeeIds, from, to);
    }

    /*
     Lịch sử chấm công trong khoảng ngày, lọc theo phạm vi dữ liệu của người gọi.
     @param employeeId null = mọi người trong phạm vi
     */
    @Transactional(readOnly = true)
    public Page<PunchResponse> list(LocalDate from, LocalDate to, UUID employeeId, Pageable pageable) {
        if (to.isBefore(from) || from.plusDays(MAX_RANGE_DAYS).isBefore(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Date range must be valid and at most %d days".formatted(MAX_RANGE_DAYS));
        }
        Page<AttendancePunch> page;
        if (employeeId != null) {
            dataScopeService.requireAccess(READ_PERMISSION, employeeId);
            page = repository.findByEmployeeIdInAndWorkDateBetween(Set.of(employeeId), from, to, pageable);
        } else {
            Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
            page = visible
                    .map(ids -> ids.isEmpty() ? Page.<AttendancePunch>empty(pageable)
                            : repository.findByEmployeeIdInAndWorkDateBetween(ids, from, to, pageable))
                    .orElseGet(() -> repository.findByWorkDateBetween(from, to, pageable));
        }
        Set<UUID> ids = page.stream().map(AttendancePunch::getEmployeeId).collect(Collectors.toSet());
        Map<UUID, EmployeeSummary> employees = employeeQueryService.findByIds(ids).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        Predicate<UUID> showPhoto = photoAccess.visibleTo(currentUser.require());
        return page.map(punch -> PunchResponse.of(punch, employees.get(punch.getEmployeeId()),
                showPhoto.test(punch.getEmployeeId())));
    }

    public PunchResponse toResponse(AttendancePunch punch) {
        return PunchResponse.of(punch, employeeQueryService.findById(punch.getEmployeeId()).orElse(null),
                photoAccess.visibleTo(currentUser.require()).test(punch.getEmployeeId()));
    }
}
