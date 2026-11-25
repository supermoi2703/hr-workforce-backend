package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.dto.SkillCatalogEntry;
import com.hrmworkforce.backend.modules.skill.dto.SkillRequirement;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Service public của module skill: kỹ năng của nhân viên cho module khác (AI-3 gợi ý phân bổ, 3.4 phân bổ). Module khác
 * gọi interface này, không đọc thẳng bảng {@code employee_skills}. Hướng dẫn: {@code modules/skill/README.md}.
 * <p>
 * Quy tắc chung (giống {@code OrgQueryService}):
 * <ul>
 *   <li>Mọi id nhân viên là {@code employees.id}, không phải {@code users.id}.</li>
 *   <li>Id không tồn tại → danh sách / tập rỗng hoặc {@code false}; không ném lỗi. Tham số {@code null} →
 *       {@link NullPointerException}.</li>
 *   <li>Mức là <b>mức hiệu lực</b> 1–5 (đã chốt nếu có, không thì tự khai) kèm cờ {@code confirmed}; cách tính điểm
 *       cho mức chưa xác nhận là việc của người gọi.</li>
 *   <li>Không lọc theo quyền của người đang đăng nhập: người gọi tự kiểm tra trước khi đưa dữ liệu ra API.</li>
 * </ul>
 */
public interface SkillQueryService {

    /** Mọi kỹ năng của nhân viên (kể cả kỹ năng đã ngừng dùng, kể cả nhân viên đã nghỉ việc). */
    List<EmployeeSkillView> skillsOf(UUID employeeId);

    /** Như {@link #skillsOf(UUID)} cho nhiều người; người không có kỹ năng nào không có trong map. */
    Map<UUID, List<EmployeeSkillView>> skillsOf(Collection<UUID> employeeIds);

    /**
     * Nhân viên <b>đang làm việc</b> (không tính {@code TERMINATED}) đạt <b>mọi</b> yêu cầu. Danh sách yêu cầu rỗng →
     * tập rỗng.
     *
     * @param confirmedOnly true = chỉ tính kỹ năng đã được quản lý xác nhận
     */
    Set<UUID> employeesMatching(List<SkillRequirement> requirements, boolean confirmedOnly);

    /** Kỹ năng tồn tại và chưa ngừng dùng. */
    boolean skillExists(UUID skillId);

    /** Danh mục kỹ năng đang dùng (bỏ kỹ năng đã ngừng), sắp theo tên. */
    List<SkillCatalogEntry> activeSkills();
}
