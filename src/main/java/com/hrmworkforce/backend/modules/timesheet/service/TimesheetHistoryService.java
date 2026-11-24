package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.HistoryItem;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.HistorySnapshot;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TimesheetHistoryService {

    private static final String MANAGE = MissingOutDecisionService.MANAGE_PERMISSION;

    private final TimesheetChangeLogService changeLogService;
    private final UserDirectoryService userDirectoryService;
    private final EmployeeQueryService employeeQueryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final JsonMapper jsonMapper;

    @Transactional(readOnly = true)
    public List<HistoryItem> history(UUID employeeId, LocalDate date) {
        var user = currentUserProvider.require();
        if (user.employee().filter(employeeId::equals).isEmpty()
                && (!user.hasPermission(MANAGE) || !dataScopeService.canAccessEmployee(MANAGE, employeeId))) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (employeeQueryService.findById(employeeId).isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        List<TimesheetChangeLog> rows = changeLogService.history(employeeId, date, date);
        Map<UUID, String> names = userDirectoryService.displayNames(rows.stream().map(TimesheetChangeLog::getActorUserId)
                .filter(Objects::nonNull).distinct().toList());
        return rows.reversed().stream().map(row -> new HistoryItem(row.getCreatedAt(), row.getAction(),
                row.getActorUserId() == null ? null : names.get(row.getActorUserId()), row.getReason(),
                snapshot(row.getBeforeJson()), snapshot(row.getAfterJson()))).toList();
    }

    private HistorySnapshot snapshot(String json) {
        if (json == null) {
            return null;
        }
        JsonNode node = jsonMapper.readTree(json);
        JsonNode units = node.path("paid_units");
        JsonNode late = node.path("late_minutes");
        return new HistorySnapshot(node.path("status").asString(null), units.isNumber() ? units.decimalValue() : null,
                instant(node.path("first_in")), instant(node.path("last_out")), late.isNumber() ? late.intValue() : null);
    }

    private static Instant instant(JsonNode node) {
        String value = node.asString(null);
        return value == null ? null : Instant.parse(value);
    }
}
