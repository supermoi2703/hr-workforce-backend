package com.hrmworkforce.backend.modules.payroll.service;

import java.util.UUID;

// Lời nhắn đầu mail (intro) chỉ nằm trong bộ nhớ theo sự kiện, không lưu DB, log hay audit.
// Có dòng PENDING mới của kỳ; bộ nghe sau commit sẽ gửi mail thật.
public record PayslipMailQueuedEvent(UUID periodId, String intro) {
}
