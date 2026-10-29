package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.approval.spi.OrgDirectory;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Nối bộ máy duyệt (module approval của Cường) với sơ đồ tổ chức: thay {@code StubOrgDirectory} (luôn rỗng) bằng
 * {@link OrgQueryService} thật. {@code @Primary} nên được inject thay bản stub; Cường có thể xóa bản stub.
 * <p>
 * Khác {@link OrgQueryService} ở một điểm: <b>bỏ qua người đang vắng dài</b> (ONBOARDING: chưa tới ngày vào làm;
 * ON_LEAVE: thai sản, nghỉ không lương) và đi tiếp lên cấp trên. Trên sơ đồ người đó vẫn là trưởng; chỉ khi tìm người
 * duyệt mới bỏ qua, để đơn không nằm chờ hàng tháng. Nghỉ phép ngắn không đổi trạng thái hồ sơ nên không bị ảnh hưởng.
 * Lý do: {@code docs/de-xuat/to-chuc-va-luat-duyet.md} mục 6, câu 7.
 */
@Primary
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ApprovalOrgDirectory implements OrgDirectory {

    private final OrgQueryService orgQueryService;
    private final WorkingEmployees employees;

    /** Quản lý trực tiếp đang có mặt; người vắng dài được thay bằng cấp trên của họ. */
    @Override
    public Optional<UUID> managerOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return firstPresentFrom(orgQueryService.managerOf(employeeId), employeeId);
    }

    /**
     * Trưởng phòng đang có mặt; rỗng nếu chính nhân viên là trưởng phòng (theo hợp đồng của {@link OrgDirectory}) hoặc
     * phòng chưa có trưởng. Trưởng phòng vắng dài được thay bằng cấp trên của họ (giám đốc).
     */
    @Override
    public Optional<UUID> departmentHeadOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        Optional<UUID> head = orgQueryService.departmentHeadOf(employeeId);
        if (head.isEmpty() || head.get().equals(employeeId)) {
            return Optional.empty();
        }
        return firstPresentFrom(head, employeeId);
    }

    /** Đi lên từ {@code candidate} cho tới người đang có mặt; không bao giờ trả về chính {@code employeeId}. */
    private Optional<UUID> firstPresentFrom(Optional<UUID> candidate, UUID employeeId) {
        Set<UUID> visited = new HashSet<>();
        Optional<UUID> current = candidate;
        while (current.isPresent() && visited.add(current.get())) {
            UUID id = current.get();
            if (id.equals(employeeId)) {
                return Optional.empty();
            }
            if (employees.find(id).filter(WorkingEmployees::isPresent).isPresent()) {
                return current;
            }
            current = orgQueryService.managerOf(id);
        }
        return Optional.empty();
    }
}
