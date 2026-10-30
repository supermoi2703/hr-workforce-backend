package com.hrmworkforce.backend.modules.calendar.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.calendar.dto.SpecialDayDtos.SpecialDayRequest;
import com.hrmworkforce.backend.modules.calendar.dto.SpecialDayDtos.SpecialDayResponse;
import com.hrmworkforce.backend.modules.calendar.entity.CalendarSpecialDay;
import com.hrmworkforce.backend.modules.calendar.repository.CalendarSpecialDayRepository;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/*
 HR nhập ngày lễ, nghỉ bù, làm bù mỗi năm theo thông báo của Nhà nước. Bảng công đọc lại khi xem nên thêm / xóa ngày
 là các ngày chưa khóa tự tính lại.
 */
@Service
@RequiredArgsConstructor
public class CalendarSpecialDayService {

    private static final int MAX_RANGE_DAYS = 400;

    private final CalendarSpecialDayRepository repository;
    private final OrgQueryService orgQueryService;

    @Transactional(readOnly = true)
    public List<SpecialDayResponse> search(UUID officeId, LocalDate from, LocalDate to) {
        if (to.isBefore(from) || from.plusDays(MAX_RANGE_DAYS).isBefore(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Date range must be valid and at most %d days".formatted(MAX_RANGE_DAYS));
        }
        return repository.search(officeId, from, to).stream().map(SpecialDayResponse::of).toList();
    }

    @Transactional
    public SpecialDayResponse create(SpecialDayRequest request) {
        if (request.officeId() != null && !orgQueryService.officeExists(request.officeId())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Office does not exist");
        }
        boolean exists = request.officeId() == null
                ? repository.existsByOfficeIdIsNullAndDay(request.day())
                : repository.existsByOfficeIdAndDay(request.officeId(), request.day());
        if (exists) {
            throw new BusinessException(ErrorCode.CALENDAR_DAY_EXISTS);
        }
        CalendarSpecialDay day = new CalendarSpecialDay();
        day.setOfficeId(request.officeId());
        day.setDay(request.day());
        day.setKind(request.kind());
        day.setName(request.name().strip());
        return SpecialDayResponse.of(repository.save(day));
    }

    @Transactional
    public void delete(UUID id) {
        CalendarSpecialDay day = repository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Special day not found"));
        repository.delete(day);
    }
}
