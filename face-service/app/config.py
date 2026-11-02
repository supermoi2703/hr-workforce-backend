"""Cấu hình đọc từ biến môi trường (không có file cấu hình riêng)."""

import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    # Thư mục chứa det_10g.onnx và w600k_r50.onnx (bộ buffalo_l của InsightFace).
    model_dir: Path
    model_name: str
    # Khóa backend gửi kèm header X-Internal-Key; thiếu hoặc sai thì trả 401.
    internal_key: str
    det_size: int
    det_threshold: float
    # Mặt nhỏ hơn số pixel này (cạnh ngắn của khung mặt) thì từ chối: quá xa camera, embedding kém.
    min_face_px: int
    # Mặt thứ hai có diện tích >= tỉ lệ này so với mặt lớn nhất thì coi là có nhiều người trong khung.
    multi_face_area_ratio: float
    thumbnail_px: int
    threads: int
    max_image_bytes: int


def load_settings() -> Settings:
    return Settings(
        model_dir=Path(os.getenv("FACE_MODEL_DIR", "models/buffalo_l")),
        model_name=os.getenv("FACE_MODEL_NAME", "buffalo_l"),
        internal_key=os.getenv("FACE_SERVICE_KEY", ""),
        det_size=int(os.getenv("FACE_DET_SIZE", "640")),
        det_threshold=float(os.getenv("FACE_DET_THRESHOLD", "0.5")),
        min_face_px=int(os.getenv("FACE_MIN_FACE_PX", "60")),
        multi_face_area_ratio=float(os.getenv("FACE_MULTI_FACE_AREA_RATIO", "0.4")),
        thumbnail_px=int(os.getenv("FACE_THUMBNAIL_PX", "320")),
        threads=int(os.getenv("FACE_THREADS", "4")),
        max_image_bytes=int(os.getenv("FACE_MAX_IMAGE_BYTES", str(5 * 1024 * 1024))),
    )
