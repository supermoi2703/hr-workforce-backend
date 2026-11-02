"""Từ bytes ảnh → một khuôn mặt hợp lệ → embedding + ảnh thu nhỏ để lưu."""

from __future__ import annotations

import base64
import io
import time
from dataclasses import dataclass

import cv2
import numpy as np
from PIL import Image

from .config import Settings
from .engine import DetectedFace, FaceEngine

# Ảnh lớn hơn thế này thì thu nhỏ trước khi xử lý: khung hình webcam không cần độ phân giải cao hơn.
MAX_SIDE_PX = 1280
# Khung vuông lưu lại rộng hơn khung mặt để thấy cả tóc, cằm (giống ảnh thẻ).
THUMBNAIL_MARGIN = 1.8


class FaceError(Exception):
    """Lỗi do ảnh đầu vào (trả 422 kèm mã cho backend)."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


@dataclass
class EmbeddingResult:
    embedding: list[float]
    det_score: float
    bbox: list[float]
    face_count: int
    image_width: int
    image_height: int
    thumbnail_webp: str | None
    timing_ms: dict[str, float]


class FacePipeline:
    def __init__(self, engine: FaceEngine, settings: Settings):
        self.engine = engine
        self.settings = settings

    def process(self, content: bytes, with_thumbnail: bool) -> EmbeddingResult:
        started = time.perf_counter()
        img = decode(content, self.settings.max_image_bytes)
        decode_ms = (time.perf_counter() - started) * 1000

        faces, detect_ms = self.engine.timed(self.engine.detect, img)
        face = self._pick_single_face(faces)
        embedding, embed_ms = self.engine.timed(self.engine.embed, img, face)

        thumbnail = None
        thumb_ms = 0.0
        if with_thumbnail:
            thumbnail, thumb_ms = self.engine.timed(square_thumbnail, img, face, self.settings.thumbnail_px)

        return EmbeddingResult(
            embedding=[round(float(v), 6) for v in embedding],
            det_score=round(face.score, 4),
            bbox=[round(float(v), 1) for v in face.bbox],
            face_count=len(faces),
            image_width=img.shape[1],
            image_height=img.shape[0],
            thumbnail_webp=thumbnail,
            timing_ms={
                "decode": round(decode_ms, 1),
                "detect": round(detect_ms, 1),
                "embed": round(embed_ms, 1),
                "thumbnail": round(thumb_ms, 1),
                "total": round((time.perf_counter() - started) * 1000, 1),
            },
        )

    def _pick_single_face(self, faces: list[DetectedFace]) -> DetectedFace:
        if not faces:
            raise FaceError("NO_FACE", "No face found in the image")
        main = faces[0]
        # Người đứng xa phía sau (mặt nhỏ hơn nhiều) không tính; hai người cùng đứng gần camera thì từ chối.
        if len(faces) > 1 and faces[1].area >= main.area * self.settings.multi_face_area_ratio:
            raise FaceError("MULTIPLE_FACES", "More than one face in the image")
        if min(main.width, main.height) < self.settings.min_face_px:
            raise FaceError("FACE_TOO_SMALL", "The face is too small, move closer to the camera")
        return main


def decode(content: bytes, max_bytes: int) -> np.ndarray:
    if not content:
        raise FaceError("INVALID_IMAGE", "Empty image")
    if len(content) > max_bytes:
        raise FaceError("IMAGE_TOO_LARGE", "Image is too large")
    img = cv2.imdecode(np.frombuffer(content, dtype=np.uint8), cv2.IMREAD_COLOR)
    if img is None:
        raise FaceError("INVALID_IMAGE", "Cannot decode the image (use JPEG, PNG or WebP)")
    h, w = img.shape[:2]
    if max(h, w) > MAX_SIDE_PX:
        ratio = MAX_SIDE_PX / max(h, w)
        img = cv2.resize(img, (int(w * ratio), int(h * ratio)), interpolation=cv2.INTER_AREA)
    return img


def square_thumbnail(img: np.ndarray, face: DetectedFace, size: int) -> str:
    """Cắt vuông 1:1 quanh mặt (không phóng to ảnh gốc), thu về size x size, mã hóa WebP, trả base64."""
    cx = (face.bbox[0] + face.bbox[2]) / 2
    cy = (face.bbox[1] + face.bbox[3]) / 2
    half = max(face.width, face.height) * THUMBNAIL_MARGIN / 2
    h, w = img.shape[:2]
    # Khung vuông có thể tràn ra ngoài ảnh: phần tràn tô xám thay vì méo tỉ lệ.
    x1, y1, x2, y2 = int(cx - half), int(cy - half), int(cx + half), int(cy + half)
    pad = max(0, -x1, -y1, x2 - w, y2 - h)
    if pad:
        img = cv2.copyMakeBorder(img, pad, pad, pad, pad, cv2.BORDER_CONSTANT, value=(128, 128, 128))
        x1, y1, x2, y2 = x1 + pad, y1 + pad, x2 + pad, y2 + pad
    crop = cv2.resize(img[y1:y2, x1:x2], (size, size), interpolation=cv2.INTER_AREA)
    buffer = io.BytesIO()
    Image.fromarray(cv2.cvtColor(crop, cv2.COLOR_BGR2RGB)).save(buffer, format="WEBP", quality=80)
    return base64.b64encode(buffer.getvalue()).decode("ascii")
