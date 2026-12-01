package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository.AvatarRef;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Ảnh đại diện của hồ sơ. Module khác cần hiện ảnh thì gọi urlsOf MỘT lần cho cả trang.
 Tách khỏi EmployeeQueryService: lớp đó được nhiều module dùng, kể cả những nơi module file phụ thuộc ngược lại khi
 kiểm tra quyền xem ảnh, nên không cho nó phụ thuộc FileService.
 */
@Service
@RequiredArgsConstructor
public class EmployeeAvatarService {

    private final EmployeeRepository employeeRepository;
    private final FileService fileService;
    private final CurrentUserProvider currentUser;
    private final AuditService auditService;

    /*
     Link xem ảnh (có hạn ngắn) theo id nhân viên; ai chưa có ảnh thì không có trong kết quả. KHÔNG kiểm tra quyền xem:
     module gọi chỉ truyền những nhân viên mà người xem đã được phép thấy. Kho lỗi thì trả rỗng, không ném lỗi.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> urlsOf(Collection<UUID> employeeIds) {
        List<UUID> ids = employeeIds == null ? List.of()
                : employeeIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            // Map.of() ném lỗi khi get(null): tài khoản không có hồ sơ vẫn tra được kết quả này
            return Collections.emptyMap();
        }
        Map<UUID, UUID> fileByEmployee = employeeRepository.findAvatarRefs(ids).stream()
                .collect(Collectors.toMap(AvatarRef::getEmployeeId, AvatarRef::getFileId));
        Map<UUID, String> urlByFile = fileService.downloadUrls(fileByEmployee.values());
        Map<UUID, String> urls = new HashMap<>();
        fileByEmployee.forEach((employeeId, fileId) -> {
            String url = urlByFile.get(fileId);
            if (url != null) {
                urls.put(employeeId, url);
            }
        });
        return urls;
    }

    /** Link ảnh của một hồ sơ; null nếu chưa có ảnh hoặc kho đang lỗi. */
    @Transactional(readOnly = true)
    public String urlOf(UUID employeeId) {
        return employeeId == null ? null : urlsOf(List.of(employeeId)).get(employeeId);
    }

    @Transactional(readOnly = true)
    public String mine() {
        return urlOf(currentUser.requireEmployeeId());
    }

    /** Gắn ảnh vừa tải lên làm ảnh của mình. Chỉ nhận file AVATAR đã tải xong do chính tài khoản này tải. */
    @Transactional
    public String change(UUID fileId) {
        Employee employee = loadMine();
        UUID userId = currentUser.userId();
        boolean valid = fileService.findActive(fileId, FilePurpose.AVATAR)
                .filter(file -> userId.equals(file.ownerUserId())).isPresent();
        if (!valid) {
            throw new BusinessException(ErrorCode.EMPLOYEE_AVATAR_INVALID);
        }
        save(employee, fileId);
        return urlOf(employee.getId());
    }

    /** Bỏ ảnh. File cũ vẫn nằm trên kho (như ảnh bìa bảng tin). */
    @Transactional
    public void remove() {
        save(loadMine(), null);
    }

    private Employee loadMine() {
        return employeeRepository.findById(currentUser.requireEmployeeId())
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
    }

    private void save(Employee employee, UUID fileId) {
        if (Objects.equals(employee.getAvatarFileId(), fileId)) {
            return;
        }
        employee.setAvatarFileId(fileId);
        Employee saved = employeeRepository.saveAndFlush(employee);
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_UPDATED, saved)
                .meta("personalFields", List.of("avatar")).meta("self", true));
    }
}
