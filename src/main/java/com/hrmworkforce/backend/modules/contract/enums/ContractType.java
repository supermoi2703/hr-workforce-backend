package com.hrmworkforce.backend.modules.contract.enums;

import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Loại hợp đồng (khớp ck_employment_contracts_type). Mỗi loại ứng với một loại nhân viên ở hồ sơ:
 * hợp đồng có hiệu lực thì employees.employment_type đổi theo.
 */
@Getter
@RequiredArgsConstructor
public enum ContractType {
    PROBATION(EmploymentType.PROBATION),
    FIXED_TERM(EmploymentType.FULL_TIME),
    /** Không thời hạn: không có ngày kết thúc khi ký. */
    INDEFINITE(EmploymentType.FULL_TIME),
    INTERNSHIP(EmploymentType.INTERN),
    SERVICE(EmploymentType.CONTRACTOR);

    private final EmploymentType employmentType;
}
