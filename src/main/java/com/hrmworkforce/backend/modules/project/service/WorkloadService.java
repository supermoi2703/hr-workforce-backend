package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Thresholds;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Tải theo task của nhiều người (workload bước 2, README module project mục 7.2): đọc lịch văn phòng, nghỉ đã duyệt, việc
 * đang mở và sprint một lần cho cả tập người rồi gọi {@link WorkloadCalculator}.
 * <p>
 * Không kiểm tra quyền: module gọi tự lọc người (giống {@link CapacityService#availability}). Việc tính: đang mở, có người
 * làm, ở dự án đang chạy, chưa chia việc con ({@link TaskRepository#openLoadAssignedTo}).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkloadService {

    static final String HOURS_PER_DAY_KEY = "project.workload_task_hours_per_day";
    static final String YELLOW_MAX_PERCENT_KEY = "project.workload_yellow_max_percent";
    static final String DAY_MAX_HOURS_KEY = "project.workload_day_max_hours";
    /** Trần giờ làm thêm một tháng, dùng chung với lương và phiếu OT (ot-kpi.md mục 1.6). */
    static final String MONTH_OVERTIME_MAX_HOURS_KEY = "payroll.ot_monthly_hour_cap";
    /** Không đọc lịch xa hơn mức này; phần của việc kéo dài hơn được rải trên các ngày đã đọc. */
    private static final int MAX_HORIZON_DAYS = 730;

    private final AvailabilityReader availabilityReader;
    private final TaskRepository taskRepository;
    private final TaskViews taskViews;
    private final PolicySettings policySettings;
    private final Clock clock;

    /**
     * Tải của một người.
     *
     * @param days               năng lực theo ngày (phủ trọn tuần, từ đầu tháng của ngày đầu khoảng tới hạn xa nhất)
     * @param spreads            phút của từng việc đã lên lịch, rải theo ngày
     * @param unscheduledMinutes phần còn lại của việc chưa lên lịch (không có hạn, không trong sprint)
     * @param assessment         vùng trong khoảng đang xét
     */
    public record PersonWorkload(PersonDays days, List<Spread> spreads, int unscheduledMinutes,
                                 LoadAssessment assessment) {

        /** Phút của một dự án trong [from, to]. */
        public int projectMinutes(UUID projectId, LocalDate from, LocalDate to) {
            return spreads.stream().filter(s -> s.projectId().equals(projectId))
                    .mapToInt(s -> s.minutesBetween(from, to)).sum();
        }
    }

    /** Ngưỡng đang áp dụng hôm nay. */
    public Thresholds thresholds() {
        return new Thresholds(policySettings.getInt(HOURS_PER_DAY_KEY) * 60,
                policySettings.getInt(YELLOW_MAX_PERCENT_KEY),
                policySettings.getInt(DAY_MAX_HOURS_KEY) * 60,
                policySettings.getDecimal(MONTH_OVERTIME_MAX_HOURS_KEY).multiply(BigDecimal.valueOf(60))
                        .setScale(0, RoundingMode.HALF_UP).intValueExact());
    }

    /** Tải và vùng của từng người trong [from, to]. Khóa là id nhân viên. */
    public Map<UUID, PersonWorkload> workload(Collection<EmployeeSummary> people, LocalDate from, LocalDate to) {
        return compute(people, from, to, Map.of());
    }

    /**
     * Vùng của một người nếu giao thêm (hoặc sửa) một việc: dùng khi giao task và gợi ý người. Việc đã có trong tải của
     * người đó ({@code extra.taskId()} trùng) thì thay phần cũ, không cộng hai lần.
     */
    public LoadAssessment preview(EmployeeSummary person, LoadItem extra, LocalDate from, LocalDate to) {
        Objects.requireNonNull(extra, "extra");
        return compute(List.of(person), from, to, Map.of(person.id(), extra)).get(person.id()).assessment();
    }

    /**
     * Như {@link #preview} cho nhiều người cùng lúc, mỗi người nhận cùng một việc (gợi ý người, bước 4): đọc lịch và việc
     * một lần cho cả tập. Người đang làm việc đó thì thay phần cũ, không cộng hai lần.
     */
    public Map<UUID, PersonWorkload> previewAll(Collection<EmployeeSummary> people, LoadItem extra, LocalDate from,
                                                LocalDate to) {
        Objects.requireNonNull(extra, "extra");
        Map<UUID, LoadItem> extras = new HashMap<>();
        people.forEach(person -> extras.put(person.id(), extra));
        return compute(people, from, to, extras);
    }

    private Map<UUID, PersonWorkload> compute(Collection<EmployeeSummary> people, LocalDate from, LocalDate to,
                                              Map<UUID, LoadItem> extras) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (people.isEmpty()) {
            return Map.of();
        }
        LocalDate today = LocalDate.now(clock);
        Thresholds thresholds = thresholds();

        List<Task> tasks = taskRepository.openLoadAssignedTo(people.stream().map(EmployeeSummary::id).toList());
        Map<UUID, TaskSchedule> schedules = taskViews.schedules(tasks);
        Map<UUID, List<LoadItem>> items = new HashMap<>();
        for (Task task : tasks) {
            items.computeIfAbsent(task.getAssigneeEmployeeId(), id -> new ArrayList<>())
                    .add(new LoadItem(task.getId(), task.getProjectId(), task.remaining(), schedules.get(task.getId())));
        }
        extras.forEach((employeeId, extra) -> {
            List<LoadItem> own = items.computeIfAbsent(employeeId, id -> new ArrayList<>());
            own.removeIf(item -> item.taskId() != null && item.taskId().equals(extra.taskId()));
            own.add(extra);
        });

        // Đọc năng lực trọn các tháng của khoảng (luật tháng) và tới hạn xa nhất (để rải đúng), từ hôm nay nếu sớm hơn.
        LocalDate last = items.values().stream().flatMap(List::stream)
                .map(item -> item.schedule() == null ? null : item.schedule().end())
                .filter(Objects::nonNull).max(LocalDate::compareTo).orElse(to);
        // Trọn tuần ở hai đầu: tuần đầu / cuối của khoảng (và của tháng) cũng có đủ năng lực, không ra "0/0 giờ".
        LocalDate windowStart = CapacityCalculator.mondayOf(min(YearMonth.from(from).atDay(1), today));
        LocalDate windowEnd = max(CapacityCalculator.mondayOf(YearMonth.from(to).atEndOfMonth()).plusDays(6),
                min(last, today.plusDays(MAX_HORIZON_DAYS)));
        Map<UUID, PersonDays> days = availabilityReader.availability(people, windowStart, windowEnd,
                thresholds.dayMinutes());

        Map<UUID, PersonWorkload> result = new HashMap<>();
        for (EmployeeSummary person : people) {
            PersonDays personDays = days.get(person.id());
            List<Spread> spreads = new ArrayList<>();
            int unscheduled = 0;
            for (LoadItem item : items.getOrDefault(person.id(), List.of())) {
                var spread = WorkloadCalculator.spread(item, personDays, today);
                if (spread.isPresent()) {
                    spreads.add(spread.get());
                } else {
                    unscheduled += Math.max(0, item.remainingMinutes());
                }
            }
            result.put(person.id(), new PersonWorkload(personDays, List.copyOf(spreads), unscheduled,
                    WorkloadCalculator.assess(spreads, personDays, from, to, thresholds)));
        }
        return result;
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }
}
