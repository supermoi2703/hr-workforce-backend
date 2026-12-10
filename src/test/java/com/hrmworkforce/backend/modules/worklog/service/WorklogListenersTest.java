package com.hrmworkforce.backend.modules.worklog.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorklogListenersTest {

    @Test
    void taskLinkOpensTheTaskInItsProject() {
        assertThat(WorklogListeners.taskLink("HRM-16")).isEqualTo("/projects/HRM?tab=list&task=HRM-16");
        // Mã dự án có dấu gạch: lấy phần trước dấu gạch cuối
        assertThat(WorklogListeners.taskLink("AI-LAB-3")).isEqualTo("/projects/AI-LAB?tab=list&task=AI-LAB-3");
    }
}
