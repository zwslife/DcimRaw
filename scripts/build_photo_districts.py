"""Combine geoBoundaries China ADM3 geometry with GeoNames city and district labels."""

import argparse
from array import array
from collections import defaultdict
import gzip
import json
import re
import struct
import sys
import unicodedata
from pathlib import Path

from build_photo_places import HAN_NAME, ROOT, chinese_names, rows

DESTINATION = ROOT / "app/src/main/assets/location/china-districts.bin"
ADMIN_SUFFIX = re.compile(r"(区|县|旗|市|盟|州|地区|特别行政区)$")
ROMAN_SUFFIX = re.compile(r"\b(?:autonomous|administrative|district|county|banner|city|qu|xian|qi|shi)\b")
SCALE = 10_000


def key(name):
    ascii_name = unicodedata.normalize("NFKD", name).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]", "", ROMAN_SUFFIX.sub("", ascii_name))


def name_for(row, chinese):
    known = chinese.get(row[0])
    names = [name for name in row[3].split(",") if HAN_NAME.fullmatch(name)]
    if known:
        expanded = next((name for name in names if name.startswith(known) and ADMIN_SUFFIX.search(name)), None)
        return expanded or known
    return next((name for name in names if ADMIN_SUFFIX.search(name)), None) or (names[0] if names else row[1])


def polygon_bounds(polygon):
    xs, ys = zip(*polygon[0])
    return min(xs), min(ys), max(xs), max(ys)


def contains(ring, x, y):
    inside = False
    x1, y1 = ring[-1]
    for x2, y2 in ring:
        if (y1 > y) != (y2 > y) and x < x1 + (x2 - x1) * (y - y1) / (y2 - y1):
            inside = not inside
        x1, y1 = x2, y2
    return inside


def district_for(shape, polygons, index):
    candidates = index.get(key(shape), [])
    for row in candidates:
        y, x = map(float, row[4:6])
        for bounds, rings in polygons:
            xmin, ymin, xmax, ymax = bounds
            if xmin <= x <= xmax and ymin <= y <= ymax and contains(rings[0], x, y):
                if not any(contains(ring, x, y) for ring in rings[1:]):
                    return row
    return None


def write_district(stream, label, polygons):
    encoded = label.encode("utf-8")
    stream.write(struct.pack(">H", len(encoded)))
    stream.write(encoded)
    stream.write(struct.pack(">H", len(polygons)))
    for bounds, rings in polygons:
        stream.write(struct.pack(">4iH", *(round(value * SCALE) for value in bounds), len(rings)))
        for ring in rings:
            vertices = array("i", (round(value * SCALE) for point in ring for value in point))
            if sys.byteorder == "little":
                vertices.byteswap()
            stream.write(struct.pack(">i", len(ring)))
            stream.write(vertices.tobytes())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("boundaries", type=Path, help="GeoBoundaries CHN ADM3 simplified GeoJSON")
    parser.add_argument("administrative_places", type=Path, help="GeoNames CN.zip")
    parser.add_argument("chinese_names", type=Path, help="GeoNames alternatenames/CN.zip")
    args = parser.parse_args()
    places = [row for row in rows(args.administrative_places, "CN.txt") if row[7] in {"ADM2", "ADM3"}]
    chinese = chinese_names(args.chinese_names, {row[0] for row in places})
    cities = {tuple(row[10:12]): name_for(row, chinese) for row in places if row[7] == "ADM2"}
    index = defaultdict(list)
    for row in places:
        if row[7] == "ADM3":
            for alias in {key(name) for name in (row[1], row[2], *row[3].split(","))}:
                if len(alias) >= 3:
                    index[alias].append(row)

    features = json.loads(args.boundaries.read_text(encoding="utf-8"))["features"]
    districts = []
    for feature in features:
        geometry = feature["geometry"]
        coordinates = geometry["coordinates"]
        polygons = coordinates if geometry["type"] == "MultiPolygon" else [coordinates]
        polygons = [(polygon_bounds(polygon), polygon) for polygon in polygons]
        district = district_for(feature["properties"]["shapeName"], polygons, index)
        if district:
            city = cities.get(tuple(district[10:12]))
            name = name_for(district, chinese)
            if city and city != name:
                districts.append((f"{city}-{name}", polygons))

    DESTINATION.parent.mkdir(parents=True, exist_ok=True)
    with DESTINATION.open("wb") as file, gzip.GzipFile(filename="", fileobj=file, mode="wb", mtime=0) as stream:
        stream.write(struct.pack(">i", len(districts)))
        for label, polygons in districts:
            write_district(stream, label, polygons)
    print(f"{len(districts):,} of {len(features):,} district boundaries labeled, {DESTINATION.stat().st_size:,} bytes")


if __name__ == "__main__":
    main()
