#!/usr/bin/env python3
"""Makes the launcher, splash and notification icons from branding/logo.png. Needs Pillow.

Usage: python3 tools/make-icons.py
"""

from pathlib import Path

from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"
ORANGE = (253, 110, 12)
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def clean(logo: Image.Image) -> Image.Image:
    """Drops faint specks and turns the reddish fringe along the ring into the ring's orange."""
    pixels = logo.load()
    for y in range(logo.height):
        for x in range(logo.width):
            r, g, b, a = pixels[x, y]
            if a < 48:
                pixels[x, y] = (0, 0, 0, 0)
            elif r > 120 and g < 90 and r - g > 80:
                pixels[x, y] = (*ORANGE, a)
    mask = logo.getchannel("A").point(lambda a: 255 if a > 200 else 0).filter(ImageFilter.MinFilter(5))
    return logo.crop(mask.getbbox())


def is_orange(pixel) -> bool:
    r, g, b, a = pixel
    return a > 0 and r > 150 and r - b > 100


def stencil(logo: Image.Image, screen: tuple[int, int, int, int]) -> Image.Image:
    """One-colour version: the orange marks on the phone's screen become holes, so they stay visible."""
    result = Image.new("RGBA", logo.size, (0, 0, 0, 0))
    source, target = logo.load(), result.load()
    left, top, right, bottom = screen
    for y in range(logo.height):
        for x in range(logo.width):
            pixel = source[x, y]
            hole = is_orange(pixel) and left <= x < right and top <= y < bottom
            if pixel[3] and not hole:
                target[x, y] = (255, 255, 255, pixel[3])
    return result


def place(logo: Image.Image, canvas: int, content: float) -> Image.Image:
    """Centres [logo] on a square [canvas] so that its longer side takes [content] of it."""
    scale = canvas * content / max(logo.size)
    size = (round(logo.width * scale), round(logo.height * scale))
    result = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    result.alpha_composite(logo.resize(size, Image.LANCZOS), ((canvas - size[0]) // 2, (canvas - size[1]) // 2))
    return result


def save(image: Image.Image, folder: str, name: str) -> None:
    path = RES / folder / name
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, optimize=True)


def main() -> None:
    logo = clean(Image.open(ROOT / "branding" / "logo.png").convert("RGBA"))
    # The phone's screen, as a share of the cropped logo; measured on the drawing.
    w, h = logo.size
    screen = (int(w * 0.31), int(h * 0.19), int(w * 0.70), int(h * 0.72))
    mono = stencil(logo, screen)
    for density, factor in DENSITIES.items():
        # Adaptive icons are 108 dp; everything within the central 66 dp stays visible under any mask.
        save(place(logo, round(108 * factor), 0.62), f"mipmap-{density}", "ic_launcher_foreground.png")
        save(place(mono, round(108 * factor), 0.62), f"mipmap-{density}", "ic_launcher_monochrome.png")
        # Splash icons are 240 dp with a visible circle of 160 dp.
        save(place(logo, round(240 * factor), 0.6), f"drawable-{density}", "ic_splash.png")
        save(place(mono, round(24 * factor), 0.92), f"drawable-{density}", "ic_stat_notify.png")
    save(place(logo, 512, 0.9), "drawable-nodpi", "logo_full.png")


if __name__ == "__main__":
    main()
