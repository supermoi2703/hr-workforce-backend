package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetChangeLogRepository;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.repository.CrudRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Ghi vết bảng công (TS-42, TS-38). Viết từ đặc tả: mỗi lần giải trình / quyết định / sửa công là một dòng vết (ai, lúc
 nào, trước và sau, lý do, nguồn giờ); đổi quyết định là dòng mới, không ghi đè; recompute không ghi vết (đã chốt).
 */
@Transactional
class TimesheetChangeLogServiceIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private TimesheetChangeLogService service;
    @Autowired
    private TimesheetChangeLogRepository repository;
    @Autowired
    private TimesheetService timesheetService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private OrgTestData org;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID office;
    private UUID an;
    private UUID binh;
    private UUID hrUser;
    private LocalDate tuesday;

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        office = org.office("L" + tag.toUpperCase());
        User an1 = people.person("cl.an." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        User b = people.person("cl.binh." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        User hr = people.person("cl.hr." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        an = an1.getEmployeeId();
        binh = b.getEmployeeId();
        hrUser = hr.getId();
        tuesday = LocalDate.now(ZONE).minusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .plusDays(1);
    }

    @Test
    void appendStoresWhoWhenBeforeAfterReasonAndSources() {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", "MISSING_OUT");
        before.put("paid_units", null);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", "MISSING_OUT");
        after.put("paid_units", 0.5);
        UUID ref = UUID.randomUUID();

        TimesheetChangeLog saved = service.append(new Entry(an, tuesday, office, Action.DECISION_SET, hrUser, before,
                after, PaidUnitsSource.SCAN, PaidUnitsSource.HR_DECISION, "  Có mặt cả buổi sáng  ",
                "DECISION", ref));

        TimesheetChangeLog row = service.history(an, tuesday, tuesday).getFirst();
        assertThat(row.getId()).isEqualTo(saved.getId());
        assertThat(row.getEmployeeId()).isEqualTo(an);
        assertThat(row.getWorkDate()).isEqualTo(tuesday);
        assertThat(row.getOfficeId()).isEqualTo(office);
        assertThat(row.getAction()).isEqualTo(Action.DECISION_SET);
        assertThat(row.getActorUserId()).isEqualTo(hrUser);
        assertThat(row.getBeforeJson()).contains("status").contains("MISSING_OUT");
        assertThat(row.getAfterJson()).contains("0.5");
        assertThat(row.getTimeSourceBefore()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(row.getTimeSourceAfter()).isEqualTo(PaidUnitsSource.HR_DECISION);
        assertThat(row.getReason()).isEqualTo("Có mặt cả buổi sáng");
        assertThat(row.getRefType()).isEqualTo("DECISION");
        assertThat(row.getRefId()).isEqualTo(ref);
        assertThat(row.getCreatedAt()).isNotNull();
    }

    @Test
    void systemActorAndOptionalFieldsAreAllowed() {
        service.append(new Entry(an, tuesday, null, Action.EXPLAIN_REJECTED, null, null, null, null, null, null,
                null, null));

        TimesheetChangeLog row = service.history(an, tuesday, tuesday).getFirst();
        assertThat(row.getActorUserId()).isNull();
        assertThat(row.getBeforeJson()).isNull();
        assertThat(row.getReason()).isNull();
    }

    @Test
    void changingADecisionAddsALineAndKeepsTheOldOne() {
        service.append(entry(Action.DECISION_SET, "Quên chấm ra", Map.of("paid_units", 1)));
        service.append(entry(Action.DECISION_CHANGED, "Xem lại: về sớm", Map.of("paid_units", 0.5)));

        List<TimesheetChangeLog> history = service.history(an, tuesday, tuesday);

        assertThat(history).extracting(TimesheetChangeLog::getAction)
                .containsExactly(Action.DECISION_SET, Action.DECISION_CHANGED);
        assertThat(history.get(0).getReason()).isEqualTo("Quên chấm ra");
    }

    @Test
    void historyFiltersByEmployeeAndInclusiveDateRangeOrderedByDate() {
        LocalDate wednesday = tuesday.plusDays(1);
        LocalDate thursday = tuesday.plusDays(2);
        service.append(entry(an, thursday, Action.EXPLAIN_APPROVED, null));
        service.append(entry(an, tuesday, Action.EXPLAIN_SUBMIT, "Quên chấm"));
        service.append(entry(an, wednesday, Action.EXPLAIN_SUBMIT, "Quên chấm"));
        service.append(entry(binh, tuesday, Action.EXPLAIN_SUBMIT, "Quên chấm"));

        List<TimesheetChangeLog> history = service.history(an, tuesday, wednesday);

        assertThat(history).extracting(TimesheetChangeLog::getWorkDate).containsExactly(tuesday, wednesday);
        assertThat(history).allMatch(h -> h.getEmployeeId().equals(an));
        assertThat(service.history(binh, tuesday, thursday)).hasSize(1);
        assertThat(service.history(an, thursday, thursday)).hasSize(1);
    }

    @Test
    void reasonIsRequiredForExplanationDecisionAdjustAndIncident() {
        for (Action action : List.of(Action.EXPLAIN_SUBMIT, Action.DECISION_SET, Action.DECISION_CHANGED,
                Action.INCIDENT_CREATE, Action.MANUAL_ADJUST, Action.ADJUST_NEXT_PERIOD)) {
            assertThatThrownBy(() -> service.append(entry(action, "   ", null)))
                    .as(action.name()).isInstanceOf(BusinessException.class);
        }
        // Các hành động còn lại không bắt buộc lý do (duyệt, từ chối, rút, hủy sự cố).
        service.append(entry(Action.EXPLAIN_APPROVED, null, null));
        assertThat(service.history(an, tuesday, tuesday)).hasSize(1);
    }

    @Test
    void reasonLongerThanLimitIsRejected() {
        assertThatThrownBy(() -> service.append(entry(Action.DECISION_SET, "x".repeat(1001), null)))
                .isInstanceOf(BusinessException.class);
        service.append(entry(Action.DECISION_SET, "x".repeat(1000), null));
    }

    @Test
    void invalidRangeIsRejected() {
        assertThatThrownBy(() -> service.history(an, tuesday, tuesday.minusDays(1)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void logHasNoUpdateOrDeletePath() {
        assertThat(CrudRepository.class.isAssignableFrom(TimesheetChangeLogRepository.class)).isFalse();
        assertThat(repository.getClass().getMethods()).noneMatch(m -> m.getName().startsWith("delete"));
    }

    @Test
    void recomputeDoesNotWriteTheLog() {
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')""", an, office, tuesday,
                Timestamp.from(tuesday.atTime(8, 30).atZone(ZONE).toInstant()));
        service.append(entry(Action.DECISION_SET, "Quên chấm ra", null));
        // Đọc qua JPA để đẩy dòng vừa thêm xuống DB trước khi đếm bằng JDBC.
        assertThat(service.history(an, tuesday, tuesday)).hasSize(1);

        timesheetService.recompute(an, tuesday);

        assertThat(jdbc.queryForObject("select count(*) from timesheet_change_log where employee_id = ?",
                Integer.class, an)).isEqualTo(1);
    }

    private Entry entry(Action action, String reason, Map<String, Object> after) {
        return new Entry(an, tuesday, office, action, hrUser, null, after, null, null, reason, null, null);
    }

    private Entry entry(UUID employee, LocalDate day, Action action, String reason) {
        return new Entry(employee, day, office, action, hrUser, null, null, null, null, reason, null, null);
    }
}
