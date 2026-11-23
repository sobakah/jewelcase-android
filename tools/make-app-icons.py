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

Debug builds get the same discs with a badge (`</>` on orange, lower right), so the two builds
can be told apart on the phone: app/src/debug/res, written by `debug_icons` (no ImageMagick).
    tools/make-app-icons.py --debug-only     # only those
"""

import pathlib
import subprocess
import sys
import tempfile

# The setting's values in the picker's order (Jewelcase's `ICONS`); the first is the default.
DISCS = ["water-slide", "two-slides", "waves", "ridges", "flow", "vaporwave", "pearl", "cross", "camouflage"]
FRAME = '<g transform="translate(11 12) scale(1.128) translate(-10 -28)">'
RADIUS = 32

# The debug badge: a circle in the lower right, inside the launcher's circle (a radius of 36),
# ringed in the tray's colour; Material's `code` symbol (24 × 24) scaled into it.
BADGE = (71, 71)
BADGE_RADIUS = 9
BADGE_RING = 11
CODE = [
    [(9.4, 16.6), (4.8, 12), (9.4, 7.4), (8, 6), (2, 12), (8, 18)],
    [(14.6, 16.6), (19.2, 12), (14.6, 7.4), (16, 6), (22, 12), (16, 18)],
]
# The disc and its hub of the monochrome layer, as in drawable/ic_launcher_monochrome.xml.
MONOCHROME_DISC = (
    "M26,54a28,28 0 1,0 56,0a28,28 0 1,0 -56,0ZM45.44,54a8.56,8.56 0 1,0 17.12,0a8.56,8.56 0 1,0 -17.12,0Z"
    "M46.64,54a7.36,7.36 0 1,0 14.72,0a7.36,7.36 0 1,0 -14.72,0ZM49.72,54a4.28,4.28 0 1,0 8.56,0a4.28,4.28 0 1,0 -8.56,0Z"
)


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


def circle(cx: float, cy: float, r: float, clockwise: bool = True) -> str:
    sweep = 1 if clockwise else 0
    return f"M{cx + r:g},{cy:g}a{r:g},{r:g} 0 1,{sweep} {-2 * r:g},0a{r:g},{r:g} 0 1,{sweep} {2 * r:g},0Z"


def code_symbol() -> str:
    scale = 1.2 * BADGE_RADIUS / 18
    cx, cy = BADGE
    return "".join(
        "M" + "L".join(f"{cx + (x - 12) * scale:.2f},{cy + (y - 12) * scale:.2f}" for x, y in shape) + "Z"
        for shape in CODE
    )


VECTOR = (
    '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
    '    android:width="108dp"\n    android:height="108dp"\n'
    '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
)


def debug_icons(res: pathlib.Path) -> None:
    """Debug builds' icons: every disc with the badge, and the monochrome layer with it cut in."""
    note = "<!-- Made by tools/make-app-icons.py: debug builds' icons carry a badge. -->\n"
    (res / "drawable").mkdir(parents=True, exist_ok=True)
    (res / "mipmap-anydpi").mkdir(parents=True, exist_ok=True)
    (res / "drawable/ic_launcher_debug_badge.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note + VECTOR
        + f'    <path android:fillColor="@color/ic_launcher_background" android:pathData="{circle(*BADGE, BADGE_RING)}" />\n'
        + f'    <path android:fillColor="#F57C00" android:pathData="{circle(*BADGE, BADGE_RADIUS)}" />\n'
        + f'    <path android:fillColor="#FFFFFF" android:pathData="{code_symbol()}" />\n'
        + "</vector>\n"
    )
    # The disc without the ring's room (nonzero: a clockwise frame, the ring anticlockwise), then
    # the badge with the symbol cut out (even-odd).
    (res / "drawable/ic_launcher_monochrome.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note + VECTOR
        + "    <group>\n"
        + f'        <clip-path android:pathData="M0,0H108V108H0Z{circle(*BADGE, BADGE_RING, clockwise=False)}" />\n'
        + f'        <path android:fillColor="@android:color/white" android:fillType="evenOdd" android:pathData="{MONOCHROME_DISC}" />\n'
        + "    </group>\n"
        + f'    <path android:fillColor="@android:color/white" android:fillType="evenOdd" android:pathData="{circle(*BADGE, BADGE_RADIUS)}{code_symbol()}" />\n'
        + "</vector>\n"
    )
    for disc in DISCS:
        name = disc.replace("-", "_")
        (res / f"drawable/ic_launcher_fg_{name}_debug.xml").write_text(
            '<?xml version="1.0" encoding="utf-8"?>\n' + note
            + '<layer-list xmlns:android="http://schemas.android.com/apk/res/android">\n'
            + f'    <item android:drawable="@drawable/ic_launcher_fg_{name}" />\n'
            + '    <item android:drawable="@drawable/ic_launcher_debug_badge" />\n'
            + "</layer-list>\n"
        )
        (res / f"mipmap-anydpi/ic_launcher_{name}.xml").write_text(
            '<?xml version="1.0" encoding="utf-8"?>\n' + note
            + '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            + '    <background android:drawable="@color/ic_launcher_background" />\n'
            + f'    <foreground android:drawable="@drawable/ic_launcher_fg_{name}_debug" />\n'
            + '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            + "</adaptive-icon>\n"
        )


def main() -> None:
    app = pathlib.Path(__file__).resolve().parent.parent / "app/src"
    if sys.argv[1:] == ["--debug-only"]:
        debug_icons(app / "debug/res")
        return
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    jewelcase = pathlib.Path(sys.argv[1])
    res = app / "main/res"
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
    debug_icons(app / "debug/res")


if __name__ == "__main__":
    main()
