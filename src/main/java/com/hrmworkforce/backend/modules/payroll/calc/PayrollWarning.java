package com.hrmworkforce.backend.modules.payroll.calc;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/*
 Cảnh báo của một phiếu lương: mã ổn định kèm tham số (không có câu chữ, giao diện tự dịch theo mã).
 Mã: W_GT_N {w, n}, KPI_MISSING, OT_MONTH_CAP {hours, cap}, NET_NEGATIVE, NET_BELOW_MIN_WAGE,
 REGION_FALLBACK {region}, TIMESHEET_PENDING {days}, PAID_OUTSIDE_CONTRACT,
 OT_MANUAL_OVERRIDE {systemHours} (giờ OT nhập tay thay giờ hệ thống tính từ phiếu làm thêm),
 KPI_FIRST_MONTH (tháng đầu vào làm chưa có KPI: hệ số 1,0 nhân tỷ lệ công).
 */
public record PayrollWarning(String code, Map<String, Object> params) {

    public static final String W_GT_N = "W_GT_N";
    public static final String KPI_MISSING = "KPI_MISSING";
    public static final String KPI_NOT_LOCKED = "KPI_NOT_LOCKED";
    public static final String KPI_MANUAL_OVERRIDE = "KPI_MANUAL_OVERRIDE";
    public static final String KPI_FIRST_MONTH = "KPI_FIRST_MONTH";
    public static final String OT_MONTH_CAP = "OT_MONTH_CAP";
    public static final String NET_NEGATIVE = "NET_NEGATIVE";
    public static final String NET_BELOW_MIN_WAGE = "NET_BELOW_MIN_WAGE";
    public static final String REGION_FALLBACK = "REGION_FALLBACK";
    public static final String TIMESHEET_PENDING = "TIMESHEET_PENDING";
    public static final String PAID_OUTSIDE_CONTRACT = "PAID_OUTSIDE_CONTRACT";
    public static final String OT_MANUAL_OVERRIDE = "OT_MANUAL_OVERRIDE";

    public PayrollWarning {
        params = params == null || params.isEmpty() ? null : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }

    public static PayrollWarning of(String code) {
        return new PayrollWarning(code, null);
    }

    public static PayrollWarning of(String code, String k1, Object v1) {
        return new PayrollWarning(code, Map.of(k1, v1));
    }

    public static PayrollWarning of(String code, String k1, Object v1, String k2, Object v2) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(k1, v1);
        m.put(k2, v2);
        return new PayrollWarning(code, m);
    }
}
