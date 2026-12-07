package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.modules.worklog.repository.WorklogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Giờ đã log cho module khác (dashboard: tỷ lệ sử dụng thực tế). Chỉ đọc, tính mọi dòng log (chưa có nộp / duyệt, 3.15).
 Không tự kiểm quyền: người gọi đã lọc tập người được xem.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorklogQueryService {

    private static final int CHUNK = 1000;

    private final WorklogRepository worklogRepository;

    /** Tổng phút log của từng người trong [from, to]. Người không log trong khoảng thì không có trong map. */
    public Map<UUID, Integer> loggedMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        Map<UUID, Integer> result = new HashMap<>();
        List<UUID> ids = new ArrayList<>(employeeIds);
        for (int i = 0; i < ids.size(); i += CHUNK) {
            for (WorklogRepository.EmployeeMinutes row : worklogRepository.sumMinutesByEmployee(
                    ids.subList(i, Math.min(ids.size(), i + CHUNK)), from, to)) {
                result.merge(row.getEmployeeId(), row.getMinutes().intValue(), Integer::sum);
            }
        }
        return result;
    }
}
