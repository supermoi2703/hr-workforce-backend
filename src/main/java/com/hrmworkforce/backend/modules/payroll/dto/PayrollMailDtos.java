package com.hrmworkforce.backend.modules.payroll.dto;

import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipMailStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// DTO gửi mail phiếu lương (M-L8). Không có số tiền ở bất kỳ trường nào.
public final class PayrollMailDtos {

    private PayrollMailDtos() {
    }

    public enum MailScope {
        ALL,
        IDS
    }

    public record MailRequest(MailScope scope, List<UUID> employeeIds, String intro) {
    }

    public record MailPreview(String subject, String body) {
    }

    public record RetryRequest(List<UUID> employeeIds) {
    }

    public record MailQueued(int queued) {
    }

    public record MailStatusRow(UUID employeeId, String employeeCode, String fullName, String maskedEmail,
                                PayslipMailStatus status, String error, int attempts, Instant sentAt) {
    }

    public record MailStatusResponse(PageResponse<MailStatusRow> rows, Map<PayslipMailStatus, Long> counts) {
    }
}
