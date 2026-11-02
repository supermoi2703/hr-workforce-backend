# face-service: FastAPI + onnxruntime (CPU). Model KHÔNG nằm trong image: mount vào /models/buffalo_l.
FROM python:3.11-slim

# libgl/libglib cho OpenCV (bản headless vẫn cần libglib).
RUN apt-get update && apt-get install -y --no-install-recommends libglib2.0-0 && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY app ./app

ENV FACE_MODEL_DIR=/models/buffalo_l \
    FACE_THREADS=2 \
    PYTHONUNBUFFERED=1
EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
