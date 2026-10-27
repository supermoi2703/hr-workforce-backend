"""Đo độ chính xác và tốc độ của face-service (cổng AI-1, docs/04 mục 5.3).

Hai nguồn ảnh:
  --lfw N            N cặp đầu của tập test LFW (cùng người / khác người, mỗi loại một nửa). Tải bằng scikit-learn.
  --folder DIR       Ảnh tự chụp: DIR/<tên người>/*.jpg. Mỗi người: 3 ảnh đầu làm mẫu, còn lại làm ảnh thử.
                     Ảnh không commit lên repo (dữ liệu sinh trắc học).

Kết quả: phân bố điểm cosine cùng người / khác người, tỉ lệ đúng theo ngưỡng, gợi ý ngưỡng, thời gian p50/p95.
Chạy từ thư mục face-service:
  python -m eval.run_eval --lfw 1000 --data-home D:/DevCache/scikit_learn_data
  python -m eval.run_eval --folder D:/DevCache/face-eval
"""

from __future__ import annotations

import argparse
import csv
import statistics
import sys
from itertools import combinations
from pathlib import Path

import cv2
import numpy as np

from app.config import load_settings
from app.engine import FaceEngine
from app.pipeline import FaceError, FacePipeline

THRESHOLDS = [0.25, 0.30, 0.35, 0.40, 0.45, 0.50, 0.55, 0.60]


def to_jpeg(rgb01: np.ndarray) -> bytes:
    bgr = cv2.cvtColor((rgb01 * 255).clip(0, 255).astype(np.uint8), cv2.COLOR_RGB2BGR)
    return cv2.imencode(".jpg", bgr, [cv2.IMWRITE_JPEG_QUALITY, 90])[1].tobytes()


class Runner:
    def __init__(self):
        settings = load_settings()
        self.pipeline = FacePipeline(FaceEngine(settings), settings)
        self.timings: list[float] = []
        self.failures: dict[str, int] = {}

    def embed(self, content: bytes) -> np.ndarray | None:
        try:
            result = self.pipeline.process(content, with_thumbnail=False)
        except FaceError as error:
            self.failures[error.code] = self.failures.get(error.code, 0) + 1
            return None
        self.timings.append(result.timing_ms["total"])
        return np.asarray(result.embedding, dtype=np.float32)


def eval_lfw(runner: Runner, n: int, data_home: str | None) -> tuple[list[float], list[float]]:
    from sklearn.datasets import fetch_lfw_pairs

    data = fetch_lfw_pairs(subset="test", color=True, resize=1.0, slice_=None, data_home=data_home)
    # Tập test xếp 500 cặp cùng người trước, 500 cặp khác người sau: lấy đều hai nửa.
    half = n // 2
    indices = list(range(min(half, 500))) + list(range(500, 500 + min(half, 500)))
    genuine, impostor = [], []
    for done, i in enumerate(indices, 1):
        a = runner.embed(to_jpeg(data.pairs[i, 0]))
        b = runner.embed(to_jpeg(data.pairs[i, 1]))
        if a is None or b is None:
            continue
        (genuine if data.target[i] == 1 else impostor).append(float(a @ b))
        if done % 100 == 0:
            print(f"  {done}/{len(indices)} cặp", file=sys.stderr)
    return genuine, impostor


def eval_folder(runner: Runner, root: Path) -> tuple[list[float], list[float]]:
    people: dict[str, list[np.ndarray]] = {}
    for person in sorted(p for p in root.iterdir() if p.is_dir()):
        vectors = []
        for image in sorted(person.glob("*")):
            if image.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}:
                vector = runner.embed(image.read_bytes())
                if vector is not None:
                    vectors.append(vector)
        if len(vectors) >= 4:
            people[person.name] = vectors
        else:
            print(f"  bỏ qua {person.name}: cần ít nhất 4 ảnh đọc được", file=sys.stderr)

    # Mẫu của mỗi người = trung bình 3 ảnh đầu (chuẩn hóa lại), giống lúc HR đăng ký.
    templates = {}
    for name, vectors in people.items():
        mean = np.mean(vectors[:3], axis=0)
        templates[name] = mean / np.linalg.norm(mean)

    genuine, impostor = [], []
    for name, vectors in people.items():
        for probe in vectors[3:]:
            for other, template in templates.items():
                (genuine if other == name else impostor).append(float(probe @ template))
    # Thêm điểm giữa các ảnh mẫu của cùng người: xem 3 ảnh đăng ký có giống nhau không.
    for name, vectors in people.items():
        print(f"  {name}: điểm giữa các ảnh mẫu = "
              + ", ".join(f"{float(a @ b):.3f}" for a, b in combinations(vectors[:3], 2)), file=sys.stderr)
    return genuine, impostor


def report(genuine: list[float], impostor: list[float], runner: Runner, out_csv: Path | None) -> None:
    def describe(name, values):
        if not values:
            print(f"{name}: không có dữ liệu")
            return
        print(f"{name}: n={len(values)}  min={min(values):.3f}  trung vị={statistics.median(values):.3f}  "
              f"max={max(values):.3f}")

    print("\n=== Điểm cosine ===")
    describe("Cùng người ", genuine)
    describe("Khác người ", impostor)

    print("\n=== Theo ngưỡng (cùng người: >= ngưỡng là đúng; khác người: < ngưỡng là đúng) ===")
    print("ngưỡng | cùng người đạt | khác người bị nhận nhầm")
    for t in THRESHOLDS:
        tar = sum(s >= t for s in genuine) / len(genuine) if genuine else 0
        far = sum(s >= t for s in impostor) / len(impostor) if impostor else 0
        print(f" {t:.2f}  |    {tar:7.2%}    |   {far:7.2%}")

    if genuine and impostor:
        low = max(impostor)
        print(f"\nĐiểm cao nhất của người khác = {low:.3f} → ngưỡng thấp nên > {low:.3f} (cộng khoảng an toàn).")
        sorted_genuine = sorted(genuine)
        p5 = sorted_genuine[int(len(sorted_genuine) * 0.05)]
        print(f"95% cặp cùng người có điểm >= {p5:.3f}.")

    if runner.timings:
        t = sorted(runner.timings)
        print(f"\n=== Thời gian mỗi ảnh (decode + detect + embed) ===\n"
              f"n={len(t)}  p50={t[len(t) // 2]:.0f} ms  p95={t[int(len(t) * 0.95)]:.0f} ms  max={t[-1]:.0f} ms")
    if runner.failures:
        print(f"\nẢnh bị từ chối: {runner.failures}")

    if out_csv:
        with out_csv.open("w", newline="", encoding="utf-8") as f:
            writer = csv.writer(f)
            writer.writerow(["kind", "score"])
            writer.writerows([("genuine", s) for s in genuine] + [("impostor", s) for s in impostor])
        print(f"\nĐã ghi điểm vào {out_csv}")


def main() -> None:
    # Console / file trên Windows mặc định cp1252: in tiếng Việt sẽ lỗi ở cuối lần chạy dài.
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--lfw", type=int, help="số cặp LFW (tối đa 1000)")
    parser.add_argument("--data-home", help="thư mục cache của scikit-learn (để ngoài ổ C)")
    parser.add_argument("--folder", type=Path, help="thư mục ảnh tự chụp: <người>/*.jpg")
    parser.add_argument("--csv", type=Path, help="ghi điểm ra file CSV")
    args = parser.parse_args()
    if not args.lfw and not args.folder:
        parser.error("cần --lfw hoặc --folder")

    runner = Runner()
    if args.lfw:
        genuine, impostor = eval_lfw(runner, args.lfw, args.data_home)
    else:
        genuine, impostor = eval_folder(runner, args.folder)
    report(genuine, impostor, runner, args.csv)


if __name__ == "__main__":
    main()
