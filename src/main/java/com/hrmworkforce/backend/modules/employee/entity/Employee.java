package com.hrmworkforce.backend.modules.employee.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.enums.Gender;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Hồ sơ nhân sự. Tách khỏi tài khoản (users), liên kết 0..1 qua users.employee_id — xem README module.
 * Cột tham chiếu tổ chức (office/department/team/position) chỉ là uuid: dữ liệu tổ chức thuộc module của Quang.
 */
@Getter
@Setter
@Entity
@Table(name = "employees")
public class Employee extends BaseEntity {

    /** DB cấp (next_employee_code()), không ghi từ code; @Generated để đọc lại sau khi insert. */
    @Generated(event = EventType.INSERT)
    @Column(name = "employee_code", insertable = false, updatable = false, length = 20)
    private String employeeCode;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    /** Nguồn gốc email; lưu chữ thường (EmailUtils.normalize). citext như users.email. */
    @Column(name = "work_email", nullable = false, columnDefinition = "citext")
    private String workEmail;

    @Column(name = "office_id", nullable = false)
    private UUID officeId;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(name = "position_id", nullable = false)
    private UUID positionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "level", nullable = false, length = 20)
    private EmployeeLevel level;

    @Enumerated(EnumType.STRING)
    @Column(name = "employment_type", nullable = false, length = 20)
    private EmploymentType employmentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EmployeeStatus status;

    @Column(name = "hire_date", nullable = false)
    private LocalDate hireDate;

    @Column(name = "termination_date")
    private LocalDate terminationDate;

    // ===== Thông tin cơ bản: nhân viên tự sửa (1.4) =====

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "personal_email", columnDefinition = "citext")
    private String personalEmail;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", length = 10)
    private Gender gender;

    @Column(name = "address")
    private String address;

    /** Ảnh đại diện (stored_files, loại AVATAR); null = chưa có. */
    @Column(name = "avatar_file_id")
    private UUID avatarFileId;
}
