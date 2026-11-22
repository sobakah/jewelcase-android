#!/usr/bin/env python3
"""Makes the app icons (Settings → App Icon) from Jewelcase's nine discs.

    tools/make-app-icons.py ../jewelcase

Jewelcase's icons are a jewel case with a disc inside; the setting picks the disc. Android's
adaptive icons are masked to the launcher's shape (a circle on the Pixel), so the phone's icon
is the disc alone, as large as the safe zone allows (a radius of 32 of the 108 dp), on the
case's dark tray (the background colour, `ic_launcher_background`), with the lid's glare as
the desktop draws it. Each desktop SVG is drawn unchanged, moved and clipped to its disc
(they share one frame: the disc at 63, 71 with a radius of 36 in the case's units).

Writes app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_<disc>.webp (432 px, lossless; the
launcher scales it down) and mipmap-anydpi/ic_launcher_<disc>.xml. Needs ImageMagick with
librsvg. The monochrome layer (themed icons) is drawn by hand: drawable/ic_launcher_monochrome.xml.
"""

import pathlib
import subprocess
import sys
import tempfile

# The setting's values in the picker's order (Jewelcase's `ICONS`); the first is the default.
DISCS = ["water-slide", "two-slides", "waves", "ridges", "flow", "vaporwave", "pearl", "cross", "camouflage"]
FRAME = '<g transform="translate(11 12) scale(1.128) translate(-10 -28)">'
RADIUS = 32


def source(jewelcase: pathlib.Path, disc: str) -> pathlib.Path:
    if disc == "water-slide":
        return jewelcase / "data/icons/hicolor/scalable/apps/io.github.sobakah.Jewelcase.svg"
    return jewelcase / f"data/resources/icons/scalable/apps/jewelcase-icon-{disc}.svg"


def adaptive(svg: str, disc: str) -> str:
    """The desktop SVG on a 108 × 108 canvas: the disc centred, the rest clipped away."""
    svg = svg.replace('width="128" height="128" viewBox="0 0 128 128"', 'width="108" height="108" viewBox="0 0 108 108"', 1)
    if FRAME not in svg:
        sys.exit(f"{disc}: the case's frame changed; check the disc's position")
    return svg.replace(
        FRAME,
        '<clipPath id="android-disc"><circle cx="63" cy="71" r="36"/></clipPath>\n'
        f'  <g transform="translate(54 54) scale({RADIUS / 36:.6f}) translate(-63 -71)" clip-path="url(#android-disc)">',
        1,
    )


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    jewelcase = pathlib.Path(sys.argv[1])
    res = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res"
    (res / "drawable-xxxhdpi").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for disc in DISCS:
            name = disc.replace("-", "_")
            svg = pathlib.Path(tmp) / f"{disc}.svg"
            svg.write_text(adaptive(source(jewelcase, disc).read_text(), disc))
            out = res / f"drawable-xxxhdpi/ic_launcher_fg_{name}.webp"
            subprocess.run(
                ["magick", "-background", "none", "-density", "384", str(svg), "-resize", "432x432",
                 "-define", "webp:lossless=true", str(out)],
                check=True,
            )
            (res / f"mipmap-anydpi/ic_launcher_{name}.xml").write_text(
                '<?xml version="1.0" encoding="utf-8"?>\n'
                f"<!-- Made by tools/make-app-icons.py from Jewelcase's {disc} disc. -->\n"
                '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <background android:drawable="@color/ic_launcher_background" />\n'
                f'    <foreground android:drawable="@drawable/ic_launcher_fg_{name}" />\n'
                '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
                "</adaptive-icon>\n"
            )
            print(out.relative_to(res.parent.parent.parent.parent), out.stat().st_size, "bytes")


if __name__ == "__main__":
    main()
