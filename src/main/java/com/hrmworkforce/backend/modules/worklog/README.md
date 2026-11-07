# Module `worklog` — Log giờ trên việc

Việc 3.14. Đặc tả: `docs/de-xuat/dieu-phoi-cong-viec.md`. Module này đọc `project` qua `TaskQueryService` và `leave` qua
`LeaveQueryService`. `project` không đọc ngược lại: giờ đã log nằm sẵn ở `work_items.logged_minutes`.

## Luật

| Luật | Giá trị |
|---|---|
| Ai log | PM, thành viên của dự án, phải đúng vai trò vào **ngày được log** |
| Bước | Chia hết cho 15 phút |
| Không log được | Ngày tương lai, quá 30 ngày, ngày không làm việc, ngày nghỉ cả ngày, việc đã huỷ, việc xong quá 7 ngày |
| Trần | Tổng mọi việc 8 giờ một ngày, nghỉ nửa ngày 4 giờ |
| Ghi chú | Chỉ người log và người có `EDIT_ANY_TASK` đọc được |
| Đồng thời | Khoá theo người để không vượt trần, khoá dòng việc để không mất giờ |
| Giờ còn lại | Tự trừ khi log, tự cộng lại khi xoá; người log nhập số khác được |
| Xoá | Chỉ người log, dự án chưa đóng |

## API

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/tasks/{taskId}/worklogs` | Xem việc |
| POST | `/api/tasks/{taskId}/worklogs` `{workDate, minutes, note, remainingMinutes}` | `LOG_WORK` |
| DELETE | `/api/worklogs/{id}` | Chính người log |

## Chưa làm

Nộp tuần, duyệt, khoá kỳ, đối chiếu chấm công (3.15). Cột `worklogs.status` đã chừa sẵn, hiện luôn là `DRAFT`. OT chưa chốt:
xem `docs/de-xuat/du-an-task-worklog-gop-y.md` mục 5.
