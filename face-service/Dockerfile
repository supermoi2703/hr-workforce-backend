# face-service: FastAPI + onnxruntime (CPU). Model đóng sẵn trong image và kiểm SHA-256, để mọi nơi chạy
# (máy phụ, Cloud Run) dùng đúng cùng file model: khuôn mặt đăng ký ở nơi này so khớp đúng với ảnh xử lý ở nơi kia.

FROM python:3.11-slim AS models
WORKDIR /build
COPY scripts/download_models.py .
RUN python download_models.py /models \
 && cd /models/buffalo_l \
 && printf '%s  %s\n' \
      5838f7fe053675b1c7a08b633df49e7af5495cee0493c7dcf6697200b85b5b91 det_10g.onnx \
      4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43 w600k_r50.onnx \
    | sha256sum -c -

FROM python:3.11-slim
# libglib cho OpenCV (bản headless vẫn cần).
RUN apt-get update && apt-get install -y --no-install-recommends libglib2.0-0 && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY --from=models /models/buffalo_l /models/buffalo_l
COPY app ./app

# FACE_DET_SIZE=320: kích thước đã dùng khi đo và chốt ngưỡng (docs/ai-eval/face). Các nơi chạy phải giống nhau.
ENV FACE_MODEL_DIR=/models/buffalo_l \
    FACE_DET_SIZE=320 \
    FACE_THREADS=4 \
    PYTHONUNBUFFERED=1
EXPOSE 8000
HEALTHCHECK --interval=60s --timeout=5s --start-period=60s \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=4)"
# PORT do Cloud Run đặt; máy phụ để mặc định 8000.
# --limit-concurrency: quá 16 kết nối cùng lúc thì trả 503 ngay thay vì dồn hàng đợi (service mở ra internet).
CMD ["sh", "-c", "exec uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000} --limit-concurrency 16"]
