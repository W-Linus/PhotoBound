"""Generate PhotoBound's application icon (PNG + multi-size ICO)."""

from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter


SIZE = 1024
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "assets"


def gradient(size: tuple[int, int], top: tuple[int, int, int], bottom: tuple[int, int, int]) -> Image.Image:
    width, height = size
    image = Image.new("RGB", (1, height))
    pixels = image.load()
    for y in range(height):
        t = y / max(1, height - 1)
        pixels[0, y] = tuple(round(top[i] * (1 - t) + bottom[i] * t) for i in range(3))
    return image.resize((width, height), Image.Resampling.BILINEAR)


def make_icon() -> Image.Image:
    base = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))

    # Rounded navy-to-blue background.
    background = gradient((SIZE, SIZE), (30, 64, 175), (8, 15, 30)).convert("RGBA")
    mask = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).rounded_rectangle((34, 34, 990, 990), radius=220, fill=255)
    base.paste(background, (0, 0), mask)
    draw = ImageDraw.Draw(base)
    draw.rounded_rectangle(
        (34, 34, 990, 990), radius=220, outline=(96, 165, 250, 150), width=8
    )

    # Soft print shadow.
    shadow = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        (192, 178, 832, 862), radius=38, fill=(0, 0, 0, 150)
    )
    base.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(30)))

    # White photo print.
    card = (188, 158, 836, 850)
    draw.rounded_rectangle(card, radius=38, fill=(252, 252, 249, 255))
    draw.rounded_rectangle(card, radius=38, outline=(226, 232, 240, 255), width=3)

    # Photo area with a small landscape.
    photo = (226, 196, 798, 684)
    photo_size = (photo[2] - photo[0], photo[3] - photo[1])
    scene = gradient(photo_size, (125, 211, 252), (224, 242, 254)).convert("RGBA")
    scene_draw = ImageDraw.Draw(scene)
    width, height = photo_size
    scene_draw.ellipse(
        (width - 170, 48, width - 50, 168), fill=(253, 230, 138, 150)
    )
    scene_draw.ellipse(
        (width - 156, 62, width - 64, 154), fill=(245, 158, 11, 255)
    )
    scene_draw.polygon(
        [(-20, 330), (120, 176), (300, 330)], fill=(20, 184, 166, 255)
    )
    scene_draw.polygon(
        [(130, 350), (345, 150), (width + 20, 350)], fill=(15, 118, 110, 255)
    )
    scene_draw.polygon(
        [(180, 350), (345, 150), (410, 222), (520, 350)], fill=(13, 148, 136, 255)
    )
    scene_draw.rectangle((0, 332, width, height), fill=(14, 116, 144, 255))
    scene_draw.rectangle((0, 332, width, 354), fill=(45, 212, 191, 255))
    scene_draw.rectangle((0, 380, width, 392), fill=(125, 211, 252, 90))

    photo_mask = Image.new("L", photo_size, 0)
    ImageDraw.Draw(photo_mask).rounded_rectangle(
        (0, 0, width - 1, height - 1), radius=22, fill=255
    )
    base.paste(scene, (photo[0], photo[1]), photo_mask)
    draw.rounded_rectangle(photo, radius=22, outline=(255, 255, 255, 210), width=5)

    # Print caption lines and a blue accent block.
    draw.rounded_rectangle((258, 730, 562, 754), radius=12, fill=(15, 23, 42, 255))
    draw.rounded_rectangle((258, 782, 462, 798), radius=8, fill=(148, 163, 184, 255))
    draw.rounded_rectangle((704, 730, 766, 798), radius=16, fill=(37, 99, 235, 255))
    draw.rounded_rectangle((722, 748, 748, 780), radius=7, fill=(255, 255, 255, 255))

    return base


def main() -> None:
    ASSETS.mkdir(parents=True, exist_ok=True)
    image = make_icon()
    png = image.resize((512, 512), Image.Resampling.LANCZOS)
    png.save(ASSETS / "app_icon.png", "PNG", optimize=True)
    image.save(
        ASSETS / "app_icon.ico",
        "ICO",
        sizes=[(16, 16), (32, 32), (48, 48), (256, 256)],
    )
    print(f"wrote {ASSETS / 'app_icon.png'}")
    print(f"wrote {ASSETS / 'app_icon.ico'}")


if __name__ == "__main__":
    main()
