package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;

final class TimesheetOfficeClosingFixtures {

    private TimesheetOfficeClosingFixtures() {}

    static void closeAll(TimesheetOfficeClosingService service, String month) {
        service.list(month).stream().filter(office -> office.status() != OfficeStatus.CLOSED)
                .forEach(office -> service.close(month, office.officeId()));
    }
}
