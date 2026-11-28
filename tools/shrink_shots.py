import os
from PIL import Image

d = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "docs", "ui")
d = os.path.normpath(d)
for f in sorted(os.listdir(d)):
    p = os.path.join(d, f)
    if not os.path.isfile(p):
        continue
    im = Image.open(p).convert("RGB")
    w, h = im.size
    if w > 640:
        im = im.resize((640, round(h * 640 / w)), Image.LANCZOS)
    out = os.path.splitext(p)[0] + ".jpg"
    im.save(out, "JPEG", quality=86, optimize=True)
    if out != p:
        os.remove(p)
    print(f, "->", os.path.basename(out), os.path.getsize(out) // 1024, "KB")
