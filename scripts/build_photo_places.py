"""Build the offline place index from GeoNames cities15000 and CN alternate-name extracts."""

import argparse
import gzip
import io
from pathlib import Path
import re
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
# AAPT unwraps .gz assets and strips their suffix. Keep the gzip payload intact.
DESTINATION = ROOT / "app/src/main/assets/location/cities.tsv.bin"
HAN_NAME = re.compile(r"[\u3400-\u9fff·]{2,24}")
LANGUAGE_PRIORITY = {"zh-hans": 3, "zh-cn": 3, "zh": 2}


def rows(archive, filename):
    with ZipFile(archive) as zipped, zipped.open(filename) as source:
        for line in io.TextIOWrapper(source, encoding="utf-8"):
            yield line.rstrip("\r\n").split("\t")


def chinese_names(archive, wanted_ids):
    names = {}
    if archive is None:
        return names
    for _, place_id, language, name, preferred, short, colloquial, historic, *_ in rows(archive, "CN.txt"):
        score = LANGUAGE_PRIORITY.get(language.lower())
        if place_id not in wanted_ids or score is None or historic or colloquial:
            continue
        priority = (score, preferred == "1", short != "1")
        if priority > names.get(place_id, ((), ""))[0]:
            names[place_id] = (priority, name)
    return {place_id: name for place_id, (_, name) in names.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cities", type=Path, help="GeoNames cities15000.zip")
    parser.add_argument("--chinese-names", type=Path, help="GeoNames alternatenames/CN.zip")
    args = parser.parse_args()
    cities = list(rows(args.cities, "cities15000.txt"))
    names = chinese_names(args.chinese_names, {row[0] for row in cities if row[8] == "CN"})
    records = []
    for place_id, name, _, aliases, latitude, longitude, *_ in cities:
        han_aliases = [alias for alias in aliases.split(",") if HAN_NAME.fullmatch(alias)]
        display = names.get(place_id) or (han_aliases[0] if han_aliases else name)
        records.append(f"{float(latitude):.4f}\t{float(longitude):.4f}\t{display}\n")
    DESTINATION.parent.mkdir(parents=True, exist_ok=True)
    DESTINATION.write_bytes(gzip.compress("".join(records).encode("utf-8"), mtime=0))
    print(f"{len(records):,} places, {DESTINATION.stat().st_size:,} compressed bytes")


if __name__ == "__main__":
    main()
