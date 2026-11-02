"""face-service: chỉ tính toán (embedding + ảnh thu nhỏ), không lưu gì.

So khớp, lưu embedding, quyết định chấm công đều nằm ở backend Spring (docs/04 mục 5.3).
Trình duyệt không gọi thẳng service này: backend gọi kèm header X-Internal-Key.
"""

from __future__ import annotations

import hmac
import logging
from contextlib import asynccontextmanager

from fastapi import Depends, FastAPI, File, Header, HTTPException, Query, Request, UploadFile
from fastapi.responses import JSONResponse

from .config import Settings, load_settings
from .engine import FaceEngine
from .pipeline import FaceError, FacePipeline

log = logging.getLogger("face-service")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings: Settings = app.state.settings
    if not settings.internal_key:
        raise RuntimeError("FACE_SERVICE_KEY is required")
    # Nạp model một lần lúc khởi động (vài trăm MB RAM, nằm thường trực).
    app.state.pipeline = FacePipeline(FaceEngine(settings), settings)
    log.info("face-service ready: model=%s dir=%s", settings.model_name, settings.model_dir)
    yield


def create_app(settings: Settings | None = None, pipeline: FacePipeline | None = None) -> FastAPI:
    app = FastAPI(title="face-service", version="0.1.0", lifespan=None if pipeline else lifespan)
    app.state.settings = settings or load_settings()
    if pipeline:
        app.state.pipeline = pipeline

    def require_key(request: Request, x_internal_key: str | None = Header(default=None)) -> None:
        expected = request.app.state.settings.internal_key
        if not x_internal_key or not hmac.compare_digest(x_internal_key, expected):
            raise HTTPException(status_code=401, detail={"code": "UNAUTHORIZED", "message": "Missing or wrong X-Internal-Key"})

    @app.exception_handler(FaceError)
    async def face_error(_: Request, exc: FaceError):
        return JSONResponse(status_code=422, content={"code": exc.code, "message": exc.message})

    @app.get("/health")
    def health(request: Request):
        s = request.app.state.settings
        return {"status": "UP", "model": s.model_name, "detSize": s.det_size}

    @app.post("/v1/embeddings", dependencies=[Depends(require_key)])
    def embeddings(
        request: Request,
        image: UploadFile = File(...),
        thumbnail: bool = Query(default=True, description="Trả kèm ảnh vuông WebP quanh mặt (base64) để backend lưu"),
    ):
        # Hàm sync: FastAPI chạy trong threadpool, onnxruntime nhả GIL khi suy luận nên xử lý song song được.
        result = request.app.state.pipeline.process(image.file.read(), thumbnail)
        return {
            "model": request.app.state.settings.model_name,
            "embedding": result.embedding,
            "detScore": result.det_score,
            "bbox": result.bbox,
            "faceCount": result.face_count,
            "imageWidth": result.image_width,
            "imageHeight": result.image_height,
            "thumbnailWebp": result.thumbnail_webp,
            "timingMs": result.timing_ms,
        }

    return app


app = create_app()
