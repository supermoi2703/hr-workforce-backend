package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.WarningView;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.Payslip;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import com.hrmworkforce.backend.modules.payroll.service.PayrollQueryService.ResolvedFilter;
import com.hrmworkforce.backend.modules.payroll.service.PayrollQueryService.SheetFilter;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Xuất bảng lương một kỳ ra Excel (PR-34). Cùng bộ lọc và cùng phạm vi dữ liệu với bảng lương (PayrollQueryService.resolve):
 HR văn phòng chỉ xuất người trong phạm vi. Kỳ chưa CALCULATED trở lên hoặc không có phiếu nào khớp thì 409
 PAYROLL_SHEET_EMPTY. Đọc phiếu theo trang 500 dòng, ghi bằng SXSSFWorkbook (một cửa sổ dòng trong bộ nhớ); file chỉ nằm
 trong bộ nhớ của yêu cầu, không lưu trên server. Audit PAYROLL_SHEET_EXPORTED: ai, kỳ, bộ lọc, số dòng; KHÔNG có số tiền.
 */
@Service
@RequiredArgsConstructor
public class PayrollExportService {

    static final int PAGE_SIZE = 500;
    private static final int WINDOW_ROWS = 200;
    static final List<String> HEADERS = List.of("Mã NV", "Họ tên", "Văn phòng", "Loại hợp đồng", "Công (W)",
            "Công chuẩn (N)", "Khối A", "Khối B", "ADJUST", "Gross", "BH NLĐ", "Thuế TNCN", "Net",
            "Không khấu trừ", "Cảnh báo");

    private final PayrollPeriodService periodService;
    private final PayrollQueryService queryService;
    private final PayslipRepository payslipRepository;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final AuditService auditService;

    public record Export(byte[] content, String filename, int rows) {
    }

    @Transactional
    public Export export(YearMonth month, SheetFilter filter) {
        PayrollPeriod period = periodService.get(month);
        ResolvedFilter f = queryService.resolve(filter);
        if (isBeforeCalculation(period.getStatus()) || f.empty()) {
            throw new BusinessException(ErrorCode.PAYROLL_SHEET_EMPTY);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int rows;
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(WINDOW_ROWS)) {
            Sheet sheet = workbook.createSheet("Bang luong " + month);
            CellStyle bold = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            bold.setFont(font);
            CellStyle money = workbook.createCellStyle();
            DataFormat format = workbook.createDataFormat();
            money.setDataFormat(format.getFormat("#,##0"));
            CellStyle days = workbook.createCellStyle();
            days.setDataFormat(format.getFormat("0.0##"));

            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.size(); i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(HEADERS.get(i));
                cell.setCellStyle(bold);
            }
            int rowIndex = 1;
            int pageNumber = 0;
            Page<Payslip> page;
            do {
                page = payslipRepository.sheet(period.getId(), f.allOffices(), f.officeFilter(), f.allEmployees(),
                        f.ids(), f.warningMode(), f.anyType(), f.warningType(),
                        PageRequest.of(pageNumber++, PAGE_SIZE));
                Map<UUID, EmployeeSummary> people = new HashMap<>();
                employeeQueryService.findByIds(page.getContent().stream().map(Payslip::getEmployeeId).toList())
                        .forEach(e -> people.put(e.id(), e));
                Map<UUID, OrgUnitRefResponse> offices = orgQueryService.officeRefs(
                        page.getContent().stream().map(Payslip::getOfficeId).filter(Objects::nonNull)
                                .collect(Collectors.toSet()));
                for (Payslip p : page.getContent()) {
                    writeRow(sheet.createRow(rowIndex++), p, people.get(p.getEmployeeId()),
                            p.getOfficeId() == null ? null : offices.get(p.getOfficeId()), money, days);
                }
            } while (page.hasNext());
            rows = rowIndex - 1;
            sheet.createFreezePane(0, 1);
            int[] widths = {12, 28, 20, 16, 10, 12, 16, 16, 14, 16, 14, 14, 16, 14, 40};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            Sheet note = workbook.createSheet("Ghi chu");
            note.createRow(0).createCell(0).setCellValue(
                    "Tệp chứa dữ liệu lương, chỉ dùng nội bộ, không chia sẻ. File contains salary data: do not share.");
            note.setColumnWidth(0, 100 * 256);
            try {
                workbook.write(out);
            } finally {
                workbook.dispose();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (rows == 0) {
            throw new BusinessException(ErrorCode.PAYROLL_SHEET_EMPTY);
        }
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_SHEET_EXPORTED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .meta("month", month.toString())
                .meta("officeId", filter.officeId() == null ? null : filter.officeId().toString())
                .meta("departmentId", filter.departmentId() == null ? null : filter.departmentId().toString())
                .meta("hasWarning", filter.hasWarning() == null ? null : filter.hasWarning().toString())
                .meta("warningType", f.anyType() ? null : f.warningType())
                .meta("q", filter.q() == null || filter.q().isBlank() ? null : filter.q().strip())
                .meta("rows", rows));
        return new Export(out.toByteArray(), "payroll-" + month + ".xlsx", rows);
    }

    private void writeRow(Row row, Payslip p, EmployeeSummary person, OrgUnitRefResponse office, CellStyle money,
                          CellStyle days) {
        row.createCell(0).setCellValue(person == null || person.employeeCode() == null ? "" : person.employeeCode());
        row.createCell(1).setCellValue(person == null || person.fullName() == null ? "" : person.fullName());
        row.createCell(2).setCellValue(office == null ? "" : office.name());
        row.createCell(3).setCellValue(p.getContractType() == null ? "" : p.getContractType());
        number(row, 4, p.getPaidDays(), days);
        number(row, 5, p.getStandardDays(), days);
        number(row, 6, p.getBlockA(), money);
        number(row, 7, p.getBlockB(), money);
        number(row, 8, p.getAdjustTotal(), money);
        number(row, 9, p.getGross(), money);
        number(row, 10, p.getSiEmployee(), money);
        number(row, 11, p.getPit(), money);
        number(row, 12, p.getNet(), money);
        row.createCell(13).setCellValue(p.isNonDeductible() ? "Có" : "");
        row.createCell(14).setCellValue(warningText(queryService.warnings(p.getWarnings())));
    }

    private static void number(Row row, int column, BigDecimal value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value == null ? 0d : value.doubleValue());
        cell.setCellStyle(style);
    }

    // Mã cảnh báo kèm tham số (không dịch): W_GT_N(w=23, n=22); phiếu cũ thì câu gốc.
    private static String warningText(List<WarningView> warnings) {
        return warnings.stream().map(w -> {
            if (w.text() != null) {
                return w.text();
            }
            if (w.params() == null || w.params().isEmpty()) {
                return w.code();
            }
            return w.code() + "(" + w.params().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                    .collect(Collectors.joining(", ")) + ")";
        }).collect(Collectors.joining("; "));
    }

    private static boolean isBeforeCalculation(PayrollPeriodStatus status) {
        return status == PayrollPeriodStatus.OPEN || status == PayrollPeriodStatus.LOCKED;
    }
}
