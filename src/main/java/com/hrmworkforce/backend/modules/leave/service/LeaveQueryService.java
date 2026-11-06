package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.entity.LeaveType;
import com.hrmworkforce.backend.modules.leave.entity.RemoteWorkRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.repository.LeaveRequestRepository;
import com.hrmworkforce.backend.modules.leave.repository.LeaveTypeRepository;
import com.hrmworkforce.backend.modules.leave.repository.RemoteWorkRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Service public của module leave cho module khác (bảng công, sau này dashboard / gợi ý nhân sự).
 Không tự lọc phạm vi dữ liệu: module gọi tới đã kiểm tra quyền.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LeaveQueryService {

    private static final BigDecimal HALF = new BigDecimal("0.5");

    private final LeaveRequestRepository requestRepository;
    private final LeaveTypeRepository typeRepository;
    private final RemoteWorkRequestRepository remoteWorkRepository;

    /*
     Ngày nghỉ đã duyệt của từng người trong [from, to], theo ngày lịch (kể cả cuối tuần nằm trong khoảng đơn:
     bảng công xét loại ngày trước nên ngày nghỉ tuần / lễ không bị tính là nghỉ phép).
     */
    public Map<UUID, Map<LocalDate, LeaveDay>> approvedLeaveDays(Collection<UUID> employeeIds, LocalDate from,
                                                                LocalDate to) {
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        List<LeaveRequest> requests = requestRepository.findOverlapping(employeeIds, from, to,
                EnumSet.of(LeaveRequestStatus.APPROVED));
        if (requests.isEmpty()) {
            return Map.of();
        }
        Map<String, LeaveType> types = typeRepository.findAll().stream()
                .collect(Collectors.toMap(LeaveType::getCode, Function.identity()));
        Map<UUID, Map<LocalDate, LeaveDay>> result = new HashMap<>();
        for (LeaveRequest r : requests) {
            boolean paid = types.get(r.getLeaveTypeCode()).isPaid();
            boolean morning = r.getPart().coversMorning();
            boolean afternoon = r.getPart().coversAfternoon();
            BigDecimal units = !paid ? BigDecimal.ZERO : morning && afternoon ? BigDecimal.ONE : HALF;
            LocalDate first = r.getStartDate().isBefore(from) ? from : r.getStartDate();
            LocalDate last = r.getEndDate().isAfter(to) ? to : r.getEndDate();
            Map<LocalDate, LeaveDay> days = result.computeIfAbsent(r.getEmployeeId(), id -> new HashMap<>());
            for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
                LeaveDay add = new LeaveDay(day, morning, afternoon, units, r.getLeaveTypeCode());
                days.merge(day, add, LeaveQueryService::merge);
            }
        }
        return result;
    }

    // Buổi WFH đã duyệt của từng người trong [from, to]. Hai đơn nửa ngày cùng ngày gộp thành cả ngày.
    public Map<UUID, Map<LocalDate, LeavePart>> approvedRemoteDays(Collection<UUID> employeeIds, LocalDate from,
                                                                   LocalDate to) {
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Map<LocalDate, LeavePart>> result = new HashMap<>();
        for (RemoteWorkRequest r : remoteWorkRepository.findInRange(employeeIds, from, to,
                EnumSet.of(LeaveRequestStatus.APPROVED))) {
            result.computeIfAbsent(r.getEmployeeId(), id -> new HashMap<>())
                    .merge(r.getWorkDate(), r.getPart(), (a, b) -> LeavePart.FULL_DAY);
        }
        return result;
    }

    // Hai đơn nửa ngày cùng ngày (sáng + chiều): gộp thành nghỉ cả ngày, cộng phần có lương.
    private static LeaveDay merge(LeaveDay a, LeaveDay b) {
        return new LeaveDay(a.day(), a.morning() || b.morning(), a.afternoon() || b.afternoon(),
                a.paidUnits().add(b.paidUnits()).min(BigDecimal.ONE), a.leaveTypeCode());
    }
}
