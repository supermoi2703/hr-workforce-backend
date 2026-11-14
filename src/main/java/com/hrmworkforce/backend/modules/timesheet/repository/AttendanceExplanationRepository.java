package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.AttendanceExplanation;
import com.hrmworkforce.backend.modules.timesheet.enums.ExplanationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendanceExplanationRepository extends JpaRepository<AttendanceExplanation, UUID> {

    Optional<AttendanceExplanation> findFirstByEmployeeIdAndWorkDateAndStatus(UUID employeeId, LocalDate workDate,
                                                                              ExplanationStatus status);

    List<AttendanceExplanation> findByEmployeeIdAndWorkDateAndStatusAndCurrentTrue(UUID employeeId,
                                                                                   LocalDate workDate,
                                                                                   ExplanationStatus status);

    List<AttendanceExplanation> findTop50ByEmployeeIdOrderByCreatedAtDescIdDesc(UUID employeeId);

    // Hàng chờ HR: đơn đi đường HR (không có yêu cầu duyệt), cũ trước.
    List<AttendanceExplanation> findTop500ByStatusAndApprovalRequestIdIsNullOrderByWorkDateAscCreatedAtAscIdAsc(
            ExplanationStatus status);

    List<AttendanceExplanation> findTop500ByStatusAndApprovalRequestIdIsNullAndEmployeeIdInOrderByWorkDateAscCreatedAtAscIdAsc(
            ExplanationStatus status, Collection<UUID> employeeIds);

    // Đọc scalar để lấy khóa nhân viên mà không đưa entity vào bộ nhớ đệm của phiên trước khi giữ khóa.
    @Query("select e.employeeId from AttendanceExplanation e where e.id = :id")
    Optional<UUID> findEmployeeIdById(@Param("id") UUID id);
}
