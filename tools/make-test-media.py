#!/usr/bin/env python3
"""Generates the test media: short tones tagged the way the owner's library is tagged.

    tools/make-test-media.py rust/tests/data            # the three fixtures (committed)
    tools/make-test-media.py --copies 700 <folder>      # a library of 700 songs, for timing scans

Needs ffmpeg and mutagen (python3-mutagen). Never point it at a real music folder: it
overwrites what is there.

- song.flac: Vorbis comments with ISRC, ALBUMARTIST, ReplayGain, LYRICS as dual-line LRC
  (duplicate timestamps, lyrembed's format), a front cover.
- song.m4a: AAC with the iTunes `xid ` atom (label:isrc:<ISRC>) and `©lyr` as LRC.
- song.mp3: ID3v2.4 with TSRC and USLT (plain text).
"""

import argparse
import pathlib
import subprocess
import sys

from mutagen.flac import FLAC, Picture
from mutagen.id3 import ID3, TALB, TDRC, TIT2, TPE1, TPE2, TPOS, TRCK, TSRC, USLT
from mutagen.mp4 import MP4

DUAL_LINE_LRC = """[ar:Test Artist]
[ti:Test Song]
[00:00.20]안녕하세요
[00:00.20]annyeonghaseyo
[00:00.60]세상
[00:00.60]sesang
"""

PLAIN_LYRICS = "First line\nSecond line\n"


def ffmpeg(*args: str) -> None:
    subprocess.run(
        ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *args], check=True
    )


def tone(out: pathlib.Path, codec: list[str], seconds: float = 1.0, freq: int = 440) -> None:
    ffmpeg(
        "-f", "lavfi", "-i", f"sine=frequency={freq}:sample_rate=44100:duration={seconds}",
        "-ac", "2", *codec, "-map_metadata", "-1", str(out),
    )


def cover(out: pathlib.Path) -> None:
    ffmpeg("-f", "lavfi", "-i", "color=c=0x3f51b5:s=32x32", "-frames:v", "1", str(out))


def make_flac(out: pathlib.Path, cover_png: bytes, n: int = 1) -> None:
    tone(out, ["-c:a", "flac"])
    f = FLAC(out)
    f["TITLE"] = f"Test Song {n}"
    f["ARTIST"] = "Test Artist"
    f["ALBUMARTIST"] = "Test Artist"
    f["ALBUM"] = "Test Album"
    f["DATE"] = "2024-05-03"
    f["TRACKNUMBER"] = str(n)
    f["DISCNUMBER"] = "1"
    f["ISRC"] = "KRA382400001"
    f["REPLAYGAIN_TRACK_GAIN"] = "-7.53 dB"
    f["REPLAYGAIN_ALBUM_GAIN"] = "-8.10 dB"
    f["REPLAYGAIN_TRACK_PEAK"] = "0.988525"
    f["LYRICS"] = DUAL_LINE_LRC
    picture = Picture()
    picture.type = 3  # front cover
    picture.mime = "image/png"
    picture.width = picture.height = 32
    picture.depth = 24
    picture.data = cover_png
    f.add_picture(picture)
    f.save()


def make_m4a(out: pathlib.Path, n: int = 1) -> None:
    tone(out, ["-c:a", "aac", "-b:a", "64k"])
    f = MP4(out)
    f["\xa9nam"] = f"Test Song {n}"
    f["\xa9ART"] = "Test Artist"
    f["aART"] = "Test Artist"
    f["\xa9alb"] = "Test Album M4A"
    f["\xa9day"] = "2019"
    f["trkn"] = [(n, 0)]
    f["xid "] = ["label:isrc:USUM71900001"]
    f["\xa9lyr"] = DUAL_LINE_LRC
    f.save()


def make_mp3(out: pathlib.Path, n: int = 1) -> None:
    tone(out, ["-c:a", "libmp3lame", "-b:a", "64k"])
    f = ID3()
    f.add(TIT2(encoding=3, text=f"Test Song {n}"))
    f.add(TPE1(encoding=3, text="Test Artist"))
    f.add(TPE2(encoding=3, text="Test Artist"))
    f.add(TALB(encoding=3, text="Test Album MP3"))
    f.add(TDRC(encoding=3, text="2015"))
    f.add(TRCK(encoding=3, text=str(n)))
    f.add(TPOS(encoding=3, text="1"))
    f.add(TSRC(encoding=3, text="GBAYE1500001"))
    f.add(USLT(encoding=3, lang="eng", desc="", text=PLAIN_LYRICS))
    f.save(out, v2_version=4)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("out", type=pathlib.Path)
    parser.add_argument("--copies", type=int, default=0,
                        help="make a library of this many songs (FLAC, M4A, MP3 in turn) in album folders")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    cover_path = args.out / "cover.png"
    cover(cover_path)
    cover_png = cover_path.read_bytes()

    if not args.copies:
        cover_path.unlink()
        make_flac(args.out / "song.flac", cover_png)
        make_m4a(args.out / "song.m4a")
        make_mp3(args.out / "song.mp3")
        return 0

    makers = [("flac", lambda p, n: make_flac(p, cover_png, n)), ("m4a", make_m4a), ("mp3", make_mp3)]
    for i in range(args.copies):
        ext, make = makers[i % 3]
        album = args.out / f"Artist {i // 30:02d}" / f"Album {i // 10:03d}"
        album.mkdir(parents=True, exist_ok=True)
        make(album / f"{i % 10 + 1:02d} Song {i}.{ext}", i % 10 + 1)
        if i % 10 == 0:
            (album / "cover.png").write_bytes(cover_png)
    cover_path.unlink()
    return 0


if __name__ == "__main__":
    sys.exit(main())
