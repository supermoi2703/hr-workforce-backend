# Đánh giá nhận diện khuôn mặt (AI-1)

Kết quả đo `face-service` để đối chiếu với cổng AI-1 (`04` mục 5.3). Chỉ ghi số liệu, không lưu ảnh: ảnh khuôn mặt là
dữ liệu sinh trắc học, không commit.

## 1. Bộ dữ liệu và cách đo

| Mục | Giá trị |
|---|---|
| Ngày đo | 28/10/2026 |
| Bộ dữ liệu | LFW công khai, 1.000 cặp ảnh |
| Model | `buffalo_l`: SCRFD-10GF phát hiện mặt, ArcFace ResNet50 tính embedding |
| Kích thước phát hiện | 320 (`FACE_DET_SIZE`, theo tên file log `eval-320.log`) |
| Cách chạy | Xử lý lần lượt từng ảnh trên một máy, không có người dùng đồng thời |
| Lệnh | `python -m eval.run_eval --lfw 1000 --data-home D:/DevCache/scikit_learn_data` |

Có 204 ảnh bị từ chối vì nhiều khuôn mặt (`MULTIPLE_FACES`), nên số cặp được chấm là 808: 397 cặp cùng người và 411 cặp
khác người.

## 2. Kết quả

Điểm cosine:

| Nhóm | Số cặp | Thấp nhất | Trung vị | Cao nhất |
|---|---|---|---|---|
| Cùng người | 397 | 0,014 | 0,691 | 0,906 |
| Khác người | 411 | -0,212 | 0,000 | 0,209 |

Theo ngưỡng:

| Ngưỡng | Cùng người đạt | Khác người bị nhận nhầm |
|---|---|---|
| 0,25 | 98,99% | 0,00% |
| 0,30 | 98,99% | 0,00% |
| 0,35 | 98,99% | 0,00% |
| 0,40 | 98,99% | 0,00% |
| 0,45 | 97,98% | 0,00% |
| 0,50 | 95,72% | 0,00% |
| 0,55 | 91,18% | 0,00% |
| 0,60 | 82,37% | 0,00% |

Điểm cao nhất của người khác là 0,209, nên ngưỡng phải lớn hơn mức này và có khoảng an toàn.

Thời gian mỗi ảnh gồm giải mã, phát hiện mặt và tính embedding, trên 1.796 ảnh: p50 335 ms, p95 1.246 ms, cao nhất
2.064 ms.

## 3. Ngưỡng đang dùng

Lưu ở `policy_settings`, sửa được không cần deploy.

| Tham số | Giá trị | Ý nghĩa |
|---|---|---|
| `face.match_high` | 0,45 | Từ mức này trở lên là khớp cao, tự ghi nhận |
| `face.match_low` | 0,30 | Dưới mức này là không nhận ra; ở giữa thì người chấm xác nhận |
| `face.match_margin` | 0,08 | Kiosk: khoảng cách tối thiểu giữa người đứng đầu và người thứ hai |
| `face.enroll_min_similarity` | 0,40 | Đăng ký: mọi cặp ảnh mẫu phải giống nhau ít nhất mức này |

Với `face.match_high` = 0,45, kết quả trên LFW là 97,98% cùng người đạt và 0,00% khác người bị nhận nhầm.

## 4. Đối chiếu với cổng AI-1

| Tiêu chí | Kết quả | Trạng thái |
|---|---|---|
| Cùng người đạt ngưỡng ít nhất 19/20 lần (95%) | 97,98% trên LFW | Đạt trên bộ công khai, **chưa đo trên ảnh thành viên** |
| Khác người 20/20 lần dưới ngưỡng | 0,00% nhận nhầm trên LFW | Đạt trên bộ công khai, **chưa đo trên ảnh thành viên** |
| Mỗi ảnh dưới 1 giây | p50 335 ms, p95 1.246 ms | Đạt ở trung vị, **chưa đạt ở p95** |
| Đã chốt ngưỡng | Mục 3 | Đạt |

## 5. Giới hạn

- Cổng AI-1 đặt ra cho ảnh của thành viên có đồng ý. LFW chủ yếu là ảnh người nổi tiếng, nên kết quả chưa thay thế được
  bài đo đó. Đo bằng: `python -m eval.run_eval --folder D:/DevCache/face-eval` (ảnh `<người>/*.jpg`).
- Đây không phải kiểm thử tải. Bài đo nhiều người chấm cùng lúc là việc H.1 (`04` sprint 4).
- Thời gian đo trên máy phát triển, chưa phải máy demo.
