# face-service — Tính embedding khuôn mặt (AI-1)

Dịch vụ Python (FastAPI + onnxruntime CPU) **chỉ tính toán, không lưu gì**: nhận một ảnh, tìm đúng một khuôn mặt,
trả về embedding 512 số và một ảnh vuông WebP quanh mặt. So khớp, lưu embedding, quyết định chấm công đều ở backend
Spring (`modules/face`, `modules/attendance`). Trình duyệt không gọi thẳng service này.

| Thành phần | Chọn | Lý do |
|---|---|---|
| Phát hiện mặt | SCRFD-10GF (`det_10g.onnx`) | Kèm 5 điểm mốc để căn mặt |
| Embedding | ArcFace ResNet50 @ WebFace600K (`w600k_r50.onnx`) | Bộ `buffalo_l` của InsightFace; tốt hơn hẳn `buffalo_s` với mặt Đông Á (MR-ALL 91,25 so với 71,87) |
| Chạy model | `onnxruntime` trực tiếp, không cài gói `insightface` | Gói `insightface` phải biên dịch C++ trên Windows (cần MSVC) |

> **Giấy phép:** code MIT, nhưng model của InsightFace chỉ dùng cho nghiên cứu phi thương mại. Ghi rõ trong báo cáo.

## API

| Method | Path | Ghi chú |
|---|---|---|
| GET | `/health` | Không cần khóa |
| POST | `/v1/embeddings?thumbnail=true` | Header `X-Internal-Key`; multipart `image` (JPEG/PNG/WebP, tối đa 5 MB) |

Kết quả `200`: `{model, embedding[512], detScore, bbox, faceCount, imageWidth, imageHeight, thumbnailWebp (base64), timingMs}`.
Lỗi ảnh `422 {code, message}`: `NO_FACE`, `MULTIPLE_FACES` (mặt thứ hai to ≥ 40% mặt chính), `FACE_TOO_SMALL`
(< 60 px), `INVALID_IMAGE`, `IMAGE_TOO_LARGE`. Thiếu / sai khóa: `401`.

## Chạy ở máy (Windows)

```bash
# venv và model để ngoài ổ C
python -m venv D:/DevCache/venvs/face-service
D:/DevCache/venvs/face-service/Scripts/python -m pip install -r requirements-dev.txt
D:/DevCache/venvs/face-service/Scripts/python scripts/download_models.py D:/DevCache/insightface/models

# chạy (từ thư mục face-service)
set FACE_MODEL_DIR=D:/DevCache/insightface/models/buffalo_l
set FACE_SERVICE_KEY=dev-face-key
D:/DevCache/venvs/face-service/Scripts/python -m uvicorn app.main:app --port 8000
```

Backend: `app.ai.face.enabled=true`, `url=http://localhost:8000`, `internal-key` trùng `FACE_SERVICE_KEY`
(xem `application.yaml.example`). face-service tắt thì API khuôn mặt trả `503`, phần còn lại của app vẫn chạy.

| Biến | Mặc định | Ghi chú |
|---|---|---|
| `FACE_MODEL_DIR` | `models/buffalo_l` | Chứa `det_10g.onnx`, `w600k_r50.onnx` |
| `FACE_SERVICE_KEY` | (bắt buộc) | Thiếu thì không khởi động |
| `FACE_DET_SIZE` | `640` | `320` nhanh hơn khoảng 3 lần, đủ cho kiosk/webcam (mặt gần) — xem kết quả đo |
| `FACE_THREADS` | `4` | Số luồng onnxruntime; nhiều hơn chưa chắc nhanh hơn (đo trên i5-13500H: 4 nhanh nhất) |
| `FACE_MIN_FACE_PX` | `60` | |

Docker: `docker build -t face-service .` (model `buffalo_l` tải và kiểm SHA-256 ngay lúc build, `FACE_DET_SIZE=320`),
chạy với `-e FACE_SERVICE_KEY=...`. Mọi nơi chạy phải dùng cùng image để embedding so khớp được với nhau.

## Đo độ chính xác (cổng AI-1)

```bash
python -m eval.run_eval --lfw 1000 --data-home D:/DevCache/scikit_learn_data   # bộ LFW công khai
python -m eval.run_eval --folder D:/DevCache/face-eval                          # ảnh tự chụp: <người>/*.jpg
```

Kết quả và ngưỡng đã chốt: `docs/ai-eval/face/README.md`. Ảnh tự chụp không commit (dữ liệu sinh trắc học).

## Test

```bash
python -m pytest                       # API, khóa nội bộ, lỗi ảnh (không cần model)
# thêm test với model thật + LFW:
set LFW_DATA_HOME=D:/DevCache/scikit_learn_data
python -m pytest
```

## Deploy (chốt 04/12/2026)

- **Máy phụ Ubuntu (bản chính):** chép thư mục này sang máy, tạo `deploy/.env` chứa `FACE_SERVICE_KEY=<chuỗi ngẫu nhiên>`
  (quyền 600), rồi `cd deploy && docker compose up -d --build`. Service chỉ nghe ở `127.0.0.1:8000`; ra internet bằng
  `sudo tailscale funnel --bg --https=8443 http://127.0.0.1:8000`.
- **Cloud Run (bản dự phòng):** cùng Dockerfile, 1 GiB RAM, cùng `FACE_SERVICE_KEY`.
- Backend: `app.ai.face.url` = bản chính, `fallback-url` = bản dự phòng (xem `docs/05` mục 10).

## RAM và tốc độ

- Windows (28/10): khoảng 270 MB lúc rảnh, 400 MB sau vài request.
- Máy phụ i5-5200U (04/12, 30 ảnh LFW, qua Docker): 390–440 MB; p50 0,33 s, p95 0,36 s mỗi ảnh.
- Render free (512 MB, 0,1 CPU) không đủ cho `buffalo_l` với tốc độ dưới 1 giây.
