package com.hrmworkforce.backend.modules.ai.policyqa;

import java.util.Set;

/**
 * Tham số chính sách được phép đưa giá trị HIỆN HÀNH vào câu trả lời. Chỉ gồm quy định mà mọi nhân viên được biết.
 * <p>
 * Luôn loại (không có trong danh sách): ngưỡng nhận diện khuôn mặt {@code face.*}, cửa sổ chống chấm trùng, tham số
 * vận hành khi chốt công, làm tròn công, cảnh báo hợp đồng, giới hạn phân bổ, KPI, đơn vị làm tròn lương, tỷ lệ phía
 * công ty. Lộ các giá trị này giúp người ta qua mặt hệ thống hoặc không phải việc của nhân viên.
 * <p>
 * Là hằng số trong code (không phải cấu hình) để file cấu hình không vô tình mở rộng; thêm khóa phải qua review và có
 * test ({@code PolicyParameterWhitelistTest}). Mỗi khóa mới cũng cần nhãn tiếng Việt và tiếng Anh ở frontend
 * ({@code features/policy-qa/parameter-labels.ts} và {@code PolicyQa.parameters.labels} trong messages); khóa thiếu
 * nhãn sẽ không được hiển thị.
 */
public final class PolicyParameterWhitelist {

    private static final Set<String> KEYS = Set.of(
            // Nghỉ phép
            "leave.annual_days", "leave.min_notice_days", "leave.backdate_max_days", "leave.max_request_days",
            // Làm việc từ xa
            "remote.max_personal_days_per_week", "remote.max_personal_days_per_month", "remote.min_notice_days",
            "remote.allow_probation", "remote.allow_intern",
            // Chấm công dành cho nhân viên
            "attendance.remote_requires_punch", "attendance.remote_min_span_percent", "attendance.min_span_percent",
            // Giờ làm
            "calendar.work_start", "schedule.start_earliest", "schedule.start_latest", "schedule.start_step_minutes",
            "schedule.effective_delay_days", "schedule.max_changes_per_month",
            // Duyệt
            "approval.leave_hr_step_min_days",
            // Lương theo luật (quy định chung, không phải lương của ai)
            "payroll.rate_social", "payroll.rate_health", "payroll.rate_unemployment", "payroll.base_salary",
            "payroll.region_min_wage", "payroll.insurance_cap_multiple", "payroll.personal_deduction",
            "payroll.dependent_deduction",
            "payroll.tax_bracket_1_upto", "payroll.tax_bracket_2_upto", "payroll.tax_bracket_3_upto",
            "payroll.tax_bracket_4_upto",
            "payroll.tax_bracket_1_rate", "payroll.tax_bracket_2_rate", "payroll.tax_bracket_3_rate",
            "payroll.tax_bracket_4_rate", "payroll.tax_bracket_5_rate",
            "payroll.lunch_exempt_cap", "payroll.hours_per_day",
            "payroll.ot_rate_normal", "payroll.ot_rate_weekly_off", "payroll.ot_rate_holiday",
            "payroll.ot_monthly_hour_cap", "payroll.ot_yearly_hour_cap",
            "payroll.complaint_days");

    private PolicyParameterWhitelist() {
    }

    public static boolean allows(String key) {
        return KEYS.contains(key);
    }

    public static Set<String> keys() {
        return KEYS;
    }
}
