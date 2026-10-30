package com.hrmworkforce.backend.modules.calendar.dto;

import com.hrmworkforce.backend.modules.calendar.entity.CalendarSpecialDay;
import com.hrmworkforce.backend.modules.calendar.enums.SpecialDayKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

public final class SpecialDayDtos {

    private SpecialDayDtos() {
    }

    // officeId null = áp dụng mọi văn phòng.
    public record SpecialDayRequest(UUID officeId, @NotNull LocalDate day, @NotNull SpecialDayKind kind,
                                    @NotBlank @Size(max = 100) String name) {
    }

    public record SpecialDayResponse(UUID id, UUID officeId, LocalDate day, SpecialDayKind kind, String name) {

        public static SpecialDayResponse of(CalendarSpecialDay day) {
            return new SpecialDayResponse(day.getId(), day.getOfficeId(), day.getDay(), day.getKind(), day.getName());
        }
    }
}
