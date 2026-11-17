# Cách phối hợp giữa người, Claude và Codex (cụm B: công và lương)

Mục đích: để Claude hay Codex làm tiếp cũng đúng như nhau. Độ chính xác nằm ở đặc tả, kịch bản test và CI, không nằm ở việc dùng công cụ nào.

## Vai trò

| Vai | Làm gì |
|---|---|
| Người (Trường) | Chốt nghiệp vụ, duyệt, push, merge |
| Claude | Đọc đặc tả, thiết kế, chia việc, viết phiếu việc, rà soát diff. Dùng cho việc cần suy luận |
| Codex hoặc agent khác | Cài đặt theo phiếu việc, chạy test, báo kết quả thật. Không tự thiết kế lại nghiệp vụ |

Mọi công cụ đều đọc `AGENTS.md` ở gốc repo (Claude đọc qua `CLAUDE.md`, đã trỏ sang `AGENTS.md`). Không có file riêng cho Codex.

## Quy trình mỗi việc

1. Đọc `docs/agent/STATE.md` để biết đang ở đâu, rồi đọc phiếu việc trong `docs/agent/tasks/`.
2. Giai đoạn đặc tả, luồng, kịch bản test: KHÔNG đọc code. Kịch bản test rút từ đặc tả. Chỉ khi có danh sách ca mới đọc code.
3. Cài đặt theo từng bước nhỏ (mỗi bước tối đa 3 file chính, không tính test, migration, docs).
4. Chạy test thật, báo số liệu thật. Test đỏ thì báo nguyên văn, không sửa kỳ vọng cho khớp code (trừ khi đặc tả đã đổi và ghi rõ).
5. Không commit, không push khi chưa được người cho phép. Người push.

## Quy tắc của Trường (bổ sung cho AGENTS.md)

- Trả lời tiếng Việt, ngắn; so sánh dùng bảng.
- Comment Java chỉ `/* */` (dòng giữa bắt đầu bằng một khoảng trắng rồi `*`, dòng cuối ` */`) hoặc `//`. Không Javadoc `/** */`, không `{@code}`.
- Thêm bảng mới thì vẽ ERD ở `docs/07` cùng lúc (`ErdDocumentationTest` sẽ đỏ nếu thiếu). Migration đặt tên `V<yyyyMMdd>_<n>__`, kiểm số chưa trùng ở mọi nhánh remote (`git ls-tree -r --name-only <nhánh> src/main/resources/db/migration`).
- Commit tiếng Anh ngắn, không Co-Authored-By, tối đa khoảng 7 commit mỗi nhánh, gom theo cụm có nghĩa.
- Không dùng git worktree. Không rebase, amend hoặc reset commit đã push (kiểm `git log origin/<nhánh>`); dùng merge hoặc commit mới.
- Trước khi sửa phần của người khác: `git fetch --all` và xem mọi nhánh. Không sửa code của module người khác, chỉ gọi service công khai của họ; cần thêm gì thì ghi vào phiếu và hỏi.
- Không ghi số lương, số tiền vào log ứng dụng hay audit meta.

## Chạy test cần Docker (Windows)

Bật Docker Desktop, chờ `docker info` có dòng Server, chạy `./mvnw -B -Dmaven.repo.local=D:/DevCache/maven-repo -Dtest='...' test`. Bật Docker Desktop một lần đầu phiên, cứ để chạy cả phiên (KHÔNG kill tiến trình `Docker*`, bật tắt lại rất chậm). Test xong chỉ dừng container do test tạo: `docker ps -q --filter label=org.testcontainers=true | ForEach-Object { docker stop $_ }`; giữ nguyên container dev (`hr-redis`, MinIO) nếu đang dùng. Cache để ở `D:\DevCache`. Nên viết script `.ps1` để làm tự động; log PowerShell `*>` là UTF-16, đọc bằng `tr -d '\000'`.

Trước khi mở PR: gộp `origin/main` vào nhánh rồi `./mvnw -B -ntp verify`. Test `FileStorageIntegrationTest.uploadWithDifferentSize...` đôi khi chập chờn trên CI (MinIO), chạy lại job là xanh.

## Mẫu báo cáo của người thực thi

Bước nào xong; danh sách file (đường dẫn đầy đủ); dòng Maven thật (chạy, lỗi, bỏ qua); xác nhận đã dừng container test; giả định đã chọn; mâu thuẫn đặc tả với code; ca không kịp làm; test đỏ nguyên văn.
