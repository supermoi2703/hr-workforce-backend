package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.CheckItem;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollInputRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Bộ phiếu của kỳ CALCULATED còn dùng để gửi duyệt được không (rà soát A1 #4, #5):
  - INPUTS_CHANGED: khoản nhập hiện hành đã đổi (thêm, sửa, xóa) sau lần tính cuối, phiếu đang mang số cũ;
  - CALC_ERRORS {count}: lần tính cuối có người thuộc diện tính lương nhưng không ra phiếu (thiếu mức lương, lịch...).
 So bằng dấu vân tay danh sách id khoản nhập hiện hành (sửa = dòng mới id mới), không so mốc giờ nên không lệch đồng hồ.
 Kỳ tính trước khi có dấu vân tay thì bỏ qua INPUTS_CHANGED.
 */
@Service
@RequiredArgsConstructor
public class PayrollResultGuard {

    static final String FINGERPRINT_KEY = "inputsFingerprint";

    private final PayrollInputRepository inputRepository;
    private final JsonMapper jsonMapper;

    static String fingerprint(Collection<UUID> inputIds) {
        StringBuilder joined = new StringBuilder();
        inputIds.stream().map(UUID::toString).sorted().forEach(id -> joined.append(id).append(','));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(joined.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    String currentFingerprint(UUID periodId) {
        return fingerprint(inputRepository.findByPeriodIdAndCurrentTrueOrderByEmployeeIdAscCreatedAtAscIdAsc(periodId)
                .stream().map(PayrollInput::getId).toList());
    }

    // Chỉ có nghĩa với kỳ đã tính; trả danh sách chặn (rỗng = gửi duyệt được).
    public List<CheckItem> problems(PayrollPeriod period) {
        List<CheckItem> out = new ArrayList<>();
        if (period.getSummary() == null) {
            return out;
        }
        JsonNode summary = jsonMapper.readTree(period.getSummary());
        JsonNode saved = summary.get(FINGERPRINT_KEY);
        if (saved != null && !saved.isNull() && !saved.asString().equals(currentFingerprint(period.getId()))) {
            out.add(new CheckItem("INPUTS_CHANGED", 1, null));
        }
        JsonNode errors = summary.get("errors");
        long errorCount = errors == null ? 0 : errors.asLong();
        if (errorCount > 0) {
            out.add(new CheckItem("CALC_ERRORS", errorCount, Map.of("count", errorCount)));
        }
        return out;
    }

    public void assertSubmittable(PayrollPeriod period) {
        for (CheckItem problem : problems(period)) {
            if (problem.code().equals("INPUTS_CHANGED")) {
                throw new BusinessException(ErrorCode.PAYROLL_RECALC_REQUIRED);
            }
            throw new BusinessException(ErrorCode.PAYROLL_CALC_HAS_ERRORS,
                    "%d employee(s) could not be calculated; fix them and recalculate".formatted(problem.count()));
        }
    }
}
