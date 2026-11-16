package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.Payslip;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayslipRepository extends JpaRepository<Payslip, UUID> {

    Optional<Payslip> findByPeriodIdAndEmployeeId(UUID periodId, UUID employeeId);

    List<Payslip> findByPeriodId(UUID periodId);

    List<Payslip> findByEmployeeIdOrderByCalculatedAtDesc(UUID employeeId);

    long countByPeriodId(UUID periodId);

    // Chỉ id nhân viên của kỳ, một truy vấn (dùng cho thông báo, không nạp phiếu).
    @Query("select p.employeeId from Payslip p where p.periodId = :periodId")
    List<UUID> employeeIdsByPeriodId(UUID periodId);

    // Tính lại thay toàn bộ phiếu của kỳ: xóa phiếu kéo theo dòng phiếu (ON DELETE CASCADE).
    @Modifying
    @Query("delete from Payslip p where p.periodId = :periodId")
    int deleteByPeriodId(UUID periodId);

    /*
     Bảng lương theo kỳ, lọc và phân trang phía DB. Cờ (allOffices, allEmployees, warningMode) thay cho tham số null để
     kiểu tham số luôn rõ; khi cờ tắt thì giá trị đi kèm chỉ là chỗ giữ. warningMode: ALL, ONLY (có cảnh báo), NONE.
     Sắp theo employee_id (uuid v7, ổn định); mã nhân viên nằm ở module khác nên không sắp theo đó.
     */
    @Query(value = """
            select p.* from payslips p
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
              and (:warningMode = 'ALL' or (:warningMode = 'ONLY' and p.warnings <> cast('[]' as jsonb))
                   or (:warningMode = 'NONE' and p.warnings = cast('[]' as jsonb)))
            order by p.employee_id
            """, countQuery = """
            select count(*) from payslips p
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
              and (:warningMode = 'ALL' or (:warningMode = 'ONLY' and p.warnings <> cast('[]' as jsonb))
                   or (:warningMode = 'NONE' and p.warnings = cast('[]' as jsonb)))
            """, nativeQuery = true)
    Page<Payslip> sheet(UUID periodId, boolean allOffices, UUID officeId, boolean allEmployees,
                        Collection<UUID> employeeIds, String warningMode, Pageable pageable);

    @Query(value = """
            select count(*) as lines, coalesce(sum(p.gross), 0) as gross, coalesce(sum(p.si_employee), 0) as si,
                   coalesce(sum(p.pit), 0) as pit, coalesce(sum(p.net), 0) as net
            from payslips p
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
              and (:warningMode = 'ALL' or (:warningMode = 'ONLY' and p.warnings <> cast('[]' as jsonb))
                   or (:warningMode = 'NONE' and p.warnings = cast('[]' as jsonb)))
            """, nativeQuery = true)
    SheetTotals sheetTotals(UUID periodId, boolean allOffices, UUID officeId, boolean allEmployees,
                            Collection<UUID> employeeIds, String warningMode);

    interface SheetTotals {
        long getLines();

        java.math.BigDecimal getGross();

        java.math.BigDecimal getSi();

        java.math.BigDecimal getPit();

        java.math.BigDecimal getNet();
    }
}
