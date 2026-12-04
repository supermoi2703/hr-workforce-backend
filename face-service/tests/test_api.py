"""Test API của face-service.

- Test khóa nội bộ và lỗi ảnh chạy với pipeline giả (không cần model).
- Test nhận diện thật chỉ chạy khi có model (FACE_MODEL_DIR) và ảnh LFW đã tải; thiếu thì skip.
"""

from __future__ import annotations

import os
from pathlib import Path

import cv2
import numpy as np
import pytest
from fastapi.testclient import TestClient

from app.config import load_settings
from app.main import create_app
from app.pipeline import EmbeddingResult, FaceError

KEY = "test-key"


class FakePipeline:
    def process(self, content: bytes, with_thumbnail: bool) -> EmbeddingResult:
        if content == b"no-face":
            raise FaceError("NO_FACE", "No face found in the image")
        return EmbeddingResult(
            embedding=[0.0] * 511 + [1.0], det_score=0.9, bbox=[0, 0, 10, 10], face_count=1,
            image_width=10, image_height=10, thumbnail_webp=None, timing_ms={"total": 1.0},
        )


@pytest.fixture()
def client(monkeypatch):
    monkeypatch.setenv("FACE_SERVICE_KEY", KEY)
    return TestClient(create_app(load_settings(), FakePipeline()))


def test_health_is_public(client):
    assert client.get("/health").json()["status"] == "UP"


def test_embeddings_require_the_internal_key(client):
    files = {"image": ("a.jpg", b"img", "image/jpeg")}
    assert client.post("/v1/embeddings", files=files).status_code == 401
    assert client.post("/v1/embeddings", files=files, headers={"X-Internal-Key": "wrong"}).status_code == 401


def test_oversized_upload_is_rejected_before_reading(client):
    big = b"x" * (5 * 1024 * 1024 + 100 * 1024)
    files = {"image": ("a.jpg", big, "image/jpeg")}
    response = client.post("/v1/embeddings", files=files, headers={"X-Internal-Key": KEY})
    assert response.status_code == 413
    assert response.json()["code"] == "IMAGE_TOO_LARGE"


def test_wrong_key_is_rejected_even_with_a_huge_upload(client):
    files = {"image": ("a.jpg", b"x" * (6 * 1024 * 1024), "image/jpeg")}
    assert client.post("/v1/embeddings", files=files, headers={"X-Internal-Key": "wrong"}).status_code == 401


def test_embeddings_return_a_512_vector(client):
    response = client.post("/v1/embeddings", files={"image": ("a.jpg", b"img", "image/jpeg")},
                           headers={"X-Internal-Key": KEY})
    assert response.status_code == 200
    assert len(response.json()["embedding"]) == 512


def test_image_errors_are_422_with_a_code(client):
    response = client.post("/v1/embeddings", files={"image": ("a.jpg", b"no-face", "image/jpeg")},
                           headers={"X-Internal-Key": KEY})
    assert response.status_code == 422
    assert response.json()["code"] == "NO_FACE"


MODEL_DIR = Path(os.getenv("FACE_MODEL_DIR", "models/buffalo_l"))
LFW_HOME = os.getenv("LFW_DATA_HOME")


@pytest.mark.skipif(not (MODEL_DIR / "w600k_r50.onnx").exists() or not LFW_HOME,
                    reason="cần FACE_MODEL_DIR có model và LFW_DATA_HOME đã tải LFW")
def test_real_model_separates_same_and_different_people():
    from sklearn.datasets import fetch_lfw_pairs

    from app.engine import FaceEngine
    from app.pipeline import FacePipeline

    settings = load_settings()
    pipeline = FacePipeline(FaceEngine(settings), settings)
    data = fetch_lfw_pairs(subset="test", color=True, resize=1.0, slice_=None, data_home=LFW_HOME)

    def embed(rgb01):
        bgr = cv2.cvtColor((rgb01 * 255).astype(np.uint8), cv2.COLOR_RGB2BGR)
        result = pipeline.process(cv2.imencode(".jpg", bgr)[1].tobytes(), with_thumbnail=True)
        assert result.thumbnail_webp
        return np.asarray(result.embedding)

    def first_usable_pair(start: int) -> float:
        # Một số ảnh LFW có người khác ở nền → MULTIPLE_FACES (đúng luật "mỗi lần một người"): bỏ qua cặp đó.
        for i in range(start, start + 20):
            try:
                return float(embed(data.pairs[i, 0]) @ embed(data.pairs[i, 1]))
            except FaceError:
                continue
        pytest.fail("no usable pair")

    # Tập test LFW: 500 cặp đầu cùng người, 500 cặp sau khác người.
    same = first_usable_pair(0)
    different = first_usable_pair(500)
    assert same > 0.45 > 0.30 > different
