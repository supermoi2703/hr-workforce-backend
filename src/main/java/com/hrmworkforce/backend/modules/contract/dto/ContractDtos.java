package com.hrmworkforce.backend.modules.contract.dto;

import com.hrmworkforce.backend.modules.contract.enums.ContractState;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO của API hợp đồng (gom một file vì đều nhỏ). */
public final class ContractDtos {

    private ContractDtos() {
    }

    /**
     * Số tiền của một mức lương, đồng Việt Nam, không có phần lẻ.
     *
     * @param lunchAllowance  null = 0
     * @param otherAllowance  null = 0
     * @param insuranceSalary lương đóng bảo hiểm; null = bằng lương cơ bản
     */
    public record SalaryAmounts(
            @NotNull @Positive @Digits(integer = 15, fraction = 0) BigDecimal baseSalary,
            @PositiveOrZero @Digits(integer = 15, fraction = 0) BigDecimal lunchAllowance,
            @PositiveOrZero @Digits(integer = 15, fraction = 0) BigDecimal otherAllowance,
            @PositiveOrZero @Digits(integer = 15, fraction = 0) BigDecimal insuranceSalary
    ) {
    }

    /**
     * @param endDate ngày cuối, tính cả ngày đó; INDEFINITE không có, loại khác bắt buộc
     * @param salary  mức lương đầu tiên, áp dụng từ startDate
     */
    public record CreateContractRequest(
            @NotNull UUID employeeId,
            @NotBlank @Size(max = 50) String contractNumber,
            @NotNull ContractType type,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            @NotNull @Valid SalaryAmounts salary
    ) {
    }

    /** Chỉ hợp đồng chưa bắt đầu. @param salary thay mức đầu tiên */
    public record UpdateContractRequest(
            @NotBlank @Size(max = 50) String contractNumber,
            @NotNull ContractType type,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            @NotNull @Valid SalaryAmounts salary,
            @NotNull Long version
    ) {
    }

    /** Kết thúc sớm. */
    public record EndContractRequest(
            @NotNull LocalDate endDate,
            @NotBlank @Size(max = 500) String reason,
            @NotNull Long version
    ) {
    }

    /** @param reason bắt buộc khi effectiveFrom không ở tương lai (sửa nhầm hoặc tăng lương hồi tố) */
    public record SalaryRequest(
            @NotNull LocalDate effectiveFrom,
            @NotNull @Valid SalaryAmounts amounts,
            @Size(max = 500) String reason
    ) {
    }

    /** Một dòng ở danh sách: không có số tiền. */
    public record ContractListItem(
            UUID id,
            UUID employeeId,
            String employeeCode,
            String employeeName,
            String contractNumber,
            ContractType type,
            ContractState state,
            LocalDate startDate,
            LocalDate endDate
    ) {
    }

    /** @param replaced true = có mức tạo sau cùng ngày hiệu lực thay thế, mức này không còn được dùng */
    public record SalaryResponse(
            UUID id,
            LocalDate effectiveFrom,
            BigDecimal baseSalary,
            BigDecimal lunchAllowance,
            BigDecimal otherAllowance,
            BigDecimal insuranceSalary,
            String reason,
            boolean replaced,
            Instant createdAt
    ) {
    }

    /** @param salaries mới nhất trước */
    public record ContractDetail(
            ContractListItem contract,
            List<SalaryResponse> salaries,
            Long version
    ) {
    }
}
