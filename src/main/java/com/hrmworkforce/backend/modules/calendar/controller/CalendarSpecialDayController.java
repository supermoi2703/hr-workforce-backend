package com.hrmworkforce.backend.modules.calendar.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.calendar.dto.SpecialDayDtos.SpecialDayRequest;
import com.hrmworkforce.backend.modules.calendar.dto.SpecialDayDtos.SpecialDayResponse;
import com.hrmworkforce.backend.modules.calendar.service.CalendarSpecialDayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Office calendar")
@RestController
@RequestMapping("/api/calendar/special-days")
@RequiredArgsConstructor
public class CalendarSpecialDayController {

    private final CalendarSpecialDayService service;

    @Operation(summary = "Holidays and make-up working days in a date range (company-wide and per office)")
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<SpecialDayResponse>> search(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Also include rows of this office") @RequestParam(required = false) UUID officeId) {
        return ApiResponse.ok(service.search(officeId, from, to));
    }

    @Operation(summary = "Add a holiday or a make-up working day (officeId empty = every office)")
    @PostMapping
    @PreAuthorize("hasAuthority('calendar:manage')")
    public ApiResponse<SpecialDayResponse> create(@Valid @RequestBody SpecialDayRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "Remove a holiday or a make-up working day")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('calendar:manage')")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }
}
