import sys

from PIL import Image

COLORS = {
    "white": lambda r, g, b: r > 230 and g > 230 and b > 230,
    "yellow": lambda r, g, b: r > 200 and g > 200 and b < 80,
    "magenta": lambda r, g, b: r > 200 and g < 80 and b > 200,
}

expected = sys.argv[1]
paths = sys.argv[2:]
other = {"yellow": "white", "white": "yellow"}.get(expected)


def matches(path):
    image = Image.open(path).convert("RGB")
    counts = {name: 0 for name in COLORS}
    pixels = image.get_flattened_data() if hasattr(image, "get_flattened_data") else image.getdata()
    for r, g, b in pixels:
        for name, match in COLORS.items():
            if match(r, g, b):
                counts[name] += 1
    print(f"{path}: {counts}")
    return counts[expected] > 50 and (other is None or counts[expected] > counts[other])


ok = any([matches(path) for path in paths])
print("CHECK", "PASS" if ok else "FAIL", expected)
sys.exit(0 if ok else 1)
