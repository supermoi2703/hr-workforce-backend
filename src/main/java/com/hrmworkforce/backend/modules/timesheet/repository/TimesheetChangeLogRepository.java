package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import org.springframework.data.repository.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/*
 Chỉ thêm và đọc: cố ý không kế thừa CrudRepository / JpaRepository để không có delete (vết không sửa, không xóa).
 */
public interface TimesheetChangeLogRepository extends Repository<TimesheetChangeLog, UUID> {

    TimesheetChangeLog save(TimesheetChangeLog entry);

    // Cũ trước, mới sau; cùng thời điểm thì theo id (UUID v7 tăng theo thứ tự tạo).
    List<TimesheetChangeLog> findByEmployeeIdAndWorkDateBetweenOrderByWorkDateAscCreatedAtAscIdAsc(
            UUID employeeId, LocalDate from, LocalDate to);
}
