package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.infrastructure.mail.MailService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.PayslipMailLog;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipMailStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipMailLogRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Gửi thật từng dòng PENDING của một kỳ, từng người một. Mỗi người một giao dịch ngắn cập nhật SENT hoặc FAILED nên lỗi
 một người không dừng cả lô và không có giao dịch dài bao quanh các lần gọi SMTP. Không có người đăng nhập ở đây
 (chạy sau commit trên executor mail), nên không kiểm quyền: việc kiểm quyền đã làm ở PayslipMailService.
 Mail chỉ có thông báo, hạn phản hồi và link; không có số tiền. Lỗi chỉ lưu mã ngắn (tên lớp lỗi), không lưu địa chỉ.
 */
@Slf4j
@Component
public class PayslipMailSender {

    static final String TEMPLATE = "mail/payslip-published";
    static final String NO_EMAIL = "NO_EMAIL";
    static final String NO_EMPLOYEE = "NO_EMPLOYEE";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final PayslipMailLogRepository logRepository;
    private final PayrollPeriodRepository periodRepository;
    private final EmployeeQueryService employeeQueryService;
    private final MailService mailService;
    private final AppProperties appProperties;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PayslipMailSender(PayslipMailLogRepository logRepository, PayrollPeriodRepository periodRepository,
                             EmployeeQueryService employeeQueryService, MailService mailService,
                             AppProperties appProperties, Clock clock, PlatformTransactionManager txManager) {
        this.logRepository = logRepository;
        this.periodRepository = periodRepository;
        this.employeeQueryService = employeeQueryService;
        this.mailService = mailService;
        this.appProperties = appProperties;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    public void sendPending(UUID periodId) {
        sendPending(periodId, null);
    }

    public void sendPending(UUID periodId, String intro) {
        PayrollPeriod period = periodRepository.findById(periodId).orElse(null);
        if (period == null) {
            return;
        }
        List<PayslipMailLog> pending = logRepository.findByPeriodIdAndStatus(periodId, PayslipMailStatus.PENDING);
        if (pending.isEmpty()) {
            return;
        }
        Map<UUID, EmployeeSummary> employees = employeeQueryService
                .findByIds(pending.stream().map(PayslipMailLog::getEmployeeId).toList()).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity(), (a, b) -> a));
        YearMonth month = YearMonth.from(period.getPeriodMonth());
        int sent = 0;
        for (PayslipMailLog entry : pending) {
            String error = sendOne(month, period.getComplaintDeadline(), intro, employees.get(entry.getEmployeeId()));
            try {
                record(entry.getId(), error);
                if (error == null) {
                    sent++;
                }
            } catch (RuntimeException ex) {
                log.error("Cannot record the payslip mail result for period {}", month, ex);
            }
        }
        log.info("Payslip mail for {}: {} of {} sent", month, sent, pending.size());
    }

    // Trả null khi gửi được, ngược lại là mã lỗi ngắn.
    private String sendOne(YearMonth month, LocalDate deadline, String intro, EmployeeSummary employee) {
        if (employee == null) {
            return NO_EMPLOYEE;
        }
        String to = employee.workEmail();
        if (to == null || to.isBlank()) {
            return NO_EMAIL;
        }
        String name = employee.fullName() == null ? "" : employee.fullName();
        Content content = compose(month, deadline, name, intro);
        try {
            mailService.send(to, content.subject(), TEMPLATE, content.variables(), content.plainText());
            return null;
        } catch (RuntimeException ex) {
            log.warn("Payslip mail to {} failed: {}", EmailUtils.mask(to), ex.getClass().getSimpleName());
            return ex.getClass().getSimpleName();
        }
    }

    public record Content(String subject, String plainText, Map<String, Object> variables) {
    }

    // Nội dung mail của một người; dùng chung cho gửi thật và xem trước. Không có số tiền.
    public Content compose(YearMonth month, LocalDate deadline, String name, String intro) {
        String monthLabel = "%02d/%d".formatted(month.getMonthValue(), month.getYear());
        String url = UriComponentsBuilder.fromUriString(appProperties.frontendUrl()).path("/payslips").toUriString();
        String deadlineText = deadline == null ? "" : DATE.format(deadline);
        String deadlineVi = deadline == null ? "" : "\nHạn phản hồi: " + deadlineText + ".";
        String deadlineEn = deadline == null ? "" : "\nReply by: " + deadlineText + ".";
        String introText = intro == null || intro.isBlank() ? "" : intro + "\n\n";
        String plainText = """
                Xin chào %s,

                %sPhiếu lương tháng %s của bạn đã được phát hành.%s
                Xem phiếu lương: %s

                Hello %s,
                Your payslip for %s has been published.%s
                View your payslip: %s
                """.formatted(name, introText, monthLabel, deadlineVi, url, name, monthLabel, deadlineEn, url);
        Map<String, Object> variables = new HashMap<>();
        variables.put("displayName", name);
        variables.put("monthLabel", monthLabel);
        variables.put("deadline", deadlineText);
        variables.put("payslipUrl", url);
        variables.put("intro", intro == null ? "" : intro);
        return new Content("Phiếu lương tháng " + monthLabel + " đã được phát hành", plainText, variables);
    }

    private void record(UUID logId, String error) {
        tx.executeWithoutResult(status -> logRepository.findById(logId).ifPresent(entry -> {
            entry.setAttempts(entry.getAttempts() + 1);
            if (error == null) {
                entry.setStatus(PayslipMailStatus.SENT);
                entry.setLastError(null);
                entry.setSentAt(clock.instant());
            } else {
                entry.setStatus(PayslipMailStatus.FAILED);
                entry.setLastError(error.length() > 200 ? error.substring(0, 200) : error);
            }
            logRepository.saveAndFlush(entry);
        }));
    }
}
