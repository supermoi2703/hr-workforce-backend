package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentResponse;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceIncidentService;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetAdjustmentService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodGuard;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class TimesheetAdjustmentIncidentIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final YearMonth MONTH = YearMonth.now(ZONE).minusMonths(2);
    private static final LocalDate DAY = MONTH.atDay(10).with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY));
    private static final YearMonth LOCKED = MONTH.minusMonths(1);
    private static final String ADJUSTMENTS = "/api/timesheet-days/adjustments";
    private static final String INCIDENTS = "/api/attendance-incidents";

    @MockitoSpyBean private JdbcTemplate jdbc;
    @Autowired private TestApprovalPeople people;
    @Autowired private TestTokens tokens;
    @Autowired private OrgTestData org;
    @Autowired private RoleRepository roles;
    @Autowired private UserRepository users;
    @Autowired private UserDirectoryService userDirectory;
    @Autowired private JsonMapper json;
    @Autowired private EntityManager entityManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private TimesheetAdjustmentService adjustments;
    @Autowired private AttendanceIncidentService incidents;
    @Autowired private MissingOutDecisionService decisions;
    @Autowired private TimesheetService sheets;
    @Autowired private TimesheetQueryService query;
    @Autowired private TimesheetPeriodService periods;
    @Autowired private TimesheetOfficeClosingService officeClosings;
    @Autowired private TimesheetPeriodGuard guard;
    @Autowired private PolicySettings policy;

    private UUID hn;
    private UUID dn;
    private User an;
    private User cuc;
    private User chi;
    private User ha;
    private User dung;
    private User em;
    private User lan;
    private User admin;

    @BeforeEach
    void setup() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        hn = org.office("H" + tag.toUpperCase());
        dn = org.office("D" + tag.toUpperCase());
        an = people.person("t2.an." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        cuc = people.person("t2.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        chi = people.person("t2.chi." + tag + "@test.com", RoleCodes.HR, hn);
        ha = people.person("t2.ha." + tag + "@test.com", RoleCodes.HR, hn);
        dung = people.person("t2.dung." + tag + "@test.com", RoleCodes.HR, dn);
        em = people.person("t2.em." + tag + "@test.com", RoleCodes.EMPLOYEE, dn);
        lan = people.person("t2.lan." + tag + "@test.com", RoleCodes.HR, hn);
        lan.addRole(roles.findByCode("HR_COMPANY").orElseThrow());
        lan = users.saveAndFlush(lan);
        admin = people.person("t2.admin." + tag + "@test.com", RoleCodes.ADMIN, hn);
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    @Test
    @DisplayName("CK-70")
    void paidUnitsOverrideUpdatesSummaryAndWritesAudit() throws Exception {
        postAs(chi, ADJUSTMENTS, paid(an, DAY, "1", "  Confirmed by manager  ", null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.day.paidUnits").value(1.0))
                .andExpect(jsonPath("$.data.day.source").value("HR_ADJUST"))
                .andExpect(jsonPath("$.data.day.currentAdjustmentId").isString());
        entityManager.flush();
        assertThat(adjustmentCount(an)).isEqualTo(1);
        Map<String, Object> audit = jdbc.queryForMap("""
                select actor_user_id, reason, before_json ->> 'paid_units' as prior,
                       after_json ->> 'paid_units' as next, created_at
                from timesheet_change_log where employee_id = ? and action = 'MANUAL_ADJUST'
                """, an.getEmployeeId());
        assertThat(audit).containsEntry("actor_user_id", chi.getId()).containsEntry("reason", "Confirmed by manager");
        assertThat(new BigDecimal(audit.get("prior").toString())).isEqualByComparingTo("0");
        assertThat(new BigDecimal(audit.get("next").toString())).isEqualByComparingTo("1");
        assertThat(audit.get("created_at")).isNotNull();
        assertThat(query.summaryOf(List.of(an.getEmployeeId()), DAY, DAY).get(an.getEmployeeId()).paidUnits())
                .isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("CK-71")
    void blankReasonsLeaveNoRows() throws Exception {
        for (String reason : List.of("", " \t ")) {
            postAs(chi, ADJUSTMENTS, paid(an, DAY, "1", reason, null))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        }
        assertThat(adjustmentCount(an)).isZero();
        assertThat(logCount(an)).isZero();
    }

    @Test
    @DisplayName("CK-72")
    void selfAdjustmentIsForbiddenAtEveryScope() throws Exception {
        for (User user : List.of(chi, lan, admin)) {
            postAs(user, ADJUSTMENTS, paid(user, DAY, "1", "confirmed", null))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SELF_ADJUST_FORBIDDEN"));
        }
        postAs(ha, ADJUSTMENTS, paid(chi, DAY, "1", "confirmed", null)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("CK-73")
    void companyHrCoversBothOfficesAndOfficeHrCannotCrossScope() throws Exception {
        postAs(dung, ADJUSTMENTS, paid(an, DAY, "1", "confirmed", null)).andExpect(status().isNotFound());
        postAs(lan, ADJUSTMENTS, paid(an, DAY, "1", "confirmed", null)).andExpect(status().isCreated());
        postAs(lan, ADJUSTMENTS, paid(em, DAY, "1", "confirmed", null)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("CK-31, CK-74")
    void lockedPeriodRejectsAdjustments() throws Exception {
        lockDirectly(LOCKED);
        postAs(chi, ADJUSTMENTS, paid(an, LOCKED.atDay(20), "1", "confirmed", null))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PERIOD_LOCKED"));
        assertThat(adjustmentCount(an)).isZero();
        assertThat(logCount(an)).isZero();
    }

    @Test
    @DisplayName("CK-75, HI-1")
    void supersededAdjustmentRemainsAndHistoryIsScopedAndNewestFirst() throws Exception {
        AdjustmentResponse first = adjust(an, "1", "original", null);
        AdjustmentResponse next = adjust(an, "0.5", "replacement", first.adjustmentId());
        assertThat(next.day().paidUnits()).isEqualByComparingTo("0.5");
        assertThat(adjustmentCount(an)).isEqualTo(2);
        assertThat(jdbc.queryForMap("select is_current, superseded_by from timesheet_manual_adjustments where id = ?",
                first.adjustmentId())).containsEntry("is_current", false).containsEntry("superseded_by", next.adjustmentId());
        String path = "/api/timesheet-days/" + an.getEmployeeId() + "/" + DAY + "/history";
        String actor = userDirectory.displayNames(List.of(chi.getId())).get(chi.getId());
        for (User viewer : List.of(an, chi)) {
            mockMvc.perform(get(path).header("Authorization", tokens.bearer(viewer)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                    .andExpect(jsonPath("$.data[0].action").value("MANUAL_ADJUST"))
                    .andExpect(jsonPath("$.data[0].reason").value("replacement"))
                    .andExpect(jsonPath("$.data[0].actorName").value(actor))
                    .andExpect(jsonPath("$.data[0].before.paidUnits").value(1.0))
                    .andExpect(jsonPath("$.data[0].after.paidUnits").value(0.5))
                    .andExpect(jsonPath("$.data[1].reason").value("original"));
        }
        mockMvc.perform(get(path).header("Authorization", tokens.bearer(em))).andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", tokens.bearer(dung))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CK-76")
    void clearingReturnsToAutomaticAndRetainsItsConcurrencyToken() throws Exception {
        AdjustmentResponse first = adjust(an, "1", "original", null);
        JsonNode response = result(postAs(chi, ADJUSTMENTS, Map.of("employeeId", an.getEmployeeId(), "date", DAY,
                "clear", true, "reason", "restore scans", "currentAdjustmentId", first.adjustmentId()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.day.status").value("ABSENT"))
                .andExpect(jsonPath("$.data.day.paidUnits").value(0.0))
                .andExpect(jsonPath("$.data.day.source").value("SCAN")));
        UUID cleared = UUID.fromString(response.path("adjustmentId").asString());
        assertThat(adjustmentCount(an)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select cleared from timesheet_manual_adjustments where id = ?", Boolean.class,
                cleared)).isTrue();
        assertThat(query.daysOf(List.of(an.getEmployeeId()), DAY, DAY).get(an.getEmployeeId()).get(DAY)
                .currentAdjustmentId()).isEqualTo(cleared);
        postAs(chi, ADJUSTMENTS, paid(an, DAY, "1", "stale", first.adjustmentId()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADJUSTMENT_CONFLICT"));
        entityManager.flush();
        assertThat(logCount(an)).isEqualTo(2);
    }

    @Test
    @DisplayName("CK-77")
    void onlyPastWorkingDaysAreAdjustable() throws Exception {
        jdbc.update("insert into calendar_special_days (office_id, day, kind, name) values (?, ?, 'HOLIDAY', 'T2')",
                hn, DAY);
        LocalDate today = LocalDate.now(ZONE);
        for (LocalDate date : List.of(DAY, DAY.with(TemporalAdjusters.next(DayOfWeek.SUNDAY)), today, today.plusDays(2))) {
            postAs(chi, ADJUSTMENTS, paid(an, date, "1", "confirmed", null)).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("DAY_NOT_ADJUSTABLE"));
        }
        assertThat(adjustmentCount(an)).isZero();
    }

    @Test
    @DisplayName("CK-78, AD-1")
    void rejectsOutOfRangeUnitsAndMultipleOrMissingAdjustmentTypes() throws Exception {
        for (String units : List.of("1.3", "-0.1", "0.55")) {
            postAs(chi, ADJUSTMENTS, paid(an, DAY, units, "confirmed", null)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_PAID_UNITS"));
        }
        for (Map<String, Object> request : List.<Map<String, Object>>of(
                Map.of("employeeId", an.getEmployeeId(), "date", DAY, "reason", "confirmed"),
                Map.of("employeeId", an.getEmployeeId(), "date", DAY, "reason", "confirmed",
                        "paidUnits", BigDecimal.ONE, "clear", true))) {
            postAs(chi, ADJUSTMENTS, request).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_ADJUSTMENT"));
        }
        postAs(chi, ADJUSTMENTS, paid(an, DAY, "0.9", "confirmed", null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.day.paidUnits").value(0.9));
    }

    @Test
    @DisplayName("CK-79")
    void hoursUseOfficeZoneAndRecalculateAttendance() throws Exception {
        jdbc.update("insert into policy_values (policy_key, office_id, value, valid_from) values (?, ?, ?, ?)",
                "calendar.work_start", hn, "08:00", DAY);
        policy.evict();
        postAs(chi, ADJUSTMENTS, Map.of("employeeId", an.getEmployeeId(), "date", DAY, "checkIn", "08:30",
                "checkOut", "17:00", "reason", "confirmed"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.day.status").value("LATE"))
                .andExpect(jsonPath("$.data.day.lateMinutes").value(30))
                .andExpect(jsonPath("$.data.day.paidUnits").value(0.9))
                .andExpect(jsonPath("$.data.day.source").value("HR_ADJUST"))
                .andExpect(jsonPath("$.data.day.firstIn").value(at(DAY, "08:30").toInstant().toString()))
                .andExpect(jsonPath("$.data.day.lastOut").value(at(DAY, "17:00").toInstant().toString()));
    }

    @Test
    @DisplayName("CK-80")
    void manualAdjustmentWinsOverDecisionAndFlagsReview() {
        punch(an, hn, "08:20");
        people.login(chi);
        var decision = decisions.decide(new DecisionRequest(an.getEmployeeId(), DAY, DecisionChoice.FULL, "confirmed", null));
        AdjustmentResponse response = adjust(an, "0.5", "reviewed", null);
        assertThat(response.day().paidUnits()).isEqualByComparingTo("0.5");
        assertThat(response.day().source()).isEqualTo(PaidUnitsSource.HR_ADJUST);
        assertThat(response.day().needsReview()).isTrue();
        assertThat(jdbc.queryForObject("select is_current from timesheet_day_decisions where id = ?", Boolean.class,
                decision.decisionId())).isTrue();
    }

    @Test
    @DisplayName("CK-81")
    void manualUnitsRemoveMissingCheckoutFromQueueAndPermitLock() {
        punch(an, hn, "08:20");
        sheets.recompute(an.getEmployeeId(), DAY);
        people.login(chi);
        assertThat(decisions.pending(hn, DAY, DAY)).anyMatch(item -> item.employeeId().equals(an.getEmployeeId()));
        adjust(an, "1", "confirmed", null);
        assertThat(decisions.pending(hn, DAY, DAY)).isEmpty();
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periods.lock(MONTH.toString());
    }

    @Test
    @DisplayName("CK-82")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRequestsUsingSameTokenLeaveOneCurrentRow() throws Exception {
        boolean periodAlreadyExisted = Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from timesheet_periods where period_month = ?)
                """, Boolean.class, MONTH.atDay(1)));
        try {
            AdjustmentResponse initial = adjust(an, "1", "original", null);
            CountDownLatch go = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(concurrentAdjustment(chi, initial.adjustmentId(), go));
                var second = pool.submit(concurrentAdjustment(ha, initial.adjustmentId(), go));
                go.countDown();
                assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder("OK", "ADJUSTMENT_CONFLICT");
            }
            assertThat(adjustmentCount(an)).isEqualTo(2);
            assertThat(jdbc.queryForObject("""
                    select count(*) from timesheet_manual_adjustments where employee_id = ? and is_current
                    """, Integer.class, an.getEmployeeId())).isEqualTo(1);
            assertThat(logCount(an)).isEqualTo(2);
        } finally {
            jdbc.update("delete from timesheet_change_log where employee_id = ?", an.getEmployeeId());
            jdbc.update("delete from timesheet_days where employee_id = ?", an.getEmployeeId());
            jdbc.update("delete from timesheet_manual_adjustments where employee_id = ?", an.getEmployeeId());
            if (!periodAlreadyExisted) {
                jdbc.update("delete from timesheet_periods where period_month = ? and status = 'OPEN'",
                        MONTH.atDay(1));
            }
            for (User user : List.of(an, cuc, chi, ha, dung, em, lan, admin)) {
                jdbc.update("update users set status = 'DISABLED' where id = ?", user.getId());
            }
        }
    }

    @Test
    @DisplayName("IN-1, IN-2, IN-3")
    void incidentCreditsMissingPunchesInOfficeAndKeepsCompleteScans() throws Exception {
        punch(cuc, hn, "08:25");
        punch(cuc, hn, "17:40");
        sheets.recompute(em.getEmployeeId(), DAY);
        postAs(chi, INCIDENTS, incident(hn, DAY, "08:00", "17:30", "Power outage"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.affectedEmployees").value(5))
                .andExpect(jsonPath("$.data.affectedDays").value(5));
        assertThat(dayRow(an)).containsEntry("status", "INCIDENT").containsEntry("needs_review", true)
                .containsEntry("paid_units_source", "INCIDENT");
        assertThat((BigDecimal) dayRow(an).get("paid_units")).isEqualByComparingTo("1");
        assertThat(dayRow(em)).containsEntry("status", "ABSENT");
        assertThat(dayRow(cuc)).containsEntry("status", "WORK").containsEntry("paid_units_source", "SCAN");
        assertThat(logCount(an)).isEqualTo(1);
        assertThat(logCount(cuc)).isZero();
    }

    @Test
    @DisplayName("IN-4")
    void missingCheckoutIsCoveredByCheckoutOutageOnly() {
        punch(an, hn, "08:20");
        people.login(chi);
        incidents.create(create(hn, DAY, "08:00", "11:00", "Morning outage"));
        assertThat(dayRow(an)).containsEntry("status", "MISSING_OUT");
        incidents.create(create(hn, DAY, "16:00", "18:00", "Checkout outage"));
        assertThat(dayRow(an)).containsEntry("status", "INCIDENT");
        assertThat(decisions.pending(hn, DAY, DAY)).noneMatch(item -> item.employeeId().equals(an.getEmployeeId()));
    }

    @Test
    @DisplayName("IN-5")
    void cancellationRestoresDayAndListShowsCancelReason() throws Exception {
        JsonNode created = result(postAs(chi, INCIDENTS, incident(hn, DAY, "08:00", "17:30", "Power outage"))
                .andExpect(status().isCreated()));
        String id = created.path("id").asString();
        String cancel = INCIDENTS + "/" + id + "/cancel";
        postAs(chi, cancel, Map.of("reason", "   ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        postAs(chi, cancel, Map.of("reason", "false alarm")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED")).andExpect(jsonPath("$.data.affectedDays").value(6));
        assertThat(dayRow(an)).containsEntry("status", "ABSENT");
        assertThat(logCount(an)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select reason from timesheet_change_log where employee_id = ? and action = 'INCIDENT_CANCEL'
                """, String.class, an.getEmployeeId())).isEqualTo("false alarm");
        postAs(chi, cancel, Map.of("reason", "again")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_CANCELLED"));
        mockMvc.perform(get(INCIDENTS).param("month", MONTH.toString()).header("Authorization", tokens.bearer(chi)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].officeName").isString())
                .andExpect(jsonPath("$.data[0].createdByName").isString())
                .andExpect(jsonPath("$.data[0].cancelReason").value("false alarm"));
        mockMvc.perform(get(INCIDENTS).param("month", MONTH.toString()).param("officeId", dn.toString())
                        .header("Authorization", tokens.bearer(chi))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("IN-6")
    void invalidIncidentInputsAreRejected() throws Exception {
        postAs(chi, INCIDENTS, incident(hn, DAY, "08:00", "17:30", " ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        postAs(chi, INCIDENTS, incident(hn, DAY, "17:00", "17:00", "Power outage")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        postAs(chi, INCIDENTS, incident(hn, at(DAY, "08:00"), at(DAY.plusDays(4), "08:00"), "Power outage"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INCIDENT_TOO_LONG"));
        LocalDate tomorrow = LocalDate.now(ZONE).plusDays(1);
        postAs(chi, INCIDENTS, incident(hn, tomorrow, "08:00", "17:30", "Power outage"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        assertThat(incidentCount()).isZero();
    }

    @Test
    @DisplayName("IN-7, IN-8")
    void overlappingIncidentsAndUnauthorizedUsersAreRejected() throws Exception {
        postAs(dung, INCIDENTS, incident(hn, DAY, "08:00", "12:00", "Power outage"))
                .andExpect(status().isForbidden());
        postAs(an, INCIDENTS, incident(hn, DAY, "08:00", "12:00", "Power outage"))
                .andExpect(status().isForbidden());
        postAs(chi, INCIDENTS, incident(hn, DAY, "08:00", "12:00", "Power outage"))
                .andExpect(status().isCreated());
        postAs(chi, INCIDENTS, incident(hn, DAY, "11:00", "14:00", "Power outage"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INCIDENT_OVERLAP"));
        assertThat(incidentCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("CK-33, CK-34")
    void incidentWithAnyLockedDayIsRejectedAtomically() throws Exception {
        lockDirectly(LOCKED);
        postAs(chi, INCIDENTS, incident(hn, LOCKED.atDay(14), "08:00", "12:00", "Power outage"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PERIOD_LOCKED"));
        postAs(chi, INCIDENTS, incident(hn, at(LOCKED.atEndOfMonth(), "22:00"), at(MONTH.atDay(1), "02:00"),
                "Power outage")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PERIOD_LOCKED"));
        assertThat(incidentCount()).isZero();
        assertThat(logCount(an)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from timesheet_days where employee_id = ?",
                Integer.class, an.getEmployeeId())).isZero();
    }

    @Test
    @DisplayName("CK-22")
    void lockingPreservesIncidentAndAdjustmentAndRejectsCancellation() throws Exception {
        people.login(chi);
        UUID id = incidents.create(create(hn, DAY, "08:00", "17:30", "Power outage")).id();
        adjust(cuc, "0.5", "confirmed", null);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periods.lock(MONTH.toString());
        assertThat(dayRow(an)).containsEntry("status", "INCIDENT");
        assertThat(dayRow(cuc)).containsEntry("paid_units_source", "HR_ADJUST");
        postAs(chi, INCIDENTS + "/" + id + "/cancel", Map.of("reason", "false alarm"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PERIOD_LOCKED"));
        assertThat(jdbc.queryForObject("select status from attendance_incidents where id = ?", String.class, id))
                .isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("IN-9")
    void twoHundredEmployeesUseConstantNumberOfDatabaseCalls() {
        UUID largeOffice = org.office("T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        jdbc.update("""
                insert into employees (full_name, work_email, office_id, department_id, position_id, level,
                                       employment_type, status, hire_date)
                select 'T2 Employee ' || i, i || '.' || ? || '@test.com', ?, department_id, position_id, level,
                       employment_type, status, hire_date
                from employees cross join generate_series(1, 200) as series(i) where id = ?
                """, largeOffice.toString(), largeOffice, an.getEmployeeId());
        people.login(lan);
        guard.assertOpen(an.getEmployeeId(), DAY);
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            long smallStart = jdbcCalls() + statistics.getPrepareStatementCount();
            assertThat(incidents.create(create(dn, DAY, "08:00", "17:30", "Power outage")).affectedEmployees())
                    .isEqualTo(2);
            long largeStart = jdbcCalls() + statistics.getPrepareStatementCount();
            var large = incidents.create(create(largeOffice, DAY, "08:00", "17:30", "Power outage"));
            assertThat(large.affectedEmployees()).isEqualTo(200);
            assertThat(large.affectedDays()).isEqualTo(200);
            assertThat(jdbcCalls() + statistics.getPrepareStatementCount() - largeStart)
                    .isLessThanOrEqualTo(largeStart - smallStart);
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    private long jdbcCalls() {
        Set<String> commands = Set.of("query", "queryForObject", "update", "batchUpdate");
        return mockingDetails(jdbc).getInvocations().stream()
                .filter(invocation -> commands.contains(invocation.getMethod().getName())).count();
    }

    private AdjustmentResponse adjust(User target, String units, String reason, UUID currentId) {
        people.login(chi);
        return adjustments.adjust(new AdjustmentRequest(target.getEmployeeId(), DAY, new BigDecimal(units),
                null, null, null, reason, currentId));
    }

    private Callable<String> concurrentAdjustment(User hr, UUID current, CountDownLatch go) {
        return () -> {
            people.login(hr);
            try {
                assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                adjustments.adjust(new AdjustmentRequest(an.getEmployeeId(), DAY, new BigDecimal("0.5"), null,
                        null, null, "concurrent", current));
                return "OK";
            } catch (BusinessException e) {
                assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ADJUSTMENT_CONFLICT);
                return e.getErrorCode().name();
            } finally {
                people.logout();
            }
        };
    }

    private static Map<String, Object> paid(User target, LocalDate date, String units, String reason, UUID currentId) {
        if (currentId == null) {
            return Map.of("employeeId", target.getEmployeeId(), "date", date, "paidUnits", new BigDecimal(units),
                    "reason", reason);
        }
        return Map.of("employeeId", target.getEmployeeId(), "date", date, "paidUnits", new BigDecimal(units),
                "reason", reason, "currentAdjustmentId", currentId);
    }

    private static CreateRequest create(UUID officeId, LocalDate date, String start, String end, String reason) {
        return new CreateRequest(officeId, at(date, start), at(date, end), reason);
    }

    private static Map<String, Object> incident(UUID office, LocalDate date, String start, String end, String reason) {
        return incident(office, at(date, start), at(date, end), reason);
    }

    private static Map<String, Object> incident(UUID office, OffsetDateTime start, OffsetDateTime end, String reason) {
        return Map.of("officeId", office, "startAt", start.toString(), "endAt", end.toString(), "reason", reason);
    }

    private static OffsetDateTime at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(ZONE).toOffsetDateTime();
    }

    private ResultActions postAs(User user, String path, Object body) throws Exception {
        return mockMvc.perform(post(path).header("Authorization", tokens.bearer(user))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode result(ResultActions action) throws Exception {
        return json.readTree(action.andReturn().getResponse().getContentAsByteArray()).path("data");
    }

    private void punch(User employee, UUID officeId, String time) {
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')
                """, employee.getEmployeeId(), officeId, DAY, Timestamp.from(at(DAY, time).toInstant()));
    }

    private Map<String, Object> dayRow(User employee) {
        return jdbc.queryForMap("""
                select status, paid_units, paid_units_source, needs_review from timesheet_days
                where employee_id = ? and work_date = ?
                """, employee.getEmployeeId(), DAY);
    }

    private int adjustmentCount(User employee) {
        return jdbc.queryForObject("select count(*) from timesheet_manual_adjustments where employee_id = ?",
                Integer.class, employee.getEmployeeId());
    }

    private int logCount(User employee) {
        return jdbc.queryForObject("select count(*) from timesheet_change_log where employee_id = ?",
                Integer.class, employee.getEmployeeId());
    }

    private int incidentCount() {
        return jdbc.queryForObject("select count(*) from attendance_incidents where office_id = ?", Integer.class, hn);
    }

    private void lockDirectly(YearMonth month) {
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                on conflict (period_month) do update set status = 'LOCKED', locked_at = now(), locked_by = ?
                """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), lan.getId(), lan.getId());
    }
}
