package com.hrmworkforce.backend.modules.calendar.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Service public của module calendar: luật thời gian của từng văn phòng (giờ làm mặc định, ngày nghỉ hằng tuần,
 * ngày lễ, dải IP, múi giờ). Hướng dẫn và giá trị giả lập: {@code modules/calendar/README.md}.
 * <p>
 * Quy tắc chung (bản giả lập và bản thật đều phải giữ):
 * <ul>
 *   <li>{@code officeId} là {@code offices.id}. Văn phòng không tồn tại → {@code Optional.empty()} hoặc
 *       {@code false}; không ném lỗi. Tham số {@code null} là lỗi lập trình → {@link NullPointerException}.</li>
 *   <li>{@code date} là ngày theo giờ địa phương của văn phòng: đổi thời điểm máy chủ (UTC) bằng
 *       {@link #zoneOf} trước khi hỏi.</li>
 *   <li>Chỉ trả giờ <b>mặc định của văn phòng</b>. Giờ riêng của một nhân viên (sau khi xin đổi giờ làm) do
 *       người gọi áp dụng trước, không có thì mới dùng giờ ở đây.</li>
 * </ul>
 */
public interface OfficeCalendarService {

    /** Loại ngày và giờ làm mặc định của văn phòng trong ngày {@code date}. */
    Optional<WorkSchedule> scheduleOf(UUID officeId, LocalDate date);

    // Lịch từng ngày trong [from, to] (dùng khi tính bảng công cả tháng). officeId null hoặc văn phòng không tồn tại
    // → lịch chung của công ty (nhân viên chưa gắn văn phòng vẫn có lịch).
    Map<LocalDate, WorkSchedule> schedulesOf(UUID officeId, LocalDate from, LocalDate to);

    /** {@code date} có phải ngày lễ của văn phòng không. */
    boolean isHoliday(UUID officeId, LocalDate date);

    /**
     * {@code ipAddress} có thuộc dải IP của văn phòng không. Truyền IP thật của người dùng: lấy IP sau proxy
     * ({@code X-Forwarded-For}) là việc của người gọi. Chuỗi không phải địa chỉ IP (kể cả tên miền) → {@code false};
     * không bao giờ phân giải tên miền.
     */
    boolean isOfficeIp(UUID officeId, String ipAddress);

    /** Múi giờ của văn phòng. */
    Optional<ZoneId> zoneOf(UUID officeId);
}
