"""Tải bộ model buffalo_l của InsightFace và giữ lại 2 file face-service cần.

  python scripts/download_models.py D:/DevCache/insightface/models

Model của InsightFace chỉ được dùng cho nghiên cứu phi thương mại (ghi rõ trong báo cáo đồ án).
Không commit model lên repo (khoảng 190 MB).
"""

import shutil
import sys
import urllib.request
import zipfile
from pathlib import Path

URL = "https://github.com/deepinsight/insightface/releases/download/v0.7/buffalo_l.zip"
NEEDED = ("det_10g.onnx", "w600k_r50.onnx")


def main() -> None:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "models")
    target = root / "buffalo_l"
    if all((target / name).exists() for name in NEEDED):
        print(f"Đã có model ở {target}")
        return
    target.mkdir(parents=True, exist_ok=True)
    archive = root / "buffalo_l.zip"
    print(f"Đang tải {URL} (khoảng 280 MB)...")
    urllib.request.urlretrieve(URL, archive)
    with zipfile.ZipFile(archive) as zf:
        for name in NEEDED:
            member = next(m for m in zf.namelist() if m.endswith(name))
            with zf.open(member) as src, (target / name).open("wb") as dst:
                shutil.copyfileobj(src, dst)
    archive.unlink()
    print(f"Xong: {target}")


if __name__ == "__main__":
    main()
