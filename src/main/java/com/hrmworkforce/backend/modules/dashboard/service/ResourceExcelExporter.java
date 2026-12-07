package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.PersonUtilization;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * File Excel của khối Nguồn lực: một dòng mỗi người, cùng số liệu và phạm vi với API. {@link SXSSFWorkbook} chỉ giữ một
 * cửa sổ dòng trong bộ nhớ, phần còn lại ghi ra file tạm, nên 1.000 người không tốn bộ nhớ.
 */
@Component
public class ResourceExcelExporter {

    private static final int WINDOW_ROWS = 200;
    static final List<String> HEADERS = List.of("Mã NV", "Họ tên", "Văn phòng", "Phòng ban", "Kế hoạch (%)",
            "Thực tế 4 tuần qua (%)", "Tính phí (%)", "Tuần cao nhất (%)", "Chưa có việc", "Vùng");

    public void write(ResourceDashboardService.Snapshot snapshot, OutputStream out) throws IOException {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(WINDOW_ROWS)) {
            // Tên sheet tối đa 31 ký tự: khoảng ngày nằm ở tên file.
            Sheet sheet = workbook.createSheet("Nguon luc");
            CellStyle bold = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            bold.setFont(font);

            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.size(); i++) {
                header.createCell(i).setCellValue(HEADERS.get(i));
                header.getCell(i).setCellStyle(bold);
            }
            int index = 1;
            for (PersonUtilization person : snapshot.people()) {
                Row row = sheet.createRow(index++);
                row.createCell(0).setCellValue(person.person().employeeCode());
                row.createCell(1).setCellValue(person.person().fullName());
                row.createCell(2).setCellValue(person.person().office() == null ? ""
                        : person.person().office().name());
                row.createCell(3).setCellValue(person.person().department() == null ? ""
                        : person.person().department().name());
                row.createCell(4).setCellValue(person.plannedPercent());
                if (person.actualPercent() != null) {
                    row.createCell(5).setCellValue(person.actualPercent());
                }
                row.createCell(6).setCellValue(person.billablePercent());
                row.createCell(7).setCellValue(person.maxDailyPercent());
                row.createCell(8).setCellValue(person.bench() ? "Có" : "");
                row.createCell(9).setCellValue(zoneLabel(person.zone()));
            }
            sheet.createFreezePane(0, 1);
            int[] widths = {12, 28, 18, 24, 14, 12, 12, 18, 14, 20};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            try {
                workbook.write(out);
            } finally {
                workbook.dispose();
            }
        }
    }

    /** Vùng tải (README module project mục 7.2) bằng chữ trong file. */
    static String zoneLabel(WorkloadZone zone) {
        return switch (zone) {
            case GREEN -> "Xanh";
            case YELLOW -> "Vàng (cần thỏa thuận)";
            case RED -> "Đỏ (quá tải)";
        };
    }
}
