package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.modules.employee.entity.EmployeeSensitiveInfo;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeSensitiveInfoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Service public để module khác đọc phần thông tin nhạy cảm cần cho nghiệp vụ (vd thuế TNCN, 2.8). Chỉ trả đúng giá
 * trị cần, không trả CCCD / tài khoản ngân hàng. KHÔNG kiểm tra quyền: module gọi tới được tin cậy.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EmployeeSensitiveQueryService {

    private final EmployeeSensitiveInfoRepository repository;

    /** Số người phụ thuộc (giảm trừ gia cảnh); chưa khai → 0. */
    public int taxDependentsOf(UUID employeeId) {
        return repository.findById(employeeId).map(EmployeeSensitiveInfo::getTaxDependents).orElse(0);
    }
}
