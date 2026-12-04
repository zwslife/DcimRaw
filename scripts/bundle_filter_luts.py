"""Pack the local LUT export or verify that an APK contains its exact tables."""

import argparse
from array import array
import collections
import csv
import gzip
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import sys
import zipfile

SOURCES = {
    "01_PixCake": ("PIXCAKE", "pixcake", 92),
    "02_LUT_Archive": ("ARCHIVE", "archive", 64),
    "03_ColorReps": ("COLORREPS", "colorreps", 48),
}
LEGACY = {
    ("ARCHIVE", "soft-veil"): ("soft-film-v1", "柔光胶片"),
    ("ARCHIVE", "airy-day"): ("daylight-v1", "日光白"),
    ("ARCHIVE", "film-green-neg"): ("forest-v1", "森林绿"),
    ("ARCHIVE", "vintage-gold"): ("amber-v1", "琥珀"),
    ("ARCHIVE", "mono-classic"): ("mist-silver-v1", "雾银"),
    ("ARCHIVE", "bw-silver"): ("silver-v1", "银盐"),
}
NOTICES = {
    "02_LUT_Archive/LICENSE": "LICENSE-LUT-Archive.txt",
    "03_ColorReps/SOURCE-NOTES.txt": "ColorReps-SOURCE-NOTES.txt",
    "03_ColorReps/DISCLAIMER.txt": "ColorReps-DISCLAIMER.txt",
    "03_ColorReps/HUONG-DAN-DOC-TRUOC.txt": "ColorReps-README.txt",
}
PROVENANCE = (
    "PixCake: Classic LUT tables from the supplied local test export.\n"
    "LUT Archive: See LICENSE-LUT-Archive.txt.\n"
    "ColorReps: See the supplied ColorReps source notes, disclaimer and guide.\n"
).encode()
RGB8 = {f"{(i * 10000 + 127) // 255 / 10000:.4f}".encode(): i for i in range(256)}
ASSET_PATH = "app/src/main/assets/filters"
KOTLIN_PATH = "app/src/main/java/com/dcimgallery/raw/core/tone/BundledFilters.kt"


def load_index(source):
    with (source / "滤镜目录.csv").open(encoding="utf-8-sig", newline="") as stream:
        rows = list(csv.DictReader(stream))
    selected = {}
    aliases = []
    for row in rows:
        path = Path(row["文件"])
        if path.parts[0] not in SOURCES:
            continue
        collection, prefix, _ = SOURCES[path.parts[0]]
        source_id = row["素材ID"]
        key = collection, source_id
        if row["热门别名对应分组"]:
            aliases.append((key, row["热门别名对应分组"], path))
            continue
        if key in selected:
            raise ValueError(f"Duplicate filter ID {key}")
        identifier, name = LEGACY.get(key, (f"{prefix}-{source_id.lower()}-v1", row["名称"]))
        if not re.fullmatch(r"[a-z0-9-]+", identifier):
            raise ValueError(f"Invalid bundled ID {identifier}")
        selected[key] = (identifier, name, collection, row["分组"], path)
    counts = collections.Counter(key[0] for key in selected)
    expected = {collection: count for collection, _, count in SOURCES.values()}
    if counts != expected or len(aliases) != 7 or not LEGACY.keys() <= selected.keys():
        raise ValueError(f"Unexpected catalog counts {counts}, aliases {len(aliases)}")
    for key, group, path in aliases:
        original = selected[key]
        if original[3] != group or (source / path).read_bytes() != (source / original[4]).read_bytes():
            raise ValueError(f"Featured alias mismatch {path}")
    entries = [selected[key] for key in LEGACY]
    entries += [value for key, value in selected.items() if key not in LEGACY]
    if len({item[0] for item in entries}) != len(entries):
        raise ValueError("Bundled IDs collide")
    return entries, [selected[key][0] for key, _, _ in aliases], counts


def encode_cube(path, rgb8):
    raw = path.read_bytes().removeprefix(b"\xef\xbb\xbf")
    size = 0
    domain = [0.0, 0.0, 0.0, 1.0, 1.0, 1.0]
    offset = 0
    for line in iter_lines(raw):
        fields = line.partition(b"#")[0].split()
        if fields:
            operator = fields[0]
            if operator == b"LUT_3D_SIZE":
                size = int(fields[1])
            elif operator in (b"DOMAIN_MIN", b"DOMAIN_MAX"):
                start = 0 if operator == b"DOMAIN_MIN" else 3
                domain[start:start + 3] = map(float, fields[1:])
            elif operator != b"TITLE":
                break
        offset += len(line)
    if (not 2 <= size <= 65 or len(domain) != 6 or not all(map(math.isfinite, domain))
            or not all(a < b for a, b in zip(domain[:3], domain[3:]))):
        raise ValueError(f"Invalid .cube header {path}")
    body = raw[offset:]
    if b"#" in body:
        body = re.sub(rb"#[^\r\n]*", b"", body)
    lines = body.strip().splitlines()
    if len(lines) != size ** 3:
        raise ValueError(f"Incorrect number of .cube rows {path}")
    tokens = body.split()
    if len(tokens) != size ** 3 * 3:
        raise ValueError(f"Incorrect number of .cube components {path}")
    if rgb8:
        # Accept only the exact four-decimal representation generated from the RGB8 table.
        payload = bytes(map(RGB8.__getitem__, tokens))
    else:
        nodes = array("f", map(float, tokens))
        if not all(map(math.isfinite, nodes)):
            raise ValueError(f"Nonfinite .cube components {path}")
        if sys.byteorder != "little":
            nodes.byteswap()
        payload = nodes.tobytes()
    return struct.pack("<4sBB6f", b"DLT1", size, 1 if rgb8 else 4, *domain) + payload


def iter_lines(raw):
    start = 0
    while start < len(raw):
        end = raw.find(b"\n", start)
        end = len(raw) if end == -1 else end + 1
        yield raw[start:end]
        start = end


def kotlin_string(value):
    return json.dumps(value, ensure_ascii=False).replace("$", r"\$")


def format_catalog(entries, featured):
    lines = [
        "package com.dcimgallery.raw.core.tone",
        "",
        "// Generated by scripts/bundle_filter_luts.py from the supplied LUT index.",
        "internal val bundledFilters = listOf(",
    ]
    for identifier, name, collection, group, _ in entries:
        lines.append(f"    PhotoFilter({kotlin_string(identifier)}, {kotlin_string(name)},"
                     f" FilterCollection.{collection}, {kotlin_string(group)}),")
    lines += [")", "", "internal val featuredPixCakeIds = listOf("]
    lines += [f"    {kotlin_string(identifier)}," for identifier in featured]
    return "\n".join(lines + [")", ""])


def bundle(source, project, apk):
    entries, featured, counts = load_index(source)
    catalog = format_catalog(entries, featured)
    notices = {name: (source / path).read_bytes() for path, name in NOTICES.items()}
    notices["SOURCE-NOTES.txt"] = PROVENANCE
    assets = project / ASSET_PATH
    kotlin = project / KOTLIN_PATH
    if apk is None:
        (assets / "tables").mkdir(parents=True, exist_ok=True)
        kotlin.parent.mkdir(parents=True, exist_ok=True)
        kotlin.write_text(catalog, encoding="utf-8")
        for name, content in notices.items():
            (assets / name).write_bytes(content)
        for identifier, _, collection, _, path in entries:
            encoded = encode_cube(source / path, rgb8=collection == "PIXCAKE")
            packed = gzip.compress(encoded, compresslevel=6, mtime=0)
            (assets / "tables" / f"{identifier}.lut.gz").write_bytes(packed)
    else:
        if kotlin.read_text(encoding="utf-8") != catalog:
            raise ValueError("Kotlin catalog differs from LUT index")
        with zipfile.ZipFile(apk) as archive:
            root = "assets/filters/"
            paths = {f"{root}tables/{identifier}.lut" for identifier, *_ in entries}
            paths.update(root + name for name in notices)
            actual = [name for name in archive.namelist() if name.startswith(root)]
            if set(actual) != paths or len(actual) != len(paths):
                raise ValueError(f"Unexpected APK assets: extra={set(actual) - paths}, missing={paths - set(actual)}")
            for name, content in notices.items():
                if archive.read(root + name) != content:
                    raise ValueError(f"Incorrect notice: {name}")
            table_hashes = set()
            for identifier, _, collection, _, path in entries:
                encoded = encode_cube(source / path, rgb8=collection == "PIXCAKE")
                packaged = archive.read(f"{root}tables/{identifier}.lut")
                if packaged != encoded:
                    raise ValueError(f"Incorrect packaged LUT: {identifier}")
                table_hashes.add(hashlib.sha256(packaged).digest())
            if len(table_hashes) != len(entries):
                raise ValueError(f"Only {len(table_hashes)} distinct packaged LUT tables")
        print(f"Verified {apk.name}: {len(entries)} byte-matching unique tables, "
              f"{len(featured)} featured references, 0 DcimRaw or Zack LUT assets, {len(notices)} notices")
    print(", ".join(f"{name}: {count}" for name, count in counts.items()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--project", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--apk", type=Path, help="Verify this APK instead of writing assets")
    args = parser.parse_args()
    bundle(args.source, args.project, args.apk)
