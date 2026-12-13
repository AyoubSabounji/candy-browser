"""Resize only oversized illustrative assets in the CI working tree."""
from pathlib import Path
from PIL import Image
import io
root = Path(__file__).resolve().parents[1]
targets = list((root / "shared/src/commonMain/composeResources/drawable").glob("settings_*.png"))
targets.append(root / "app/src/main/res/drawable-nodpi/feed_topic_atlas.png")
saved = 0
for path in targets:
    if not path.is_file() or path.stat().st_size < 500_000:
        continue
    original = path.stat().st_size
    with Image.open(path) as image:
        image.thumbnail((900, 900), Image.Resampling.LANCZOS)
        data = io.BytesIO()
        image.save(data, format="PNG", optimize=True)
    if len(data.getvalue()) < original:
        path.write_bytes(data.getvalue())
        saved += original - path.stat().st_size
        print(f"{path.name}: {original:,} -> {path.stat().st_size:,}")
print(f"Illustration bytes saved: {saved:,}")
