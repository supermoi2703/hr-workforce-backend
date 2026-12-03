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
     warningType lọc theo mã cảnh báo (phiếu cũ lưu câu chữ có mã LEGACY).
     Sắp theo employee_id (uuid v7, ổn định); mã nhân viên nằm ở module khác nên không sắp theo đó.
     */
    @Query(value = """
            select p.* from payslips p
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
              and (:warningMode = 'ALL' or (:warningMode = 'ONLY' and p.warnings <> cast('[]' as jsonb))
                   or (:warningMode = 'NONE' and p.warnings = cast('[]' as jsonb)))
              and (:anyType = true or exists (select 1 from jsonb_array_elements(p.warnings) w
                   where (case when jsonb_typeof(w) = 'object' then w ->> 'code' else 'LEGACY' end) = :warningType))
            order by p.employee_id
            """, countQuery = """
            select count(*) from payslips p
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
              and (:warningMode = 'ALL' or (:warningMode = 'ONLY' and p.warnings <> cast('[]' as jsonb))
                   or (:warningMode = 'NONE' and p.warnings = cast('[]' as jsonb)))
              and (:anyType = true or exists (select 1 from jsonb_array_elements(p.warnings) w
                   where (case when jsonb_typeof(w) = 'object' then w ->> 'code' else 'LEGACY' end) = :warningType))
            """, nativeQuery = true)
    Page<Payslip> sheet(UUID periodId, boolean allOffices, UUID officeId, boolean allEmployees,
                        Collection<UUID> employeeIds, String warningMode, boolean anyType, String warningType,
                        Pageable pageable);

    @Query(value = """
            select count(*) as lines, coalesce(sum(p.gross), 0) as gross, coalesce(sum(p.si_employee), 0) as si,
                   coalesce(sum(p.pit), 0) as pit, coalesce(sum(p.net), 0) as net
            from payslips p
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
              and (:warningMode = 'ALL' or (:warningMode = 'ONLY' and p.warnings <> cast('[]' as jsonb))
                   or (:warningMode = 'NONE' and p.warnings = cast('[]' as jsonb)))
              and (:anyType = true or exists (select 1 from jsonb_array_elements(p.warnings) w
                   where (case when jsonb_typeof(w) = 'object' then w ->> 'code' else 'LEGACY' end) = :warningType))
            """, nativeQuery = true)
    SheetTotals sheetTotals(UUID periodId, boolean allOffices, UUID officeId, boolean allEmployees,
                            Collection<UUID> employeeIds, String warningMode, boolean anyType, String warningType);

    // Đếm số phiếu theo mã cảnh báo (phiếu cũ lưu câu chữ tính là LEGACY); một phiếu chỉ đếm một lần cho mỗi mã.
    @Query(value = """
            select case when jsonb_typeof(w.value) = 'object' then w.value ->> 'code' else 'LEGACY' end as code,
                   count(distinct p.id) as cnt
            from payslips p cross join lateral jsonb_array_elements(p.warnings) as w(value)
            where p.period_id = :periodId
              and (:allOffices = true or p.office_id = :officeId)
              and (:allEmployees = true or p.employee_id in (:employeeIds))
            group by 1
            order by 1
            """, nativeQuery = true)
    List<WarningCount> warningCounts(UUID periodId, boolean allOffices, UUID officeId, boolean allEmployees,
                                     Collection<UUID> employeeIds);

    @Query("select count(p) from Payslip p where p.periodId = :periodId and "
            + "(:allOffices = true or p.officeId = :officeId) and "
            + "(:allEmployees = true or p.employeeId in :employeeIds)")
    long countScoped(UUID periodId, boolean allOffices, UUID officeId, boolean allEmployees,
                     Collection<UUID> employeeIds);

    // Tổng theo văn phòng của cả kỳ (một truy vấn group by, không nạp phiếu).
    @Query(value = """
            select p.office_id as office, count(*) as employees, coalesce(sum(p.net), 0) as net
            from payslips p where p.period_id = :periodId group by p.office_id
            """, nativeQuery = true)
    List<OfficeTotals> officeTotals(UUID periodId);

    // Tổng Gross theo tháng của các kỳ đã phát hành (PUBLISHED, CLOSED), chỉ tính phiếu của các nhân viên được truyền vào.
    @Query(value = """
            select to_char(pp.period_month, 'YYYY-MM') as month, sum(p.gross) as amount
            from payslips p join payroll_periods pp on pp.id = p.period_id
            where pp.status in ('PUBLISHED', 'CLOSED') and pp.period_month between :from and :to
              and p.employee_id in (:employeeIds)
            group by pp.period_month
            """, nativeQuery = true)
    List<MonthAmount> publishedGrossByMonth(Collection<UUID> employeeIds, java.time.LocalDate from,
                                            java.time.LocalDate to);

    // Net của phiếu mới nhất trong các kỳ đã phát hành (phiếu chưa phát hành thì chủ phiếu chưa được thấy).
    @Query(value = """
            select to_char(pp.period_month, 'YYYY-MM') as month, p.net as amount
            from payslips p join payroll_periods pp on pp.id = p.period_id
            where p.employee_id = :employeeId and pp.status in ('PUBLISHED', 'CLOSED')
            order by pp.period_month desc limit 1
            """, nativeQuery = true)
    Optional<MonthAmount> latestPublishedNet(UUID employeeId);

    interface MonthAmount {
        String getMonth();

        java.math.BigDecimal getAmount();
    }

    interface OfficeTotals {
        UUID getOffice();

        long getEmployees();

        java.math.BigDecimal getNet();
    }

    interface WarningCount {
        String getCode();

        long getCnt();
    }

    interface SheetTotals {
        long getLines();

        java.math.BigDecimal getGross();

        java.math.BigDecimal getSi();

        java.math.BigDecimal getPit();

        java.math.BigDecimal getNet();
    }
}
