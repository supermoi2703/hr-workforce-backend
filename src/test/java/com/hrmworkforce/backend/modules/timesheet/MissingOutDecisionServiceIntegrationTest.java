package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.BatchItemResult;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.PendingDecisionDay;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 HR quyết công ngày thiếu giờ ra, trên DB thật. Viết từ đặc tả (TS-08, 25, 35..38, 43, Q2, Q6, Q9, Q10) và kịch bản
 kich-ban-giai-trinh-cong.md (mã KG-xx), không từ hành vi của code. Văn phòng HN: An, Cúc (EMPLOYEE), Bình (MANAGER),
 Chi, Hà (HR), Admin; văn phòng ĐN: Dũng (HR), Em (EMPLOYEE); Lan là HR + HR_COMPANY. Giờ làm mặc định 8:30-17:30,
 ngày MISSING_OUT là một lần chấm 8:40 (muộn 10 phút) ở tuần trước. Ngày dựng bằng lần chấm thật rồi recompute.
 Cả lớp @Transactional (rollback); riêng ca đồng thời chạy ngoài giao dịch của test để hai luồng thấy nhau.
 */
@Transactional
class MissingOutDecisionServiceIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MissingOutDecisionService service;
    @Autowired
    private TimesheetService timesheetService;
    @Autowired
    private TimesheetQueryService queryService;
    @Autowired
    private TimesheetChangeLogService changeLog;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private OrgTestData org;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper jsonMapper;

    private UUID hn;
    private UUID dn;
    private User an;
    private User cuc;
    private User binh;
    private User chi;
    private User ha;
    private User dung;
    private User em;
    private User lan;
    private User admin;
    private LocalDate tuesday;
    private LocalDate wednesday;
    private LocalDate thursday;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        hn = org.office("H" + tag.toUpperCase());
        dn = org.office("D" + tag.toUpperCase());
        an = people.person("md.an." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        cuc = people.person("md.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        binh = people.person("md.binh." + tag + "@test.com", RoleCodes.MANAGER, hn);
        chi = people.person("md.chi." + tag + "@test.com", RoleCodes.HR, hn);
        ha = people.person("md.ha." + tag + "@test.com", RoleCodes.HR, hn);
        dung = people.person("md.dung." + tag + "@test.com", RoleCodes.HR, dn);
        em = people.person("md.em." + tag + "@test.com", RoleCodes.EMPLOYEE, dn);
        lan = people.person("md.lan." + tag + "@test.com", RoleCodes.HR, hn);
        lan.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        lan = userRepository.saveAndFlush(lan);
        admin = people.person("md.admin." + tag + "@test.com", RoleCodes.ADMIN, hn);
        tuesday = LocalDate.now(ZONE).minusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .plusDays(1);
        wednesday = tuesday.plusDays(1);
        thursday = tuesday.plusDays(2);
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    // ===== (b) quyết ĐỦ / NỬA / 0 kèm lý do (KG-30, 31, 32, 72) =====

    @Test
    void kg30_fullDecisionPaysOneAndKeepsLateMinutes() {
        missingOut(an, tuesday);
        people.login(chi);

        DecisionResponse r = service.decide(request(an, tuesday, DecisionChoice.FULL, "xác nhận qua camera"));

        assertThat(r.paidUnits()).isEqualByComparingTo("1");
        assertThat(r.choice()).isEqualTo(DecisionChoice.FULL);
        Map<String, Object> row = row(an, tuesday);
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("1");
        assertThat(row.get("paid_units_source")).isEqualTo("HR_DECISION");
        assertThat(row.get("decision_id")).isEqualTo(r.decisionId());
        assertThat(row.get("late_minutes")).isEqualTo(10);
    }

    @Test
    void kg31_halfDecisionPaysHalf() {
        missingOut(an, tuesday);
        people.login(chi);

        service.decide(request(an, tuesday, DecisionChoice.HALF, "chỉ làm buổi sáng"));

        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("0.5");
        assertThat(row(an, tuesday).get("late_minutes")).isEqualTo(10);
    }

    @Test
    void kg32_zeroDecisionIsZeroNotWaiting() {
        missingOut(an, tuesday);
        people.login(chi);

        service.decide(request(an, tuesday, DecisionChoice.ZERO, "không có minh chứng"));

        assertThat(row(an, tuesday).get("paid_units")).isNotNull();
        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("0");
    }

    @Test
    void kg72_firstDecisionLeavesOneChangeLogLine() {
        missingOut(an, tuesday);
        people.login(chi);

        DecisionResponse r = service.decide(request(an, tuesday, DecisionChoice.FULL, "xem log chấm"));

        List<TimesheetChangeLog> log = changeLog.history(an.getEmployeeId(), tuesday, tuesday);
        assertThat(log).hasSize(1);
        TimesheetChangeLog line = log.getFirst();
        assertThat(line.getAction()).isEqualTo(Action.DECISION_SET);
        assertThat(line.getActorUserId()).isEqualTo(chi.getId());
        assertThat(line.getReason()).isEqualTo("xem log chấm");
        assertThat(line.getRefId()).isEqualTo(r.decisionId());
        assertThat(line.getTimeSourceBefore().name()).isEqualTo("SCAN");
        assertThat(line.getTimeSourceAfter().name()).isEqualTo("HR_DECISION");
        JsonNode before = json(line.getBeforeJson());
        JsonNode after = json(line.getAfterJson());
        assertThat(before.get("status").asString()).isEqualTo("MISSING_OUT");
        assertThat(before.get("paid_units").isNull()).isTrue();
        assertThat(after.get("paid_units").decimalValue()).isEqualByComparingTo("1");
    }

    @Test
    void noExplanationIsRecordedWhenTheEmployeeDidNotExplain() {
        missingOut(an, tuesday);
        people.login(chi);

        service.decide(request(an, tuesday, DecisionChoice.HALF, "xem log chấm"));

        Map<String, Object> decision = jdbc.queryForMap(
                "select no_explanation, explanation_id from timesheet_day_decisions where employee_id = ?",
                an.getEmployeeId());
        assertThat(decision.get("no_explanation")).isEqualTo(true);
        assertThat(decision.get("explanation_id")).isNull();
    }

    // ===== lý do bắt buộc, ngày không phải MISSING_OUT (KG-33, 45, 46, 74) =====

    @Test
    void kg33_blankReasonIsRejectedAndNothingIsWritten() {
        missingOut(an, tuesday);
        people.login(chi);

        for (String reason : new String[]{"", "   ", null}) {
            assertThatThrownBy(() -> service.decide(request(an, tuesday, DecisionChoice.FULL, reason)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        }

        assertStillWaiting(an, tuesday);
    }

    @Test
    void kg45_workAndAbsentDaysCannotBeDecided() {
        punch(cuc, wednesday, "08:30:00");
        punch(cuc, wednesday, "17:30:00");
        timesheetService.recompute(cuc.getEmployeeId(), wednesday);
        timesheetService.recompute(cuc.getEmployeeId(), thursday);
        assertThat(row(cuc, wednesday).get("status")).isEqualTo("WORK");
        assertThat(row(cuc, thursday).get("status")).isEqualTo("ABSENT");
        people.login(chi);

        for (LocalDate day : List.of(wednesday, thursday)) {
            assertThatThrownBy(() -> service.decide(request(cuc, day, DecisionChoice.FULL, "thử")))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        }

        assertThat(count("timesheet_day_decisions", cuc)).isZero();
        assertThat(changeLog.history(cuc.getEmployeeId(), wednesday, thursday)).isEmpty();
    }

    @Test
    void kg46_todayIsNotMissingOutYet() {
        LocalDate today = LocalDate.now(ZONE);
        punch(an, today, "08:30:00");
        timesheetService.recompute(an.getEmployeeId(), today);
        people.login(chi);

        assertThatThrownBy(() -> service.decide(request(an, today, DecisionChoice.FULL, "thử")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThat(count("timesheet_day_decisions", an)).isZero();
    }

    @Test
    void missingParametersAreValidationErrors() {
        people.login(chi);

        assertThatThrownBy(() -> service.decide(new DecisionRequest(null, tuesday, DecisionChoice.FULL, "x", null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.decide(new DecisionRequest(an.getEmployeeId(), null, DecisionChoice.FULL, "x",
                null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, null, "x", null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.decideBatch(List.of())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.decideBatch(null)).isInstanceOf(BusinessException.class);
    }

    // ===== (e) công tâm (KG-34, 35, 52) =====

    @Test
    void kg34_hrCannotDecideTheirOwnDay() {
        missingOut(chi, tuesday);
        people.login(chi);

        assertThatThrownBy(() -> service.decide(request(chi, tuesday, DecisionChoice.FULL, "tự quyết")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);

        assertStillWaiting(chi, tuesday);
    }

    @Test
    void kg35_anotherHrOfTheSameOfficeDecidesForHr() {
        missingOut(chi, tuesday);
        people.login(ha);

        service.decide(request(chi, tuesday, DecisionChoice.FULL, "HR khác quyết"));

        assertThat((BigDecimal) row(chi, tuesday).get("paid_units")).isEqualByComparingTo("1");
    }

    @Test
    void companyHrAndAdminCannotDecideTheirOwnDayEither() {
        missingOut(lan, tuesday);
        missingOut(admin, tuesday);

        people.login(lan);
        assertThatThrownBy(() -> service.decide(request(lan, tuesday, DecisionChoice.FULL, "tự quyết")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        people.login(admin);
        assertThatThrownBy(() -> service.decide(request(admin, tuesday, DecisionChoice.FULL, "tự quyết")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
    }

    // ===== phạm vi dữ liệu và quyền (KG-36, 37, 38, 81, 82) =====

    @Test
    void kg36_hrOfAnotherOfficeIsRejected() {
        missingOut(an, tuesday);
        people.login(dung);

        assertThatThrownBy(() -> service.decide(request(an, tuesday, DecisionChoice.FULL, "khác văn phòng")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);

        assertStillWaiting(an, tuesday);
    }

    @Test
    void kg37_companyHrDecidesInEveryOffice() {
        missingOut(an, tuesday);
        missingOut(em, tuesday);
        people.login(lan);

        service.decide(request(an, tuesday, DecisionChoice.FULL, "toàn công ty"));
        service.decide(request(em, tuesday, DecisionChoice.HALF, "toàn công ty"));

        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("1");
        assertThat((BigDecimal) row(em, tuesday).get("paid_units")).isEqualByComparingTo("0.5");
    }

    @Test
    void kg38_adminDecides() {
        missingOut(an, tuesday);
        people.login(admin);

        service.decide(request(an, tuesday, DecisionChoice.ZERO, "admin"));

        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("0");
    }

    @Test
    void kg81_82_employeeAndManagerWithoutThePermissionGet403() {
        missingOut(an, tuesday);
        for (User caller : List.of(an, binh)) {
            people.login(caller);
            assertThatThrownBy(() -> service.decide(request(an, tuesday, DecisionChoice.FULL, "không quyền")))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
            assertThatThrownBy(() -> service.decideBatch(List.of(request(an, tuesday, DecisionChoice.FULL, "x"))))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.pending(null, null, null)).isInstanceOf(BusinessException.class);
        }
        assertStillWaiting(an, tuesday);
    }

    // ===== (c) đổi quyết định = dòng mới (KG-41, 73) =====

    @Test
    void kg41_73_changingTheDecisionAddsRowsAndKeepsTheOldOnes() {
        missingOut(an, tuesday);
        people.login(chi);
        DecisionResponse first = service.decide(request(an, tuesday, DecisionChoice.FULL, "ĐỦ"));
        DecisionResponse second = service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, DecisionChoice.HALF,
                "xem lại camera", first.decisionId()));
        DecisionResponse third = service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, DecisionChoice.ZERO,
                "có thêm bằng chứng", second.decisionId()));

        assertThat(first.changed()).isFalse();
        assertThat(second.changed()).isTrue();
        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("0");
        assertThat(row(an, tuesday).get("decision_id")).isEqualTo(third.decisionId());
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, choice, is_current, superseded_by, reason from timesheet_day_decisions
                where employee_id = ? and work_date = ? order by created_at, id""", an.getEmployeeId(), tuesday);
        assertThat(rows).hasSize(3);
        assertThat(rows).extracting(m -> m.get("choice")).containsExactly("FULL", "HALF", "ZERO");
        assertThat(rows).extracting(m -> m.get("is_current")).containsExactly(false, false, true);
        assertThat(rows.get(0).get("superseded_by")).isEqualTo(second.decisionId());
        assertThat(rows.get(1).get("superseded_by")).isEqualTo(third.decisionId());
        assertThat(rows.get(2).get("superseded_by")).isNull();
        assertThat(rows.get(0).get("reason")).isEqualTo("ĐỦ");

        List<TimesheetChangeLog> log = changeLog.history(an.getEmployeeId(), tuesday, tuesday);
        assertThat(log).extracting(TimesheetChangeLog::getAction)
                .containsExactly(Action.DECISION_SET, Action.DECISION_CHANGED, Action.DECISION_CHANGED);
        assertThat(json(log.get(1).getBeforeJson()).get("paid_units").decimalValue()).isEqualByComparingTo("1");
        assertThat(json(log.get(1).getAfterJson()).get("paid_units").decimalValue()).isEqualByComparingTo("0.5");
        assertThat(log.get(1).getReason()).isEqualTo("xem lại camera");
        assertThat(log.get(1).getTimeSourceBefore().name()).isEqualTo("HR_DECISION");
    }

    @Test
    void decidingTheSameChoiceAgainIsRejected() {
        missingOut(an, tuesday);
        people.login(chi);
        DecisionResponse first = service.decide(request(an, tuesday, DecisionChoice.FULL, "ĐỦ"));

        assertThatThrownBy(() -> service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, DecisionChoice.FULL,
                "lại ĐỦ", first.decisionId()))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThat(count("timesheet_day_decisions", an)).isEqualTo(1);
    }

    // ===== (f) hai HR cùng quyết một ngày: người sau 409 (KG-47, 48) =====

    @Test
    void kg47_secondHrDecidingAnAlreadyDecidedDayGets409() {
        missingOut(an, tuesday);
        people.login(chi);
        service.decide(request(an, tuesday, DecisionChoice.FULL, "Chi quyết"));

        people.login(ha);
        assertThatThrownBy(() -> service.decide(request(an, tuesday, DecisionChoice.ZERO, "Hà quyết")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.CONFLICT);

        assertThat(count("timesheet_day_decisions", an)).isEqualTo(1);
        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("1");
        assertThat(changeLog.history(an.getEmployeeId(), tuesday, tuesday)).hasSize(1);
    }

    @Test
    void kg48_changingWithAStaleDecisionIdGets409() {
        missingOut(an, tuesday);
        people.login(chi);
        DecisionResponse first = service.decide(request(an, tuesday, DecisionChoice.FULL, "ĐỦ"));
        DecisionResponse second = service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, DecisionChoice.HALF,
                "Chi đổi", first.decisionId()));

        people.login(ha);
        assertThatThrownBy(() -> service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, DecisionChoice.ZERO,
                "Hà đổi theo bản cũ", first.decisionId()))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.CONFLICT);

        assertThat(row(an, tuesday).get("decision_id")).isEqualTo(second.decisionId());
        assertThat(count("timesheet_day_decisions", an)).isEqualTo(2);
    }

    @Test
    void sendingADecisionIdForADayWithoutDecisionGets409() {
        missingOut(an, tuesday);
        people.login(chi);

        assertThatThrownBy(() -> service.decide(new DecisionRequest(an.getEmployeeId(), tuesday, DecisionChoice.FULL,
                "id không tồn tại", UUID.randomUUID()))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.CONFLICT);

        assertStillWaiting(an, tuesday);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void kg47_twoHrsDecidingAtTheSameTimeExactlyOneWins() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            tx(() -> missingOut(an, tuesday));
            CountDownLatch go = new CountDownLatch(1);
            Callable<String> byChi = () -> decideAsync(chi, DecisionChoice.FULL, go);
            Callable<String> byHa = () -> decideAsync(ha, DecisionChoice.ZERO, go);
            Future<String> f1 = pool.submit(byChi);
            Future<String> f2 = pool.submit(byHa);
            go.countDown();
            Set<String> outcomes = Set.of(f1.get(30, TimeUnit.SECONDS), f2.get(30, TimeUnit.SECONDS));

            // Một người thành công, một người nhận CONFLICT; không lỗi khác.
            assertThat(outcomes).containsExactlyInAnyOrder("OK", "CONFLICT");
            assertThat(count("timesheet_day_decisions", an)).isEqualTo(1);
            Map<String, Object> row = row(an, tuesday);
            BigDecimal units = (BigDecimal) row.get("paid_units");
            assertThat(units.compareTo(BigDecimal.ONE) == 0 || units.compareTo(BigDecimal.ZERO) == 0).isTrue();
            assertThat(row.get("paid_units_source")).isEqualTo("HR_DECISION");
        } finally {
            pool.shutdownNow();
            cleanCommitted(an);
        }
    }

    // ===== (d) quyết hàng loạt từng ngày độc lập (KG-49, 50, 51, 52) =====

    @Test
    void kg49_batchWithOneWrongDayStillDecidesTheOthers() {
        missingOut(an, tuesday);
        missingOut(an, wednesday);
        missingOut(cuc, tuesday);
        missingOut(cuc, wednesday);
        punch(cuc, thursday, "08:30:00");
        punch(cuc, thursday, "17:30:00");
        timesheetService.recompute(cuc.getEmployeeId(), thursday);
        people.login(chi);

        List<BatchItemResult> results = service.decideBatch(List.of(
                request(an, tuesday, DecisionChoice.FULL, "lô"), request(an, wednesday, DecisionChoice.FULL, "lô"),
                request(cuc, tuesday, DecisionChoice.FULL, "lô"), request(cuc, thursday, DecisionChoice.FULL, "lô"),
                request(cuc, wednesday, DecisionChoice.FULL, "lô")));

        assertThat(results).extracting(BatchItemResult::success).containsExactly(true, true, true, false, true);
        BatchItemResult failed = results.get(3);
        assertThat(failed.errorCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(failed.httpStatus()).isEqualTo(400);
        assertThat(failed.employeeId()).isEqualTo(cuc.getEmployeeId());
        assertThat(failed.workDate()).isEqualTo(thursday);
        for (var key : List.of(Map.entry(an, tuesday), Map.entry(an, wednesday), Map.entry(cuc, tuesday),
                Map.entry(cuc, wednesday))) {
            assertThat((BigDecimal) row(key.getKey(), key.getValue()).get("paid_units")).isEqualByComparingTo("1");
        }
        // Ngày lỗi không đổi.
        assertThat(row(cuc, thursday).get("paid_units_source")).isEqualTo("SCAN");
        assertThat(count("timesheet_day_decisions", cuc)).isEqualTo(2);
        List<UUID> stillMissing = queryService.missingCheckouts(tuesday);
        assertThat(stillMissing).doesNotContain(an.getEmployeeId(), cuc.getEmployeeId());
    }

    @Test
    void kg50_batchMixingOfficesReportsTheForeignDayAsForbidden() {
        missingOut(an, tuesday);
        missingOut(cuc, tuesday);
        missingOut(em, tuesday);
        people.login(chi);

        List<BatchItemResult> results = service.decideBatch(List.of(
                request(an, tuesday, DecisionChoice.FULL, "lô"), request(em, tuesday, DecisionChoice.FULL, "lô"),
                request(cuc, tuesday, DecisionChoice.FULL, "lô")));

        assertThat(results).extracting(BatchItemResult::success).containsExactly(true, false, true);
        assertThat(results.get(1).errorCode()).isEqualTo("FORBIDDEN");
        assertThat(results.get(1).httpStatus()).isEqualTo(403);
        assertStillWaiting(em, tuesday);
    }

    @Test
    void kg51_batchEachDayWithItsOwnChoice() {
        missingOut(an, tuesday);
        missingOut(an, wednesday);
        missingOut(an, thursday);
        people.login(chi);

        List<BatchItemResult> results = service.decideBatch(List.of(
                request(an, tuesday, DecisionChoice.FULL, "ĐỦ"), request(an, wednesday, DecisionChoice.HALF, "NỬA"),
                request(an, thursday, DecisionChoice.ZERO, "0")));

        assertThat(results).allMatch(BatchItemResult::success);
        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("1");
        assertThat((BigDecimal) row(an, wednesday).get("paid_units")).isEqualByComparingTo("0.5");
        assertThat((BigDecimal) row(an, thursday).get("paid_units")).isEqualByComparingTo("0");
        assertThat(count("timesheet_day_decisions", an)).isEqualTo(3);
        assertThat(changeLog.history(an.getEmployeeId(), tuesday, thursday)).hasSize(3);
    }

    @Test
    void kg52_batchWithOwnDayRejectsOnlyThatDay() {
        missingOut(an, tuesday);
        missingOut(cuc, tuesday);
        missingOut(chi, tuesday);
        people.login(chi);

        List<BatchItemResult> results = service.decideBatch(List.of(
                request(an, tuesday, DecisionChoice.FULL, "lô"), request(chi, tuesday, DecisionChoice.FULL, "lô"),
                request(cuc, tuesday, DecisionChoice.FULL, "lô")));

        assertThat(results).extracting(BatchItemResult::success).containsExactly(true, false, true);
        assertThat(results.get(1).httpStatus()).isEqualTo(403);
        assertStillWaiting(chi, tuesday);
    }

    @Test
    void batchDuplicateDayConflictsOnlyOnTheSecondItem() {
        missingOut(an, tuesday);
        people.login(chi);

        List<BatchItemResult> results = service.decideBatch(List.of(
                request(an, tuesday, DecisionChoice.FULL, "lô"), request(an, tuesday, DecisionChoice.ZERO, "lô")));

        assertThat(results).extracting(BatchItemResult::success).containsExactly(true, false);
        assertThat(results.get(1).httpStatus()).isEqualTo(409);
        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("1");
    }

    // ===== (a) hàng chờ theo phạm vi (KG-85, 44) =====

    @Test
    void kg85_pendingQueueIsCutByTheDataScope() {
        missingOut(an, tuesday);
        missingOut(em, tuesday);
        Set<UUID> mine = Set.of(an.getEmployeeId(), em.getEmployeeId());

        people.login(chi);
        assertThat(pendingOf(mine)).containsExactly(an.getEmployeeId());
        people.login(dung);
        assertThat(pendingOf(mine)).containsExactly(em.getEmployeeId());
        people.login(lan);
        assertThat(pendingOf(mine)).containsExactlyInAnyOrder(an.getEmployeeId(), em.getEmployeeId());
        people.login(admin);
        assertThat(pendingOf(mine)).containsExactlyInAnyOrder(an.getEmployeeId(), em.getEmployeeId());
    }

    @Test
    void kg44_decidedDayLeavesThePendingQueueAndMissingCheckouts() {
        missingOut(an, tuesday);
        missingOut(cuc, tuesday);
        Set<UUID> mine = Set.of(an.getEmployeeId(), cuc.getEmployeeId());
        people.login(chi);
        assertThat(pendingOf(mine)).containsExactlyInAnyOrder(an.getEmployeeId(), cuc.getEmployeeId());

        service.decide(request(an, tuesday, DecisionChoice.FULL, "xong"));

        assertThat(pendingOf(mine)).containsExactly(cuc.getEmployeeId());
        assertThat(queryService.missingCheckouts(tuesday)).contains(cuc.getEmployeeId())
                .doesNotContain(an.getEmployeeId());
    }

    @Test
    void pendingQueueFiltersByOfficeAndDateAndShowsLateMinutes() {
        missingOut(an, tuesday);
        missingOut(an, wednesday);
        people.login(lan);

        List<PendingDecisionDay> byDay = service.pending(hn, wednesday, wednesday);

        assertThat(byDay).filteredOn(d -> d.employeeId().equals(an.getEmployeeId())).singleElement().satisfies(d -> {
            assertThat(d.workDate()).isEqualTo(wednesday);
            assertThat(d.lateMinutes()).isEqualTo(10);
            assertThat(d.officeId()).isEqualTo(hn);
        });
        assertThat(service.pending(dn, tuesday, wednesday)).extracting(PendingDecisionDay::employeeId)
                .doesNotContain(an.getEmployeeId());
        assertThatThrownBy(() -> service.pending(null, wednesday, tuesday)).isInstanceOf(BusinessException.class);
    }

    // ===== (g) quyết định thắng đơn nghỉ / WFH duyệt sau, chỉ gắn cờ (KG-60, 61, 62) =====

    @Test
    void kg60_fullDecisionStaysAfterAUnpaidLeaveIsApprovedLater() {
        missingOut(an, tuesday);
        people.login(chi);
        DecisionResponse r = service.decide(request(an, tuesday, DecisionChoice.FULL, "ĐỦ"));
        assertThat(r.needsReview()).isFalse();

        approvedLeave(an, tuesday, "UNPAID", "FULL_DAY");
        timesheetService.recompute(an.getEmployeeId(), tuesday);

        Map<String, Object> row = row(an, tuesday);
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("1");
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
        assertThat(row.get("decision_id")).isEqualTo(r.decisionId());
        assertThat(row.get("needs_review")).isEqualTo(true);
        assertThat(count("timesheet_day_decisions", an)).isEqualTo(1);
    }

    @Test
    void kg61_fullDecisionStaysAfterAWfhIsApprovedLater() {
        missingOut(an, tuesday);
        people.login(chi);
        service.decide(request(an, tuesday, DecisionChoice.HALF, "NỬA"));

        // Một lần chấm nữa trong ngày + đơn WFH cả ngày duyệt sau: quét giờ là REMOTE, nhưng quyết định vẫn thắng.
        punch(an, tuesday, "17:30:00");
        jdbc.update("""
                insert into remote_work_requests (employee_id, work_date, part, reason_code, detail, status)
                values (?, ?, 'FULL_DAY', 'HEALTH', 'x', 'APPROVED')""", an.getEmployeeId(), tuesday);
        timesheetService.recompute(an.getEmployeeId(), tuesday);

        Map<String, Object> row = row(an, tuesday);
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0.5");
        assertThat(row.get("paid_units_source")).isEqualTo("HR_DECISION");
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
        assertThat(row.get("needs_review")).isEqualTo(true);
    }

    @Test
    void kg62_zeroDecisionStaysEvenWhenAPaidLeaveIsApprovedLater() {
        missingOut(an, tuesday);
        people.login(chi);
        service.decide(request(an, tuesday, DecisionChoice.ZERO, "0"));

        approvedLeave(an, tuesday, "ANNUAL", "FULL_DAY");
        timesheetService.recompute(an.getEmployeeId(), tuesday);

        Map<String, Object> row = row(an, tuesday);
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0");
        assertThat(row.get("needs_review")).isEqualTo(true);
    }

    // ===== TS-25: ngày nghỉ nửa ngày + MISSING_OUT =====

    @Test
    void ts25_halfDayLeaveDayOnlyAllowsHalfOrZeroAndAddsThePaidLeavePart() {
        approvedLeave(an, tuesday, "ANNUAL", "MORNING");
        punch(an, tuesday, "13:30:00");
        timesheetService.recompute(an.getEmployeeId(), tuesday);
        assertThat(row(an, tuesday).get("status")).isEqualTo("MISSING_OUT");
        assertThat(row(an, tuesday).get("paid_units")).isNull();
        people.login(chi);

        assertThatThrownBy(() -> service.decide(request(an, tuesday, DecisionChoice.FULL, "ĐỦ")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertStillWaiting(an, tuesday);

        service.decide(request(an, tuesday, DecisionChoice.HALF, "đủ phần làm"));

        // Phần làm 0,5 do HR quyết + phần nghỉ phép có lương 0,5.
        assertThat((BigDecimal) row(an, tuesday).get("paid_units")).isEqualByComparingTo("1");
    }

    // ===== API: quyền, mã lỗi, hàng loạt qua HTTP =====

    @Test
    void api_authenticationAndPermissions() throws Exception {
        missingOut(an, tuesday);

        mockMvc.perform(get("/api/timesheet-days/pending-decisions")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/timesheet-days/decisions").contentType(MediaType.APPLICATION_JSON)
                        .content(body(an, tuesday, "FULL", "x"))).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/timesheet-days/pending-decisions").header("Authorization", tokens.bearer(an)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/timesheet-days/decisions").header("Authorization", tokens.bearer(binh))
                .contentType(MediaType.APPLICATION_JSON).content(body(an, tuesday, "FULL", "x")))
                .andExpect(status().isForbidden());
    }

    @Test
    void api_decideConflictSelfAndBatch() throws Exception {
        missingOut(an, tuesday);
        missingOut(cuc, tuesday);
        missingOut(chi, tuesday);

        mockMvc.perform(get("/api/timesheet-days/pending-decisions").header("Authorization", tokens.bearer(chi)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.employeeId=='" + an.getEmployeeId() + "')].lateMinutes")
                        .value(10));
        mockMvc.perform(post("/api/timesheet-days/decisions").header("Authorization", tokens.bearer(chi))
                        .contentType(MediaType.APPLICATION_JSON).content(body(an, tuesday, "FULL", "ok")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.paidUnits").value(1.0))
                .andExpect(jsonPath("$.data.status").value("MISSING_OUT"));
        mockMvc.perform(post("/api/timesheet-days/decisions").header("Authorization", tokens.bearer(ha))
                        .contentType(MediaType.APPLICATION_JSON).content(body(an, tuesday, "ZERO", "sau")))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/timesheet-days/decisions").header("Authorization", tokens.bearer(chi))
                        .contentType(MediaType.APPLICATION_JSON).content(body(chi, tuesday, "FULL", "tự quyết")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/timesheet-days/decisions").header("Authorization", tokens.bearer(chi))
                        .contentType(MediaType.APPLICATION_JSON).content(body(cuc, tuesday, "FULL", " ")))
                .andExpect(status().isBadRequest());
        String batch = "{\"items\":[" + body(cuc, tuesday, "HALF", "lô") + "," + body(chi, tuesday, "FULL", "lô")
                + "]}";
        mockMvc.perform(post("/api/timesheet-days/decisions/batch").header("Authorization", tokens.bearer(ha))
                        .contentType(MediaType.APPLICATION_JSON).content(batch))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].success").value(true))
                .andExpect(jsonPath("$.data[0].decision.paidUnits").value(0.5))
                .andExpect(jsonPath("$.data[1].success").value(true));
        mockMvc.perform(post("/api/timesheet-days/decisions/batch").header("Authorization", tokens.bearer(chi))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"items\":[]}"))
                .andExpect(status().isBadRequest());
    }

    // ===== hỗ trợ =====

    private static DecisionRequest request(User employee, LocalDate day, DecisionChoice choice, String reason) {
        return new DecisionRequest(employee.getEmployeeId(), day, choice, reason, null);
    }

    private static String body(User employee, LocalDate day, String choice, String reason) {
        return "{\"employeeId\":\"%s\",\"workDate\":\"%s\",\"choice\":\"%s\",\"reason\":\"%s\"}"
                .formatted(employee.getEmployeeId(), day, choice, reason);
    }

    // Ngày MISSING_OUT thật: một lần chấm 8:40 trong ngày đã qua rồi tính lại (chờ quyết, muộn 10 phút).
    private void missingOut(User employee, LocalDate day) {
        punch(employee, day, "08:40:00");
        timesheetService.recompute(employee.getEmployeeId(), day);
        Map<String, Object> row = row(employee, day);
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
        assertThat(row.get("paid_units")).isNull();
    }

    private void punch(User employee, LocalDate day, String time) {
        UUID office = jdbc.queryForObject("select office_id from employees where id = ?", UUID.class,
                employee.getEmployeeId());
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')""", employee.getEmployeeId(), office, day,
                Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()));
    }

    private void approvedLeave(User employee, LocalDate day, String type, String part) {
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, ?, ?, ?, ?, ?, 'nghỉ', 'APPROVED')""", employee.getEmployeeId(), type, day, day, part,
                "FULL_DAY".equals(part) ? new BigDecimal("1") : new BigDecimal("0.5"));
    }

    private Map<String, Object> row(User employee, LocalDate day) {
        return jdbc.queryForMap("""
                select status, paid_units, paid_units_source, decision_id, needs_review, late_minutes
                from timesheet_days where employee_id = ? and work_date = ?""", employee.getEmployeeId(), day);
    }

    private int count(String table, User employee) {
        return jdbc.queryForObject("select count(*) from " + table + " where employee_id = ?", Integer.class,
                employee.getEmployeeId());
    }

    // Ngày vẫn chờ quyết và không có dòng quyết định, không có vết (KG-74).
    private void assertStillWaiting(User employee, LocalDate day) {
        assertThat(row(employee, day).get("paid_units")).isNull();
        assertThat(row(employee, day).get("decision_id")).isNull();
        assertThat(count("timesheet_day_decisions", employee)).isZero();
        assertThat(changeLog.history(employee.getEmployeeId(), day, day)).isEmpty();
    }

    private List<UUID> pendingOf(Set<UUID> mine) {
        return service.pending(null, null, null).stream().map(PendingDecisionDay::employeeId).filter(mine::contains)
                .toList();
    }

    private JsonNode json(String text) {
        return jsonMapper.readTree(text);
    }

    // ---- ca đồng thời (ngoài giao dịch của test)

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private void tx(Runnable action) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> action.run());
    }

    private String decideAsync(User hr, DecisionChoice choice, CountDownLatch go) throws Exception {
        people.login(hr);
        try {
            go.await(10, TimeUnit.SECONDS);
            service.decide(request(an, tuesday, choice, "đồng thời"));
            return "OK";
        } catch (BusinessException e) {
            return e.getErrorCode().name();
        } finally {
            people.logout();
        }
    }

    // Ca này commit thật nên tự dọn phần của mình (nhân viên, văn phòng dùng tên ngẫu nhiên nên để lại).
    private void cleanCommitted(User employee) {
        UUID id = employee.getEmployeeId();
        jdbc.update("delete from timesheet_change_log where employee_id = ?", id);
        jdbc.update("update timesheet_days set decision_id = null where employee_id = ?", id);
        jdbc.update("delete from timesheet_day_decisions where employee_id = ?", id);
        jdbc.update("delete from timesheet_days where employee_id = ?", id);
        jdbc.update("delete from attendance_punches where employee_id = ?", id);
    }
}
