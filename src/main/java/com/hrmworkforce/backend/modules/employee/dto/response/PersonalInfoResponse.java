package com.hrmworkforce.backend.modules.employee.dto.response;

import com.hrmworkforce.backend.modules.employee.enums.Gender;

import java.time.LocalDate;

public record PersonalInfoResponse(
        String phone,
        String personalEmail,
        LocalDate dateOfBirth,
        Gender gender,
        String address
) {
}
