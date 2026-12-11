#!/usr/bin/env python3
"""Makes the app icons (Settings → App Icon) from Jewelcase's eighteen discs.

    tools/make-app-icons.py ../jewelcase

Jewelcase's icons are a jewel case with a disc inside; the setting picks the disc. Android's
adaptive icons are masked to the launcher's shape (a circle on the Pixel), so the phone's icon
is the disc alone (the owner, 2026-11-25, after trying a disc sliding out of its case), filling
the launcher's circle (no circle inside a circle), drawn with depth as Google's current icons
are rather than flat: light from the upper left fading to shade at the lower right, a light
rim, and a faint disc's rainbow (the "bow tie" of the pages' sheen). The background layer, the
case's dark tray lit a little from above (`drawable/ic_launcher_background_tray.xml`), shows
only in launchers whose shape isn't a circle. Each desktop SVG's disc is drawn as
it is, moved and scaled (the disc sits at 63, 71 with a radius of 36 in the case's units).

Writes app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_<disc>.webp (432 px, lossless; the
launcher scales it down) and mipmap-anydpi/ic_launcher_<disc>.xml, the tray, the monochrome
layer (drawable/ic_launcher_monochrome.xml: themed icons, the disc and its hub) and the media
notification's symbol (drawable/media3_notification_small_icon.xml: the same disc; Media3's
resource name, so it replaces Media3's note). Needs ImageMagick with librsvg.

Debug builds get the same discs with a badge (`</>` on orange, lower right), so the two builds
can be told apart on the phone: app/src/debug/res, written by `debug_icons` (no ImageMagick).
    tools/make-app-icons.py --debug-only     # only those
"""

import pathlib
import subprocess
import sys
import tempfile

# The setting's values in the picker's order (Jewelcase's `ICONS`); the first is the default.
DISCS = [
    "water-slide", "two-slides", "waves", "ridges", "flow", "vaporwave", "pearl", "cross", "camouflage",
    "prism", "clear", "brat", "colour-code", "pool", "bolt", "crossing", "constructivist", "white",
]
FRAME = '<g transform="translate(11 12) scale(1.128) translate(-10 -28)">'
# The disc's centre and radius on the 108 × 108 canvas: the disc fills the launcher's circle
# (a radius of 36; the owner: no circle inside a circle), a little beyond it, so no tray shows
# at its edge when the launcher moves the layer; its own light rim sits just inside the circle.
DISC = (54, 54)
RADIUS = 38.5
RIM = 35.2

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


# The monochrome layer: the disc and its hub, the same for every disc (nonzero fill: the holes
# run anticlockwise).
MONO_CENTRE = (54, 54)


def mono_paths(fill: str) -> str:
    """The monochrome disc's path on the 108 canvas."""
    cx, cy = MONO_CENTRE
    # As large as the launcher's circle (themed icons draw it on a circle of their own colour).
    disc = (circle(cx, cy, 36) + circle(cx, cy, 11, clockwise=False) + circle(cx, cy, 9.46)
            + circle(cx, cy, 5.5, clockwise=False))
    return f'    <path android:fillColor="{fill}" android:pathData="{disc}" />\n'


TRAY = """<?xml version="1.0" encoding="utf-8"?>
<!-- Made by tools/make-app-icons.py: the case's dark tray under the disc, lit a little from above. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0H108V108H0Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="radial"
                android:centerX="54"
                android:centerY="34.5"
                android:gradientRadius="81">
                <item android:offset="0" android:color="#FF4D4659" />
                <item android:offset="1" android:color="#FF2A2632" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
"""


def source(jewelcase: pathlib.Path, disc: str) -> pathlib.Path:
    if disc == "water-slide":
        return jewelcase / "data/icons/hicolor/scalable/apps/io.github.sobakah.Jewelcase.svg"
    return jewelcase / f"data/resources/icons/scalable/apps/jewelcase-icon-{disc}.svg"


def adaptive(svg: str, disc: str) -> str:
    """The foreground: the desktop SVG's disc with its shadow, light, rim and rainbow."""
    if FRAME not in svg:
        sys.exit(f"{disc}: the case's frame changed; check the disc's position")
    inner = svg[svg.index(FRAME) + len(FRAME):svg.rindex("</g>")]
    try:
        defs = inner[:inner.index("<!-- the case")]
        print_ = inner[inner.index("<!-- the disc"):inner.index("<!-- glare")]
    except ValueError:
        sys.exit(f"{disc}: the SVG's parts (case, disc, glare) aren't marked as before")
    # What lies on the lid after the glare (Red Tape's tape) goes over the disc, moved with it.
    after = inner.index("<!-- glare")
    while after >= 0 and inner.startswith("<!-- glare", after):
        after = inner.find("<!--", after + 1)
    lid = inner[after:] if after >= 0 else ""
    head = svg[:svg.index("<svg")]
    cx, cy = DISC
    r = RADIUS
    return head + f'''<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"
     width="108" height="108" viewBox="0 0 108 108">
  <defs>{defs}
    <filter id="android-soft"><feGaussianBlur stdDeviation="1.2"/></filter>
    <clipPath id="android-disc"><circle cx="{cx}" cy="{cy}" r="{r}"/></clipPath>
    <radialGradient id="android-light" cx="0.3" cy="0.22" r="0.9">
      <stop offset="0" stop-color="#ffffff" stop-opacity="0.38"/>
      <stop offset="0.45" stop-color="#ffffff" stop-opacity="0"/>
      <stop offset="0.75" stop-color="#000000" stop-opacity="0"/>
      <stop offset="1" stop-color="#000000" stop-opacity="0.28"/>
    </radialGradient>
    <linearGradient id="android-bow" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#7fd4ff"/><stop offset="0.35" stop-color="#c8a6ff"/>
      <stop offset="0.65" stop-color="#ffb3d9"/><stop offset="1" stop-color="#ffe08a"/>
    </linearGradient>
  </defs>
  <g transform="translate({cx} {cy}) scale({r / 36:.6f}) translate(-63 -71)">{print_}</g>
  <g clip-path="url(#android-disc)">
    <path d="M{cx},{cy} L{cx - 60},{cy - 26} L{cx - 60},{cy + 10} Z M{cx},{cy} L{cx + 60},{cy + 26} L{cx + 60},{cy - 10} Z"
          fill="url(#android-bow)" opacity="0.42" filter="url(#android-soft)"/>
    <circle cx="{cx}" cy="{cy}" r="{r}" fill="url(#android-light)"/>
  </g>
  <circle cx="{cx}" cy="{cy}" r="{RIM}" fill="none" stroke="#ffffff" stroke-opacity="0.35" stroke-width="1.2"/>
  <circle cx="{cx}" cy="{cy}" r="{r * 11 / 36:.2f}" fill="none" stroke="#000000" stroke-opacity="0.12" stroke-width="0.8"/>
  <g transform="translate({cx} {cy}) scale({r / 36:.6f}) translate(-63 -71)">{lid}</g>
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
            + '    <background android:drawable="@drawable/ic_launcher_background_tray" />\n'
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
                '    <background android:drawable="@drawable/ic_launcher_background_tray" />\n'
                f'    <foreground android:drawable="@drawable/ic_launcher_fg_{name}" />\n'
                '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
                "</adaptive-icon>\n"
            )
            print(out.relative_to(res.parent.parent.parent.parent), out.stat().st_size, "bytes")
    note = "<!-- Made by tools/make-app-icons.py: the disc and its hub. -->\n"
    (res / "drawable/ic_launcher_background_tray.xml").write_text(TRAY)
    (res / "drawable/ic_launcher_monochrome.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note + VECTOR + mono_paths("@android:color/white") + "</vector>\n"
    )
    # The media notification's symbol (24 dp; Media3's resource name, so it replaces Media3's
    # note): the same disc, 20 dp across (a notification symbol's live area).
    scale = 20 / 72
    shift = 2 - (MONO_CENTRE[0] - 36) * scale
    (res / "drawable/media3_notification_small_icon.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n' + note
        + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        + '    android:width="24dp"\n    android:height="24dp"\n'
        + '    android:viewportWidth="24"\n    android:viewportHeight="24">\n'
        + f'  <group android:scaleX="{scale:.5f}" android:scaleY="{scale:.5f}"'
        + f' android:translateX="{shift:.4f}" android:translateY="{shift:.4f}">\n'
        + "".join("  " + line + "\n" for line in mono_paths("@android:color/white").splitlines())
        + "  </group>\n</vector>\n"
    )
    debug_icons(app / "debug/res")


if __name__ == "__main__":
    main()
