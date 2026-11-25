package com.hrmworkforce.backend.modules.attendance.repository;

import com.hrmworkforce.backend.modules.attendance.dto.DailyPunches;
import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendancePunchRepository extends JpaRepository<AttendancePunch, UUID> {

    @Query("select p.employeeId from AttendancePunch p where p.photoFileId = :photoId")
    Optional<UUID> employeeOfPhoto(@Param("photoId") UUID photoId);

    @Query("select distinct p.officeId from AttendancePunch p where p.photoFileId is not null")
    List<UUID> officesWithPhotos();

    // So sánh với cả những lần chấm thiếu ảnh để xác định đúng lần đầu / cuối.
    @Query(value = """
            select p.* from attendance_punches p
            where p.office_id is not distinct from cast(:officeId as uuid)
              and p.work_date < :today and p.photo_file_id is not null
              and (cast(:afterId as uuid) is null or p.id > :afterId)
              and (p.work_date < :cutoff or (
                  exists (select 1 from attendance_punches earlier
                          where earlier.employee_id = p.employee_id and earlier.work_date = p.work_date
                            and (earlier.punched_at, earlier.id) < (p.punched_at, p.id))
                  and exists (select 1 from attendance_punches later
                              where later.employee_id = p.employee_id and later.work_date = p.work_date
                                and (later.punched_at, later.id) > (p.punched_at, p.id))))
            order by p.id limit :batchSize for update of p skip locked
            """, nativeQuery = true)
    List<AttendancePunch> lockPhotosToClean(@Param("officeId") UUID officeId, @Param("today") LocalDate today,
            @Param("cutoff") LocalDate cutoff, @Param("afterId") UUID afterId, @Param("batchSize") int batchSize);

    Optional<AttendancePunch> findTopByEmployeeIdOrderByPunchedAtDesc(UUID employeeId);

    Page<AttendancePunch> findByWorkDateBetween(LocalDate from, LocalDate to, Pageable pageable);

    Page<AttendancePunch> findByEmployeeIdInAndWorkDateBetween(Collection<UUID> employeeIds, LocalDate from,
                                                               LocalDate to, Pageable pageable);

    @Query("""
            select new com.hrmworkforce.backend.modules.attendance.dto.DailyPunches(
                p.employeeId, p.workDate, min(p.punchedAt), max(p.punchedAt), count(p),
                sum(case when p.source = com.hrmworkforce.backend.modules.attendance.enums.PunchSource.WEB
                    then 1L else 0L end))
            from AttendancePunch p
            where p.employeeId in :employeeIds and p.workDate between :from and :to
            group by p.employeeId, p.workDate
            """)
    List<DailyPunches> summarizeByDay(@Param("employeeIds") Collection<UUID> employeeIds,
                                      @Param("from") LocalDate from, @Param("to") LocalDate to);

    List<AttendancePunch> findByEmployeeIdAndWorkDateOrderByPunchedAtAsc(UUID employeeId, LocalDate workDate);

    List<AttendancePunch> findByEmployeeIdAndPunchedAtGreaterThanEqualAndPunchedAtLessThanOrderByPunchedAtAsc(
            UUID employeeId, Instant from, Instant to);
}
