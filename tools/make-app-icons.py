#!/usr/bin/env python3
"""Makes the app icons (Settings → App Icon) from Jewelcase's nine discs.

    tools/make-app-icons.py ../jewelcase

Jewelcase's icons are a jewel case with a disc inside; the setting picks the disc. Android's
adaptive icons are masked to the launcher's shape (a circle on the Pixel), where the whole case
would be small; a disc alone read as any CD. So the phone's icon (the owner's choice,
2026-11-25) is the disc sliding out of its case: the case on the left (its frame, the dark
tray, the hinge), the disc to the right of it, passing under the case's right edge, the part
still inside dimmed by the clear lid and crossed by its glare. On the case's colour
(`ic_launcher_background`). The desktop SVG's case and disc are drawn as they are, each moved
and scaled (they share one frame: the disc at 63, 71 with a radius of 36 in the case's units).

Writes app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_<disc>.webp (432 px, lossless; the
launcher scales it down) and mipmap-anydpi/ic_launcher_<disc>.xml, the monochrome layer
(drawable/ic_launcher_monochrome.xml: themed icons) and the media notification's symbol
(drawable/media3_notification_small_icon.xml: it replaces Media3's own). Needs ImageMagick with
librsvg.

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
# The case's place on the 108 × 108 canvas (its frame at x 10, y 27, scaled from the desktop's
# units), and the disc's centre and radius there.
CASE = "translate(10 27) scale(0.56) translate(-10 -28)"
DISC = (67, 53)
RADIUS = 24

# The debug badge: a circle in the lower right, inside the launcher's circle (a radius of 36),
# ringed in the tray's colour; Material's `code` symbol (24 × 24) scaled into it.
BADGE = (71, 71)
BADGE_RADIUS = 9
BADGE_RING = 11
CODE = [
    [(9.4, 16.6), (4.8, 12), (9.4, 7.4), (8, 6), (2, 12), (8, 18)],
    [(14.6, 16.6), (19.2, 12), (14.6, 7.4), (16, 6), (22, 12), (16, 18)],
]


def rounded(x1: float, y1: float, x2: float, y2: float, r: float, clockwise: bool = True) -> str:
    """A rounded rectangle as a path."""
    if clockwise:
        return (f"M{x1 + r:g},{y1:g}H{x2 - r:g}A{r:g},{r:g} 0 0,1 {x2:g},{y1 + r:g}V{y2 - r:g}"
                f"A{r:g},{r:g} 0 0,1 {x2 - r:g},{y2:g}H{x1 + r:g}A{r:g},{r:g} 0 0,1 {x1:g},{y2 - r:g}"
                f"V{y1 + r:g}A{r:g},{r:g} 0 0,1 {x1 + r:g},{y1:g}Z")
    return (f"M{x1 + r:g},{y1:g}A{r:g},{r:g} 0 0,0 {x1:g},{y1 + r:g}V{y2 - r:g}"
            f"A{r:g},{r:g} 0 0,0 {x1 + r:g},{y2:g}H{x2 - r:g}A{r:g},{r:g} 0 0,0 {x2:g},{y2 - r:g}"
            f"V{y1 + r:g}A{r:g},{r:g} 0 0,0 {x2 - r:g},{y1:g}Z")


# The monochrome layer (one colour): the case's frame (its hinge side wider), kept clear of the
# disc by a gap, and the disc with its hub, as in the colour icon.
MONO_FRAME = rounded(10, 27, 62.6, 75.2, 5) + rounded(16, 31.2, 58.6, 71, 2, clockwise=False)
MONO_GAP = 27.5


def mono_disc() -> str:
    cx, cy = DISC
    return (circle(cx, cy, RADIUS) + circle(cx, cy, 7.34, clockwise=False) + circle(cx, cy, 6.31)
            + circle(cx, cy, 3.67, clockwise=False))


def mono_paths(fill: str) -> str:
    """The monochrome symbol's paths on the 108 canvas (nonzero fill: holes run anticlockwise)."""
    cx, cy = DISC
    return (
        "    <group>\n"
        f'        <clip-path android:pathData="M0,0H108V108H0Z{circle(cx, cy, MONO_GAP, clockwise=False)}" />\n'
        f'        <path android:fillColor="{fill}" android:pathData="{MONO_FRAME}" />\n'
        "    </group>\n"
        f'    <path android:fillColor="{fill}" android:pathData="{mono_disc()}" />\n'
    )

def source(jewelcase: pathlib.Path, disc: str) -> pathlib.Path:
    if disc == "water-slide":
        return jewelcase / "data/icons/hicolor/scalable/apps/io.github.sobakah.Jewelcase.svg"
    return jewelcase / f"data/resources/icons/scalable/apps/jewelcase-icon-{disc}.svg"


def adaptive(svg: str, disc: str) -> str:
    """The foreground: the desktop SVG's case and disc, the disc sliding out of the case."""
    if FRAME not in svg:
        sys.exit(f"{disc}: the case's frame changed; check the disc's position")
    inner = svg[svg.index(FRAME) + len(FRAME):svg.rindex("</g>")]
    try:
        defs = inner[:inner.index("<!-- the case")]
        print_ = inner[inner.index("<!-- the disc"):inner.index("<!-- glare")]
    except ValueError:
        sys.exit(f"{disc}: the SVG's parts (case, disc, glare) aren't marked as before")
    head = svg[:svg.index("<svg")]
    cx, cy = DISC
    return head + f'''<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"
     width="108" height="108" viewBox="0 0 108 108">
  <defs>{defs}
    <filter id="android-shadow" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation="1.4"/></filter>
    <clipPath id="android-tray"><rect x="24" y="32" width="76" height="78" rx="4"/></clipPath>
  </defs>
  <g transform="{CASE}">
    <rect x="10" y="34" width="94" height="86" rx="8" fill="#77767b"/>
    <rect x="10" y="28" width="94" height="86" rx="8" fill="#deddda"/>
    <rect x="24" y="32" width="76" height="78" rx="4" fill="#241f31"/>
  </g>
  <circle cx="{cx - 1}" cy="{cy + 2.5}" r="{RADIUS}" fill="#000000" opacity="0.45" filter="url(#android-shadow)"/>
  <g transform="translate({cx} {cy}) scale({RADIUS / 36:.6f}) translate(-63 -71)">{print_}</g>
  <g transform="{CASE}">
    <rect x="100" y="28" width="4" height="86" fill="#deddda"/>
    <path d="M18 28h4v86h-4a8 8 0 0 1-8-8V36a8 8 0 0 1 8-8z" fill="#c0bfbc"/>
    <path d="M16 40v8M16 94v8" stroke="#deddda" stroke-width="3" stroke-linecap="round"/>
    <g clip-path="url(#android-tray)">
      <rect x="24" y="32" width="76" height="78" fill="#ffffff" opacity="0.10"/>
      <path d="M24 32h32l-32 42z" fill="#ffffff" opacity="0.3"/>
      <path d="M88 32h8l-40 78h-8z" fill="#ffffff" opacity="0.16"/>
    </g>
  </g>
</svg>
'''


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
    # The symbol without the ring's room (nonzero: a clockwise frame, the ring anticlockwise),
    # then the badge with the symbol cut out (even-odd).
    (res / "drawable/ic_launcher_monochrome.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note + VECTOR
        + "    <group>\n"
        + f'        <clip-path android:pathData="M0,0H108V108H0Z{circle(*BADGE, BADGE_RING, clockwise=False)}" />\n'
        + "".join("    " + line + "\n" for line in mono_paths("@android:color/white").splitlines())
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
    note = "<!-- Made by tools/make-app-icons.py: the case and the disc sliding out of it. -->\n"
    (res / "drawable/ic_launcher_monochrome.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note + VECTOR + mono_paths("@android:color/white") + "</vector>\n"
    )
    # The media notification's symbol (24 dp; Media3's resource name, so it replaces Media3's
    # note): the same symbol, the case and disc filling the square.
    scale = 20 / 84  # within the 20 dp a notification's symbol may fill
    (res / "drawable/media3_notification_small_icon.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note
        + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        + '    android:width="24dp"\n    android:height="24dp"\n'
        + '    android:viewportWidth="24"\n    android:viewportHeight="24">\n'
        + f'  <group android:scaleX="{scale:.5f}" android:scaleY="{scale:.5f}"'
        + f' android:translateX="{2 - 8 * scale:.4f}" android:translateY="{12 - 51 * scale:.4f}">\n'
        + "".join("  " + line + "\n" for line in mono_paths("@android:color/white").splitlines())
        + "  </group>\n</vector>\n"
    )
    debug_icons(app / "debug/res")


if __name__ == "__main__":
    main()
