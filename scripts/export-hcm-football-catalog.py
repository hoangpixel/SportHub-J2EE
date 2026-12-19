"""Extract mapped football facilities from a Vietnam Geofabrik OSM PBF.

Install osmium and shapely, then pass the PBF and destination TSV as arguments.
The extracted catalog contains OpenStreetMap data under the ODbL.
"""
import argparse
import csv
import re
import unicodedata

import osmium
from shapely import Point, from_wkb


# Playing surfaces whose names and streets are mapped on the enclosing stadium.
NAMED_STADIUM_PITCHES = {
    "way/264456087": ("Sân vận động Gò Đậu", "Nguyễn Hữu Cảnh"),
    "way/608002876": ("Sân vận động Dĩ An", ""),
    "way/746366845": ("Sân vận động Phú Mỹ", ""),
    "way/1214273250": ("Sân vận động Gia Định", "2A Phan Chu Trinh"),
}


def folded(value):
    return " ".join(value.casefold().split())


def football(tags):
    if tags.get("disused") == "yes" or tags.get("abandoned") == "yes":
        return False
    if tags.get("leisure") not in {"pitch", "stadium", "sports_centre"}:
        return False
    sports = {sport.strip() for sport in tags.get("sport", "").split(";")}
    name = unicodedata.normalize("NFC", tags.get("name:vi", tags.get("name", "")))
    if "soccer" in sports or re.search(r"sân\s+bóng\s*(?:đá|mini|$)|football|\bfutsal\b", name, re.I):
        return True
    return not any(sports) and bool(
        re.match(r"sân\s+bóng\s+(?!(?:rổ|chuyền|chày|bàn|ném)\b)", name, re.I)
    )


class Catalog(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.factory = osmium.geom.WKBFactory()
        self.boundaries = []
        self.wards = []
        self.points = {}

    def node(self, node):
        if football(node.tags) and node.location.valid():
            self.add("node", node.id, node.tags, Point(node.lon, node.lat))

    def way(self, way):
        if not football(way.tags):
            return
        try:
            geometry = from_wkb(self.factory.create_linestring(way))
        except (RuntimeError, ValueError):
            return
        self.add("way", way.id, way.tags, geometry.centroid)

    def area(self, area):
        tags = area.tags
        is_city = tags.get("boundary") == "administrative" and tags.get("admin_level") == "4" and (
            tags.get("wikidata") == "Q1854"
            or folded(tags.get("name", "")) in {"thành phố hồ chí minh", "hồ chí minh"}
        )
        ward = tags.get("name", "")
        is_ward = (
            tags.get("boundary") == "administrative"
            and tags.get("admin_level") in {"6", "7", "8"}
            and ward.startswith(("Phường ", "Xã ", "Đặc khu "))
        )
        if not (is_city or is_ward or football(tags)):
            return
        if is_city or is_ward or not area.from_way():
            geometry = from_wkb(self.factory.create_multipolygon(area))
            if is_city:
                self.boundaries.append((area.orig_id(), geometry))
            elif is_ward:
                self.wards.append((ward, geometry))
            else:
                self.add("relation", area.orig_id(), tags, geometry.representative_point())

    def add(self, object_type, object_id, tags, point):
        if not (105.5 <= point.x <= 108 and 8.5 <= point.y <= 12):
            return
        name = tags.get("name:vi", tags.get("name", "")).strip()
        street = " ".join(filter(None, (tags.get("addr:housenumber"), tags.get("addr:street"))))
        self.points[object_type, object_id] = (name, street, point)

    def export(self, output):
        if len(self.boundaries) != 1:
            raise ValueError(f"Expected one HCMC boundary, found {[identifier for identifier, _ in self.boundaries]}")
        boundary_id, boundary = self.boundaries[0]
        rows = []
        named_points = {}
        wards = [(name, shape) for name, shape in self.wards if boundary.intersects(shape)]
        wards.sort(key=lambda item: item[1].area)
        for (object_type, object_id), (name, street, point) in sorted(
            self.points.items(), key=lambda item: (item[0][0] == "node", item[0])
        ):
            if not boundary.covers(point):
                continue
            key = folded(name)
            prior = named_points.setdefault(key, [])
            # A labelled node commonly duplicates the same site mapped as an area.
            if name and object_type == "node" and any(point.distance(other) < 0.00035 for other in prior):
                continue
            if name and object_type != "node":
                prior.append(point)
            ward = next((label for label, shape in wards if shape.covers(point)), "")
            identifier = f"{object_type}/{object_id}"
            if not name and identifier in NAMED_STADIUM_PITCHES:
                name, street = NAMED_STADIUM_PITCHES[identifier]
            name = name or f"Sân bóng đá (OSM {identifier})"
            address = ", ".join(filter(None, (street, ward, "Thành phố Hồ Chí Minh")))
            rows.append((identifier, name[:200], address[:255], ward[:100], f"{point.y:.7f}", f"{point.x:.7f}"))
        if not rows:
            raise ValueError("No football facilities found inside HCMC")
        with open(output, "w", encoding="utf-8", newline="") as file:
            writer = csv.writer(file, delimiter="\t", lineterminator="\n")
            writer.writerow(("osm_id", "name", "address", "ward", "latitude", "longitude"))
            writer.writerows(rows)
        print(f"Exported {len(rows)} records inside OSM boundary relation {boundary_id}.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pbf")
    parser.add_argument("output")
    arguments = parser.parse_args()
    catalog = Catalog()
    catalog.apply_file(arguments.pbf, idx="flex_mem")
    catalog.export(arguments.output)


if __name__ == "__main__":
    main()
