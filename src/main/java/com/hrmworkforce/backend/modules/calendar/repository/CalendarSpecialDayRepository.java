package com.hrmworkforce.backend.modules.calendar.repository;

import com.hrmworkforce.backend.modules.calendar.entity.CalendarSpecialDay;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface CalendarSpecialDayRepository extends JpaRepository<CalendarSpecialDay, UUID> {

    // Dòng chung (office_id null) và dòng của văn phòng; officeId null = chỉ dòng chung.
    @Query("""
            select d from CalendarSpecialDay d
            where d.day between :from and :to and (d.officeId is null or d.officeId = :officeId)
            order by d.day
            """)
    List<CalendarSpecialDay> findApplicable(@Param("officeId") UUID officeId, @Param("from") LocalDate from,
                                            @Param("to") LocalDate to);

    @Query("""
            select d from CalendarSpecialDay d
            where d.day between :from and :to and (:officeId is null or d.officeId is null or d.officeId = :officeId)
            order by d.day, d.officeId
            """)
    List<CalendarSpecialDay> search(@Param("officeId") UUID officeId, @Param("from") LocalDate from,
                                    @Param("to") LocalDate to);

    boolean existsByOfficeIdAndDay(UUID officeId, LocalDate day);

    boolean existsByOfficeIdIsNullAndDay(LocalDate day);
}
