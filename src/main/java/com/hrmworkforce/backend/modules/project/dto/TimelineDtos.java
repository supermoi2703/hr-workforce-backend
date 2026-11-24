package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.WorkPhase;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Dòng thời gian (Gantt) của dự án, workload bước 5 (README module project mục 7.5). */
public final class TimelineDtos {

    private TimelineDtos() {
    }

    /**
     * Gantt của một dự án trong [from, to].
     *
     * @param people           người có việc trong khoảng và thành viên đang ở dự án (PM, thành viên)
     * @param unscheduledCount việc lá còn mở chưa có hạn hiệu lực (không vẽ được)
     */
    public record ProjectTimeline(LocalDate from, LocalDate to, LocalDate today, List<TimelineSprint> sprints,
                                  List<TimelinePerson> people, List<TimelineTask> tasks, int unscheduledCount) {
    }

    public record TimelineSprint(UUID id, String name, LocalDate startDate, LocalDate endDate) {
    }

    /**
     * Một người trên Gantt.
     *
     * @param role             vai trò đang có ở dự án; null = đã rời dự án nhưng còn việc trong khoảng
     * @param zone             vùng tải chung 4 tuần tới, giống tab Thành viên (chỉ khi người xem được xem tải của người
     *                         đó); null = không hiện
     * @param openTaskCount    số việc còn mở của người đó trong khoảng
     * @param remainingMinutes phần còn lại của các việc đó
     */
    public record TimelinePerson(Person person, ProjectRole role, WorkloadZone zone, int openTaskCount,
                                 int remainingMinutes) {
    }

    /**
     * Một việc lá trên Gantt. Ngày là ngày hiệu lực ({@code TaskSchedule}): trống thì lấy theo sprint.
     *
     * @param start          null = chỉ có hạn, không có ngày bắt đầu (vẽ từ hạn)
     * @param startFromSprint ngày bắt đầu lấy theo sprint
     * @param endFromSprint  hạn lấy theo sprint
     * @param overdue        còn mở và hạn đã qua
     */
    public record TimelineTask(UUID id, String key, String title, TaskStatus status, UUID assigneeId, String parentKey,
                               String workCategoryName, WorkPhase workPhase, LocalDate start, LocalDate end,
                               boolean startFromSprint, boolean endFromSprint, Integer estimateMinutes,
                               int loggedMinutes, int remainingMinutes, boolean overdue) {
    }
}
