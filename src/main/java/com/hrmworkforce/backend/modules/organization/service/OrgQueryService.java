package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Service public của module organization: trả lời các câu hỏi về cơ cấu tổ chức (sếp trực tiếp, cấp dưới,
 * văn phòng, HR văn phòng, trưởng phòng, thành viên team). Module khác gọi interface này, không đọc thẳng
 * bảng tổ chức. Hướng dẫn và dữ liệu giả lập: {@code modules/organization/README.md}.
 * <p>
 * Quy tắc chung cho mọi hàm (bản giả lập và bản thật đều phải giữ):
 * <ul>
 *   <li>Mọi id nhân viên là {@code employees.id}, <b>không phải</b> {@code users.id}.</li>
 *   <li>Id không tồn tại → {@code Optional.empty()}, tập rỗng hoặc {@code false}; không ném lỗi.
 *       Tham số {@code null} là lỗi lập trình → {@link NullPointerException}.</li>
 *   <li>Nhân viên đã nghỉ việc ({@code TERMINATED}) không nằm trong tập kết quả nào; trưởng team / trưởng phòng
 *       đã nghỉ việc, hoặc không còn thuộc đơn vị mình đứng đầu (đã điều chuyển đi), coi như chỗ trống.</li>
 *   <li>Người vắng dài ({@code ONBOARDING}, {@code ON_LEAVE}) vẫn tính như bình thường: đây là sơ đồ tổ chức. Bộ máy
 *       duyệt bỏ qua họ khi tìm người duyệt ({@link ApprovalOrgDirectory}).</li>
 *   <li>Tập kết quả không trùng, không đảm bảo thứ tự, không sửa được; {@code contains(null)} ném
 *       {@link NullPointerException} (tập bất biến của Java), nên kiểm tra {@code null} trước khi hỏi.</li>
 *   <li>Đây là tra cứu dữ liệu, không lọc người gửi yêu cầu: {@link #departmentHeadOf} và {@link #hrOf} có thể
 *       trả về chính nhân viên đó. Chặn tự duyệt là việc của bộ máy duyệt.</li>
 * </ul>
 */
public interface OrgQueryService {

    /**
     * Quản lý trực tiếp, suy ra từ tổ chức (không lưu cột riêng): thành viên team → trưởng team; trưởng team,
     * người không thuộc team hoặc team chưa có trưởng → trưởng phòng; trưởng phòng hoặc phòng chưa có trưởng → giám
     * đốc (trưởng phòng Ban Giám đốc); giám đốc, hoặc công ty chưa có Ban Giám đốc → không có.
     * Vẫn tính được cho nhân viên đã nghỉ việc (để xem lại đơn cũ). Không bao giờ trả về chính nhân viên đó.
     */
    Optional<UUID> managerOf(UUID employeeId);

    /**
     * Cấp dưới của một nhân viên, định nghĩa ngược từ {@link #managerOf}: cấp dưới trực tiếp là những người
     * đang làm việc có {@code managerOf(e) == employeeId}.
     *
     * @param directOnly {@code true}: chỉ cấp dưới trực tiếp; {@code false}: toàn bộ cấp dưới nhiều tầng
     */
    Set<UUID> subordinatesOf(UUID employeeId, boolean directOnly);

    /** Văn phòng nhân viên đang làm việc ({@code employees.office_id}). */
    Optional<UUID> officeOf(UUID employeeId);

    /**
     * HR văn phòng phụ trách nhân viên: những người đang làm việc có role HR và cùng văn phòng. Dùng khi một
     * bước duyệt không tìm được người (round rỗng) hoặc đơn vượt ngưỡng cần thêm bước HR.
     * Có thể chứa chính nhân viên đó nếu họ là HR; tập rỗng nếu văn phòng chưa có HR.
     */
    Set<UUID> hrOf(UUID employeeId);

    /**
     * Trưởng phòng của phòng ban nhân viên thuộc về (người duyệt phía "chủ nhân sự" khi phân bổ vào dự án).
     * Rỗng nếu phòng chưa có trưởng; có thể là chính nhân viên đó.
     */
    Optional<UUID> departmentHeadOf(UUID employeeId);

    /** Trưởng phòng hợp lệ của một phòng ban; rỗng nếu chỗ trống hoặc phòng không tồn tại. */
    Optional<UUID> headOfDepartment(UUID departmentId);

    /** Các phòng ban nhân viên đang đứng đầu hợp lệ (giám đốc đứng đầu Ban Giám đốc). */
    Set<UUID> departmentsHeadedBy(UUID employeeId);

    /** Giám đốc (trưởng hợp lệ của Ban Giám đốc); rỗng nếu chưa có. */
    Optional<UUID> directorId();

    /** Mã và tên phòng ban để hiển thị, kể cả phòng đã ngừng dùng. Id không tồn tại bị bỏ qua. */
    Map<UUID, OrgUnitRefResponse> departmentRefs(Collection<UUID> departmentIds);

    /** Mã và tên văn phòng để hiển thị, kể cả văn phòng đã ngừng dùng. Id không tồn tại bị bỏ qua. */
    Map<UUID, OrgUnitRefResponse> officeRefs(Collection<UUID> officeIds);

    /** Mã và tên team để hiển thị, kể cả team đã ngừng dùng. Id không tồn tại bị bỏ qua. */
    Map<UUID, OrgUnitRefResponse> teamRefs(Collection<UUID> teamIds);

    /** Văn phòng đang dùng (mã, tên), sắp theo tên. Trợ lý phân bổ AI dùng để khớp "ở Hà Nội" với một văn phòng. */
    List<OrgUnitRefResponse> activeOffices();

    /** Thành viên đang làm việc của team, gồm cả trưởng team. */
    Set<UUID> teamMembersOf(UUID teamId);

    /** Văn phòng tồn tại và chưa ngừng dùng. */
    boolean officeExists(UUID officeId);

    /** Phòng ban tồn tại và chưa ngừng dùng. */
    boolean departmentExists(UUID departmentId);

    /** Team tồn tại và chưa ngừng dùng. */
    boolean teamExists(UUID teamId);

    /** Chức vụ tồn tại và chưa ngừng dùng. */
    boolean positionExists(UUID positionId);
}
