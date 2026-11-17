package com.hrmworkforce.backend.modules.payroll.calc;

import java.math.BigDecimal;
import java.util.List;

/*
 Kết quả tính lương một nhân viên. Mọi số tiền đã làm tròn về đơn vị tiền (Net không làm tròn thêm).
  - blockA: lương cố định tháng (BASIC + phụ cấp + lương hiệu suất); blockB: thu nhập thêm (thưởng + OT);
  - gross = blockA + blockB + ADJUST; taxableIncome = thu nhập chịu thuế; taxBase = thu nhập tính thuế.
 */
public record PayrollResult(
        List<Line> lines, BigDecimal blockA, BigDecimal blockB, BigDecimal gross, BigDecimal insurance,
        BigDecimal taxableIncome, BigDecimal taxBase, BigDecimal pit, BigDecimal net, List<PayrollWarning> warnings) {

    // Dòng khấu trừ (SI_EMP, UI_EMP, PIT) mang số dương, nhận biết loại qua code.
    public record Line(String code, BigDecimal basis, BigDecimal rate, BigDecimal amount, String explanation) {
    }

    public PayrollResult {
        lines = List.copyOf(lines);
        warnings = List.copyOf(warnings);
    }

    public Line line(String code) {
        return lines.stream().filter(l -> l.code().equals(code)).findFirst().orElse(null);
    }
}
