package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import com.hrmworkforce.backend.modules.payroll.service.PayrollInputService.InputRequest;
import com.hrmworkforce.backend.modules.payroll.service.PayrollInputService.UpdateRequest;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Kịch bản rút từ đặc tả lương v1 (mục 2 khoản nhập, mục 4 kỳ, mục 6 quyền, PR-12 ADJUST, PR-42 audit không ghi tiền) và
 thiet-ke-giao-dien-luong.md M-L3 (kiểm hợp lệ, lý do >= 10 ký tự). Danh sách ca viết trước khi có code:
  PI-01 HR_COMPANY thêm thưởng: dòng hiện hành, đủ trường, người tạo; audit một dòng, không chứa số tiền
  PI-02 thiếu lý do (null, rỗng, khoảng trắng, quá ngắn): 400 REASON_REQUIRED, không ghi dòng nào
  PI-03 thưởng âm, số lẻ đồng, không có số tiền, có thêm số lượng: 400 VALIDATION_ERROR
  PI-04 ADJUST: dương và âm được, lưu kỳ gốc; bằng 0, thiếu kỳ gốc, kỳ gốc là chính kỳ này bị từ chối; kỳ gốc không có: 404;
        mã khác mà có kỳ gốc bị từ chối
  PI-05 giờ OT: 0 và 10,5 được; âm, 3 chữ số thập phân, đưa vào amount bị từ chối
  PI-06 hệ số KPI: 0, 1, 1,5 được; 1,51 và âm bị từ chối; trần đọc từ payroll.kpi_cap theo ngày cuối kỳ (đổi trần thì đổi theo)
  PI-07 sửa: tạo dòng mới, dòng cũ is_current=false và superseded_by; danh sách chỉ dòng mới, lịch sử đủ hai dòng; sửa sai
        giá trị / thiếu lý do thì dòng cũ nguyên vẹn; dòng đã bị thay thế không sửa lại được (404)
  PI-08 xóa mềm: dòng còn trong bảng kèm deleted_*, danh sách không thấy, lịch sử thấy; xóa lần hai 404; thiếu lý do 400
  PI-09 kỳ APPROVED, PUBLISHED, CLOSED: thêm, sửa, xóa đều 409 PAYROLL_PERIOD_LOCKED_FOR_INPUT
  PI-10 đơn duyệt đang chờ: chặn thêm, sửa, xóa; đơn bị trả lại: sửa lại được
  PI-11 quyền: HR chỉ đọc không ghi được; nhân viên không ghi, không đọc; HR đọc trong văn phòng mình, ngoài văn phòng 403
        và danh sách chung chỉ có người văn phòng mình; HR_COMPANY ghi và đọc mọi văn phòng
  PI-12 nhân viên không có: 404 EMPLOYEE_NOT_FOUND; kỳ không có: 404 PAYROLL_PERIOD_NOT_FOUND
  PI-13 giờ OT / hệ số KPI chỉ một dòng hiện hành mỗi (kỳ, nhân viên, mã): thêm lần hai 409 PAYROLL_INPUT_EXISTS, sau khi
        xóa thì thêm lại được; thưởng và ADJUST nhiều dòng; người khác cùng mã được
  PI-14 kỳ OPEN, LOCKED, CALCULATED đều nhận khoản nhập
  PI-15 audit sửa có id dòng cũ, audit xóa có lý do, không dòng nào chứa số tiền
 */
@Transactional
class PayrollInputServiceIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final YearMonth SOURCE = YearMonth.of(2026, 9);
    private static final String REASON = "Hoan thanh giai doan 1 cua du an";

    @Autowired
    private PayrollInputService inputService;
    @Autowired
    private PayrollPeriodService periodService;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager entityManager;

    private User lan;
    private User mai;
    private User chi;
    private User dung;
    private User an;
    private User binh;
    private User em;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        policySettings.evict();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID hn = UUID.randomUUID();
        UUID dn = UUID.randomUUID();
        lan = hrCompany(people.person("pi.lan." + tag + "@test.com", RoleCodes.HR, hn));
        mai = hrCompany(people.person("pi.mai." + tag + "@test.com", RoleCodes.HR, hn));
        chi = people.person("pi.chi." + tag + "@test.com", RoleCodes.HR, hn);
        dung = people.person("pi.dung." + tag + "@test.com", RoleCodes.HR, dn);
        an = people.person("pi.an." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        binh = people.person("pi.binh." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        em = people.person("pi.em." + tag + "@test.com", RoleCodes.EMPLOYEE, dn);
        people.login(lan);
        periodService.open(MONTH);
        periodService.open(SOURCE);
    }

    @AfterEach
    void cleanUp() {
        people.logout();
        policySettings.evict();
    }

    // ===== thêm =====

    @Test
    void pi01_addBonusStoresACurrentRowAndAuditsWithoutTheAmount() {
        PayrollInput saved = inputService.add(MONTH, bonus(an, "2345678"));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.isCurrent()).isTrue();
        assertThat(saved.getCode()).isEqualTo(PayrollInputCode.BONUS);
        assertThat(saved.getAmount()).isEqualByComparingTo("2345678");
        assertThat(saved.getQuantity()).isNull();
        assertThat(saved.getReason()).isEqualTo(REASON);
        assertThat(saved.getEmployeeId()).isEqualTo(an.getEmployeeId());
        assertThat(saved.getCreatedBy()).isEqualTo(lan.getId());
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).hasSize(1);
        entityManager.flush();
        List<String> metas = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_INPUT_CREATED'", String.class);
        assertThat(metas).hasSize(1);
        assertThat(metas.getFirst()).contains("BONUS", "2026-10").doesNotContain("2345678").doesNotContain("amount");
    }

    @Test
    void pi02_reasonIsRequired() {
        for (String bad : new String[]{null, "", "     ", "too short"}) {
            assertCode(ErrorCode.REASON_REQUIRED, () -> inputService.add(MONTH,
                    new InputRequest(an.getEmployeeId(), PayrollInputCode.BONUS, new BigDecimal("1000"), null, null, bad)));
        }
        assertThat(inputService.list(MONTH, an.getEmployeeId(), true)).isEmpty();
    }

    @Test
    void pi03_moneyAmountsAreValidated() {
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH, bonus(an, "-1")));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                new InputRequest(an.getEmployeeId(), PayrollInputCode.KPI_BONUS, new BigDecimal("-500000"), null, null,
                        REASON)));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH, bonus(an, "1000.5")));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                new InputRequest(an.getEmployeeId(), PayrollInputCode.BONUS, null, null, null, REASON)));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                new InputRequest(an.getEmployeeId(), PayrollInputCode.BONUS, new BigDecimal("1000"), BigDecimal.ONE,
                        null, REASON)));
        assertThat(inputService.list(MONTH, an.getEmployeeId(), true)).isEmpty();
    }

    @Test
    void pi04_adjustHasASignAndASourcePeriod() {
        PayrollInput plus = inputService.add(MONTH, adjust(an, "909091", SOURCE));
        PayrollInput minus = inputService.add(MONTH, adjust(an, "-250000", SOURCE));

        assertThat(plus.getAmount()).isEqualByComparingTo("909091");
        assertThat(minus.getAmount()).isEqualByComparingTo("-250000");
        UUID sourceId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                SOURCE.atDay(1));
        assertThat(plus.getAdjustSourcePeriodId()).isEqualTo(sourceId);
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).hasSize(2);

        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH, adjust(an, "0", SOURCE)));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH, adjust(an, "1000", null)));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH, adjust(an, "1000", MONTH)));
        assertCode(ErrorCode.PAYROLL_PERIOD_NOT_FOUND,
                () -> inputService.add(MONTH, adjust(an, "1000", YearMonth.of(2020, 1))));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                new InputRequest(an.getEmployeeId(), PayrollInputCode.BONUS, new BigDecimal("1000"), null, SOURCE,
                        REASON)));
    }

    @Test
    void pi05_overtimeHoursAreValidated() {
        assertThat(inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_NORMAL, "0")).getQuantity())
                .isEqualByComparingTo("0");
        assertThat(inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_WEEKLY_OFF, "10.5")).getQuantity())
                .isEqualByComparingTo("10.5");
        assertThat(inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_HOLIDAY, "8")).getAmount()).isNull();

        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                hours(binh, PayrollInputCode.OT_HOURS_NORMAL, "-1")));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                hours(binh, PayrollInputCode.OT_HOURS_NORMAL, "1.125")));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.add(MONTH,
                new InputRequest(binh.getEmployeeId(), PayrollInputCode.OT_HOURS_NORMAL, new BigDecimal("5"), null, null,
                        REASON)));
    }

    @Test
    void pi06_kpiCoefficientStaysWithinZeroAndTheCap() {
        for (String ok : new String[]{"0", "1", "1.5"}) {
            PayrollInput saved = inputService.add(MONTH, hours(an, PayrollInputCode.KPI_COEFFICIENT, ok));
            assertThat(saved.getQuantity()).isEqualByComparingTo(ok);
            inputService.delete(saved.getId(), "Clear it before the next value");
        }
        assertCode(ErrorCode.VALIDATION_ERROR,
                () -> inputService.add(MONTH, hours(an, PayrollInputCode.KPI_COEFFICIENT, "1.51")));
        assertCode(ErrorCode.VALIDATION_ERROR,
                () -> inputService.add(MONTH, hours(an, PayrollInputCode.KPI_COEFFICIENT, "-0.1")));

        // Trần đổi từ 01/10/2026 thành 1,2: 1,3 bị từ chối, 1,2 được.
        entityManager.flush();
        jdbc.update("insert into policy_values (policy_key, office_id, value, valid_from) "
                + "values ('payroll.kpi_cap', null, '1.2', ?)", LocalDate.of(2026, 10, 1));
        policySettings.evict();
        assertCode(ErrorCode.VALIDATION_ERROR,
                () -> inputService.add(MONTH, hours(an, PayrollInputCode.KPI_COEFFICIENT, "1.3")));
        assertThat(inputService.add(MONTH, hours(an, PayrollInputCode.KPI_COEFFICIENT, "1.2")).getQuantity())
                .isEqualByComparingTo("1.2");
    }

    // ===== sửa, xóa =====

    @Test
    void pi07_updateCreatesANewRowAndKeepsTheOldOne() {
        PayrollInput old = inputService.add(MONTH, bonus(an, "1000000"));

        PayrollInput created = inputService.update(old.getId(),
                new UpdateRequest(new BigDecimal("1500000"), null, null, "Cap nhat theo danh gia moi"));

        assertThat(created.getId()).isNotEqualTo(old.getId());
        assertThat(created.isCurrent()).isTrue();
        assertThat(created.getAmount()).isEqualByComparingTo("1500000");
        assertThat(created.getReason()).isEqualTo("Cap nhat theo danh gia moi");
        assertThat(created.getCode()).isEqualTo(PayrollInputCode.BONUS);
        entityManager.flush();
        assertThat(jdbc.queryForObject("select is_current from payroll_inputs where id = ?", Boolean.class, old.getId()))
                .isFalse();
        assertThat(jdbc.queryForObject("select superseded_by from payroll_inputs where id = ?", UUID.class, old.getId()))
                .isEqualTo(created.getId());
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).extracting(PayrollInput::getId)
                .containsExactly(created.getId());
        assertThat(inputService.list(MONTH, an.getEmployeeId(), true)).extracting(PayrollInput::getId)
                .containsExactly(old.getId(), created.getId());

        // Giá trị sai hoặc thiếu lý do: dòng hiện hành nguyên vẹn.
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.update(created.getId(),
                new UpdateRequest(new BigDecimal("-5"), null, null, REASON)));
        assertCode(ErrorCode.REASON_REQUIRED, () -> inputService.update(created.getId(),
                new UpdateRequest(new BigDecimal("1600000"), null, null, " ")));
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).extracting(PayrollInput::getId)
                .containsExactly(created.getId());
        // Dòng đã bị thay thế không sửa lại được.
        assertCode(ErrorCode.PAYROLL_INPUT_NOT_FOUND, () -> inputService.update(old.getId(),
                new UpdateRequest(new BigDecimal("1"), null, null, REASON)));
    }

    @Test
    void pi07b_updatingAnAdjustAndASingleValuedCodeWorks() {
        PayrollInput adjust = inputService.add(MONTH, adjust(an, "-100000", SOURCE));
        PayrollInput kpi = inputService.add(MONTH, hours(an, PayrollInputCode.KPI_COEFFICIENT, "0.9"));

        PayrollInput newAdjust = inputService.update(adjust.getId(),
                new UpdateRequest(new BigDecimal("200000"), null, SOURCE, REASON));
        PayrollInput newKpi = inputService.update(kpi.getId(),
                new UpdateRequest(null, new BigDecimal("1.1"), null, REASON));

        assertThat(newAdjust.getAmount()).isEqualByComparingTo("200000");
        assertThat(newKpi.getQuantity()).isEqualByComparingTo("1.1");
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).hasSize(2);
    }

    @Test
    void pi08_deleteIsSoftAndNeedsAReason() {
        PayrollInput saved = inputService.add(MONTH, bonus(an, "700000"));
        assertCode(ErrorCode.REASON_REQUIRED, () -> inputService.delete(saved.getId(), "no"));

        inputService.delete(saved.getId(), "Nhap nham nhan vien, xoa de nhap lai");

        entityManager.flush();
        assertThat(jdbc.queryForObject("select count(*) from payroll_inputs where id = ?", Integer.class, saved.getId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select is_current from payroll_inputs where id = ?", Boolean.class, saved.getId()))
                .isFalse();
        assertThat(jdbc.queryForObject("select delete_reason from payroll_inputs where id = ?", String.class,
                saved.getId())).isEqualTo("Nhap nham nhan vien, xoa de nhap lai");
        assertThat(jdbc.queryForObject("select deleted_by from payroll_inputs where id = ?", UUID.class, saved.getId()))
                .isEqualTo(lan.getId());
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).isEmpty();
        assertThat(inputService.list(MONTH, an.getEmployeeId(), true)).hasSize(1);
        assertCode(ErrorCode.PAYROLL_INPUT_NOT_FOUND, () -> inputService.delete(saved.getId(), "Delete it a second time"));
        assertCode(ErrorCode.PAYROLL_INPUT_NOT_FOUND, () -> inputService.delete(UUID.randomUUID(), "Unknown input id here"));
    }

    // ===== trạng thái kỳ =====

    @Test
    void pi09_approvedPublishedAndClosedPeriodsRefuseEveryChange() {
        PayrollInput saved = inputService.add(MONTH, bonus(an, "1000000"));
        toApproved(MONTH);

        assertFrozen(saved);
        people.login(lan);
        periodService.publish(MONTH);
        assertFrozen(saved);
        entityManager.flush();
        jdbc.update("update payroll_periods set complaint_deadline = ? where period_month = ?",
                LocalDate.now().minusDays(1), MONTH.atDay(1));
        entityManager.clear();
        periodService.close(MONTH);
        assertFrozen(saved);
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).hasSize(1);
    }

    @Test
    void pi10_aPendingApprovalBlocksChangesUntilItIsReturned() {
        PayrollInput saved = inputService.add(MONTH, bonus(an, "1000000"));
        toCalculated(MONTH);
        pendingApproval();

        assertCode(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT, () -> inputService.add(MONTH, bonus(binh, "1")));
        assertCode(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT, () -> inputService.update(saved.getId(),
                new UpdateRequest(new BigDecimal("2"), null, null, REASON)));
        assertCode(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT,
                () -> inputService.delete(saved.getId(), "Cannot delete while waiting"));

        entityManager.flush();
        jdbc.update("update approval_requests set status = 'REJECTED', completed_at = now() "
                + "where type = 'PAYROLL_APPROVAL'");
        entityManager.clear();

        assertThat(inputService.update(saved.getId(), new UpdateRequest(new BigDecimal("2"), null, null, REASON))
                .getAmount()).isEqualByComparingTo("2");
        assertThat(inputService.add(MONTH, bonus(binh, "1")).isCurrent()).isTrue();
    }

    @Test
    void pi14_openLockedAndCalculatedPeriodsAcceptInputs() {
        inputService.add(MONTH, bonus(an, "1"));
        toLocked(MONTH);
        inputService.add(MONTH, bonus(an, "2"));
        toCalculated(MONTH);
        inputService.add(MONTH, bonus(an, "3"));

        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).hasSize(3);
    }

    // ===== quyền và phạm vi =====

    @Test
    void pi11_permissionsAndDataScope() {
        PayrollInput inOffice = inputService.add(MONTH, bonus(an, "1000000"));
        PayrollInput otherOffice = inputService.add(MONTH, bonus(em, "2000000"));

        // HR chỉ đọc.
        people.login(chi);
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.add(MONTH, bonus(an, "1")));
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.update(inOffice.getId(),
                new UpdateRequest(new BigDecimal("2"), null, null, REASON)));
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.delete(inOffice.getId(), "HR cannot delete inputs"));
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).extracting(PayrollInput::getId)
                .containsExactly(inOffice.getId());
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.list(MONTH, em.getEmployeeId(), false));
        assertThat(inputService.list(MONTH, null, false)).extracting(PayrollInput::getId)
                .containsExactly(inOffice.getId());

        people.login(dung);
        assertThat(inputService.list(MONTH, null, false)).extracting(PayrollInput::getId)
                .containsExactly(otherOffice.getId());

        // Nhân viên thường không ghi, không đọc.
        people.login(an);
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.add(MONTH, bonus(an, "1")));
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.list(MONTH, an.getEmployeeId(), false));
        assertCode(ErrorCode.FORBIDDEN, () -> inputService.list(MONTH, null, false));

        // HR_COMPANY ghi và đọc mọi văn phòng.
        people.login(mai);
        assertThat(inputService.add(MONTH, bonus(em, "5")).isCurrent()).isTrue();
        assertThat(inputService.list(MONTH, null, false)).hasSize(3);
    }

    @Test
    void pi12_unknownEmployeeOrPeriod() {
        assertCode(ErrorCode.EMPLOYEE_NOT_FOUND, () -> inputService.add(MONTH,
                new InputRequest(UUID.randomUUID(), PayrollInputCode.BONUS, new BigDecimal("1"), null, null, REASON)));
        assertCode(ErrorCode.PAYROLL_PERIOD_NOT_FOUND, () -> inputService.add(YearMonth.of(2027, 1), bonus(an, "1")));
        assertCode(ErrorCode.PAYROLL_PERIOD_NOT_FOUND, () -> inputService.list(YearMonth.of(2027, 1), null, false));
        assertCode(ErrorCode.VALIDATION_ERROR, () -> inputService.list(MONTH, null, true));
    }

    @Test
    void pi13_hoursAndKpiHaveOneCurrentRowButBonusesCanRepeat() {
        PayrollInput first = inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_NORMAL, "10"));
        assertCode(ErrorCode.PAYROLL_INPUT_EXISTS,
                () -> inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_NORMAL, "12")));
        // Người khác cùng mã, mã khác cùng người: được.
        inputService.add(MONTH, hours(binh, PayrollInputCode.OT_HOURS_NORMAL, "12"));
        inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_HOLIDAY, "4"));

        inputService.delete(first.getId(), "Wrong number of hours entered");
        assertThat(inputService.add(MONTH, hours(an, PayrollInputCode.OT_HOURS_NORMAL, "12")).isCurrent()).isTrue();

        inputService.add(MONTH, bonus(an, "100"));
        inputService.add(MONTH, bonus(an, "200"));
        inputService.add(MONTH, adjust(an, "300", SOURCE));
        inputService.add(MONTH, adjust(an, "400", SOURCE));
        assertThat(inputService.list(MONTH, an.getEmployeeId(), false)).hasSize(6);
    }

    @Test
    void pi15_w10_06_updateAndDeleteAuditsCarryTheLinkButNoAmountsOrBusinessReason() {
        PayrollInput old = inputService.add(MONTH, bonus(an, "7777777"));
        PayrollInput created = inputService.update(old.getId(),
                new UpdateRequest(new BigDecimal("8888888"), null, null, REASON));
        String reason = "Khong con duoc thuong 8888888";
        inputService.delete(created.getId(), reason);
        entityManager.flush();

        String updated = jdbc.queryForObject(
                "select metadata::text from audit_logs where action = 'PAYROLL_INPUT_UPDATED'", String.class);
        String deleted = jdbc.queryForObject(
                "select metadata::text from audit_logs where action = 'PAYROLL_INPUT_DELETED'", String.class);
        assertThat(updated).contains(old.getId().toString());
        assertThat(deleted).doesNotContain(reason, "\"reason\"");
        assertThat(jdbc.queryForObject("select delete_reason from payroll_inputs where id = ?",
                String.class, created.getId())).isEqualTo(reason);
        List<String> all = jdbc.queryForList(
                "select metadata::text from audit_logs where action like 'PAYROLL_INPUT_%'", String.class);
        assertThat(all).hasSize(3).noneMatch(m -> m.contains("7777777") || m.contains("8888888"));
    }

    // ===== trợ giúp =====

    private User hrCompany(User user) {
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    private static InputRequest bonus(User who, String amount) {
        return new InputRequest(who.getEmployeeId(), PayrollInputCode.BONUS, new BigDecimal(amount), null, null, REASON);
    }

    private static InputRequest adjust(User who, String amount, YearMonth source) {
        return new InputRequest(who.getEmployeeId(), PayrollInputCode.ADJUST, new BigDecimal(amount), null, source,
                REASON);
    }

    private static InputRequest hours(User who, PayrollInputCode code, String quantity) {
        return new InputRequest(who.getEmployeeId(), code, null, new BigDecimal(quantity), null, REASON);
    }

    private void toLocked(YearMonth month) {
        entityManager.flush();
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?) on conflict (period_month) do nothing
                """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), lan.getId());
        people.login(lan);
        if (periodService.get(month).getStatus() == com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.OPEN) {
            periodService.lock(month);
        }
    }

    private void toCalculated(YearMonth month) {
        toLocked(month);
        if (periodService.get(month).getStatus() == com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.LOCKED) {
            periodService.beginCalculation(month);
            periodService.completeCalculation(month, "{\"payslips\":0}");
        }
    }

    private void toApproved(YearMonth month) {
        toCalculated(month);
        people.login(mai);
        periodService.approve(month);
    }

    private void pendingApproval() {
        entityManager.flush();
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                MONTH.atDay(1));
        UUID requestId = jdbc.queryForObject("""
                insert into approval_requests (type, ref_id, requester_user_id, title, status, submitted_at)
                values ('PAYROLL_APPROVAL', ?, ?, 'Payroll', 'PENDING', now()) returning id
                """, UUID.class, periodId, lan.getId());
        jdbc.update("update payroll_periods set approval_request_id = ?, submitted_by = ?, submitted_at = now() "
                + "where id = ?", requestId, lan.getId(), periodId);
        entityManager.clear();
    }

    private void assertFrozen(PayrollInput saved) {
        people.login(lan);
        assertCode(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT, () -> inputService.add(MONTH, bonus(binh, "1")));
        assertCode(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT, () -> inputService.update(saved.getId(),
                new UpdateRequest(new BigDecimal("2"), null, null, REASON)));
        assertCode(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT,
                () -> inputService.delete(saved.getId(), "Period is frozen now"));
    }

    private static void assertCode(ErrorCode code, Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code));
    }
}
