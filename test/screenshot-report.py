import base64
import io
import sys

from PIL import Image

for path in sys.argv[1:]:
    image = Image.open(path).convert("RGB")
    scale = 360 / image.width
    small = image.resize((360, int(image.height * scale)))
    buffer = io.BytesIO()
    small.save(buffer, format="PNG", optimize=True)
    encoded = base64.b64encode(buffer.getvalue()).decode()
    print(f"SCREENSHOT-BEGIN {path} {image.width}x{image.height}")
    for i in range(0, len(encoded), 1000):
        print(encoded[i:i + 1000])
    print("SCREENSHOT-END")
