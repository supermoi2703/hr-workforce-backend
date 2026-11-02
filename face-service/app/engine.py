"""Phát hiện mặt (SCRFD) và tính embedding (ArcFace) bằng file ONNX của bộ buffalo_l.

Chạy thẳng onnxruntime thay vì cài gói `insightface`: gói đó phải biên dịch C++ trên Windows (cần MSVC),
còn ở đây chỉ cần 2 file model và vài chục dòng hậu xử lý, chép theo cách làm của InsightFace.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field

import cv2
import numpy as np
import onnxruntime as ort

from .config import Settings

# Vị trí chuẩn của 5 điểm mốc (mắt trái, mắt phải, mũi, khóe miệng trái, khóe miệng phải) trên ảnh 112x112
# mà ArcFace được huấn luyện. Căn mặt về đúng 5 điểm này trước khi tính embedding.
ARCFACE_DST = np.array(
    [[38.2946, 51.6963], [73.5318, 51.5014], [56.0252, 71.7366], [41.5493, 92.3655], [70.7299, 92.2041]],
    dtype=np.float32,
)
FEAT_STRIDES = (8, 16, 32)

# Model khai báo sẵn kích thước đầu ra cho ảnh 640; chạy ảnh nhỏ hơn thì onnxruntime cảnh báo lệch kích thước
# (vô hại, model vẫn chạy đúng). Chỉ in lỗi thật.
ort.set_default_logger_severity(3)
NUM_ANCHORS = 2
NMS_THRESHOLD = 0.4


@dataclass
class DetectedFace:
    bbox: np.ndarray  # x1, y1, x2, y2 trên ảnh gốc
    score: float
    kps: np.ndarray  # 5 x 2

    @property
    def width(self) -> float:
        return float(self.bbox[2] - self.bbox[0])

    @property
    def height(self) -> float:
        return float(self.bbox[3] - self.bbox[1])

    @property
    def area(self) -> float:
        return self.width * self.height


@dataclass
class Timing:
    detect_ms: float = 0.0
    embed_ms: float = 0.0
    extra: dict[str, float] = field(default_factory=dict)


class FaceEngine:
    def __init__(self, settings: Settings):
        self.settings = settings
        options = ort.SessionOptions()
        options.intra_op_num_threads = settings.threads
        providers = ["CPUExecutionProvider"]
        self.detector = ort.InferenceSession(str(settings.model_dir / "det_10g.onnx"), options, providers=providers)
        self.recognizer = ort.InferenceSession(str(settings.model_dir / "w600k_r50.onnx"), options, providers=providers)
        self._det_input = self.detector.get_inputs()[0].name
        self._rec_input = self.recognizer.get_inputs()[0].name
        self._anchor_cache: dict[tuple[int, int, int], np.ndarray] = {}

    # ---------- phát hiện mặt ----------

    def detect(self, img: np.ndarray) -> list[DetectedFace]:
        size = self.settings.det_size
        h, w = img.shape[:2]
        # Thu nhỏ giữ nguyên tỉ lệ, đặt vào góc trên trái của khung vuông size x size (giống InsightFace).
        if h / w > 1.0:
            new_h, new_w = size, int(size * w / h)
        else:
            new_w, new_h = size, int(size * h / w)
        scale = new_h / h
        canvas = np.zeros((size, size, 3), dtype=np.uint8)
        canvas[:new_h, :new_w] = cv2.resize(img, (new_w, new_h))
        blob = cv2.dnn.blobFromImage(canvas, 1.0 / 128, (size, size), (127.5, 127.5, 127.5), swapRB=True)
        outputs = self.detector.run(None, {self._det_input: blob})

        scores_all, boxes_all, kps_all = [], [], []
        for idx, stride in enumerate(FEAT_STRIDES):
            scores = outputs[idx].reshape(-1)
            boxes = outputs[idx + len(FEAT_STRIDES)] * stride
            kps = outputs[idx + 2 * len(FEAT_STRIDES)] * stride
            centers = self._anchor_centers(size // stride, size // stride, stride)
            keep = np.where(scores >= self.settings.det_threshold)[0]
            if keep.size == 0:
                continue
            c = centers[keep]
            b = boxes[keep]
            boxes_all.append(np.stack([c[:, 0] - b[:, 0], c[:, 1] - b[:, 1], c[:, 0] + b[:, 2], c[:, 1] + b[:, 3]], axis=-1))
            k = kps[keep]
            kps_all.append(np.stack([c[:, i % 2] + k[:, i] for i in range(10)], axis=-1).reshape(-1, 5, 2))
            scores_all.append(scores[keep])

        if not scores_all:
            return []
        scores = np.concatenate(scores_all)
        boxes = np.concatenate(boxes_all) / scale
        kpss = np.concatenate(kps_all) / scale
        keep = _nms(boxes, scores, NMS_THRESHOLD)
        faces = [DetectedFace(boxes[i], float(scores[i]), kpss[i]) for i in keep]
        faces.sort(key=lambda f: f.area, reverse=True)
        return faces

    def _anchor_centers(self, height: int, width: int, stride: int) -> np.ndarray:
        key = (height, width, stride)
        if key not in self._anchor_cache:
            grid = np.stack(np.mgrid[:height, :width][::-1], axis=-1).astype(np.float32)
            centers = (grid * stride).reshape(-1, 2)
            self._anchor_cache[key] = np.repeat(centers, NUM_ANCHORS, axis=0)
        return self._anchor_cache[key]

    # ---------- embedding ----------

    def embed(self, img: np.ndarray, face: DetectedFace) -> np.ndarray:
        aligned = align(img, face.kps)
        blob = cv2.dnn.blobFromImage(aligned, 1.0 / 127.5, (112, 112), (127.5, 127.5, 127.5), swapRB=True)
        vector = self.recognizer.run(None, {self._rec_input: blob})[0][0]
        # Chuẩn hóa độ dài = 1: khi đó cosine giữa hai mặt chỉ là tích vô hướng (backend tính).
        return vector / np.linalg.norm(vector)

    def timed(self, fn, *args):
        started = time.perf_counter()
        result = fn(*args)
        return result, (time.perf_counter() - started) * 1000


def align(img: np.ndarray, kps: np.ndarray) -> np.ndarray:
    matrix, _ = cv2.estimateAffinePartial2D(kps.astype(np.float32), ARCFACE_DST, method=cv2.LMEDS)
    return cv2.warpAffine(img, matrix, (112, 112), borderValue=0.0)


def _nms(boxes: np.ndarray, scores: np.ndarray, threshold: float) -> list[int]:
    x1, y1, x2, y2 = boxes[:, 0], boxes[:, 1], boxes[:, 2], boxes[:, 3]
    areas = (x2 - x1 + 1) * (y2 - y1 + 1)
    order = scores.argsort()[::-1]
    keep: list[int] = []
    while order.size > 0:
        i = order[0]
        keep.append(int(i))
        xx1 = np.maximum(x1[i], x1[order[1:]])
        yy1 = np.maximum(y1[i], y1[order[1:]])
        xx2 = np.minimum(x2[i], x2[order[1:]])
        yy2 = np.minimum(y2[i], y2[order[1:]])
        inter = np.maximum(0.0, xx2 - xx1 + 1) * np.maximum(0.0, yy2 - yy1 + 1)
        overlap = inter / (areas[i] + areas[order[1:]] - inter)
        order = order[np.where(overlap <= threshold)[0] + 1]
    return keep
