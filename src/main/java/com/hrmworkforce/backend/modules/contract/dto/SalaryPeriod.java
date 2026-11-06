package com.hrmworkforce.backend.modules.contract.dto;

import java.time.LocalDate;

/** Một đoạn ngày liên tục có cùng mức lương; from và to đều tính cả ngày đó (payroll.md 2.1). */
public record SalaryPeriod(LocalDate from, LocalDate to, SalaryTerms terms) {
}
