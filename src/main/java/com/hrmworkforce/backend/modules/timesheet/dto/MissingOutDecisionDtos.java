package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/*
 DTO của chức năng HR quyết công ngày thiếu giờ ra (MISSING_OUT; đặc tả TS-08, TS-25, TS-35, TS-36, TS-38).
 */
public final class MissingOutDecisionDtos {

    // Lô tối đa bao nhiêu ngày một lần.
    public static final int MAX_BATCH = 100;

    private MissingOutDecisionDtos() {
    }

    /*
     Lựa chọn của HR. units là công của ngày: ĐỦ 1, NỬA 0,5, 0. Ngày có nghỉ nửa ngày thì units là công của phần làm
     (NỬA = đủ phần làm 0,5; ĐỦ không hợp lệ, TS-25), công nghỉ có lương được cộng thêm khi tính ngày.
     */
    public enum DecisionChoice {
        FULL(BigDecimal.ONE), HALF(new BigDecimal("0.5")), ZERO(BigDecimal.ZERO);

        private final BigDecimal units;

        DecisionChoice(BigDecimal units) {
            this.units = units;
        }

        public BigDecimal units() {
            return units;
        }
    }

    /*
     Một ngày cần quyết. currentDecisionId: bắt buộc khi ngày đã có quyết định hiện hành (đổi quyết định, TS-38) và
     phải đúng id đang hiện hành, nếu không là 409 (người khác vừa quyết). Chưa có quyết định thì để trống.
     */
    public record DecisionRequest(@NotNull UUID employeeId, @NotNull LocalDate workDate,
                                  @NotNull DecisionChoice choice, @NotNull @Size(max = 1000) String reason,
                                  UUID currentDecisionId) {
    }

    public record BatchDecisionRequest(@NotEmpty @Size(max = MAX_BATCH) List<@Valid @NotNull DecisionRequest> items) {
    }

    // Kết quả quyết một ngày (sau khi tính lại).
    public record DecisionResponse(UUID decisionId, UUID employeeId, LocalDate workDate, DecisionChoice choice,
                                   BigDecimal paidUnits, TimesheetStatus status, boolean changed,
                                   boolean needsReview) {
    }

    // Kết quả từng ngày trong lô: thành công thì có decision, lỗi thì có errorCode và message (ngày khác vẫn xử lý).
    public record BatchItemResult(UUID employeeId, LocalDate workDate, boolean success, DecisionResponse decision,
                                  String errorCode, int httpStatus, String message) {
    }

    // Một ngày MISSING_OUT chưa quyết trong hàng chờ.
    public record PendingDecisionDay(UUID employeeId, String employeeCode, String fullName, UUID officeId,
                                     LocalDate workDate, Instant firstIn, int lateMinutes, boolean outsideOffice) {
    }
}
