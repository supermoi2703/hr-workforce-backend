# Module `worklog` — Log giờ trên việc

Việc 3.14. Đặc tả: `docs/de-xuat/dieu-phoi-cong-viec.md`. Module này đọc `project` qua `TaskQueryService` và `leave` qua
`LeaveQueryService`. `project` không đọc ngược lại: giờ đã log nằm sẵn ở `work_items.logged_minutes`.

## Luật

| Luật | Giá trị |
|---|---|
| Ai log | PM, thành viên của dự án (`LOG_WORK`) |
| Bước | Chia hết cho 15 phút, tối đa 960 phút một lần |
| Không log được | Ngày tương lai, ngày nghỉ cả ngày đã duyệt |
| Giờ còn lại | Tự trừ khi log, tự cộng lại khi xoá; người log nhập số khác được |
| Xoá | Chỉ người log |

## API

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/tasks/{taskId}/worklogs` | Xem việc |
| POST | `/api/tasks/{taskId}/worklogs` `{workDate, minutes, note, remainingMinutes}` | `LOG_WORK` |
| DELETE | `/api/worklogs/{id}` | Chính người log |

## Chưa làm

Nộp tuần, duyệt, khoá kỳ, đối chiếu chấm công (3.15). Cột `worklogs.status` đã chừa sẵn, hiện luôn là `DRAFT`. OT chưa chốt:
xem `docs/de-xuat/du-an-task-worklog-gop-y.md` mục 5.
