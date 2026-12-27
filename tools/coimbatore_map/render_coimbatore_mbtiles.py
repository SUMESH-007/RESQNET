#!/usr/bin/env python3
"""Build a real raster MBTiles map pack for Coimbatore from OpenStreetMap data.

The script reads an authorized OpenStreetMap PBF extract (for example the Tamil Nadu
extract from Geo2Day or the Southern Zone extract from Geofabrik), keeps only the
configured Coimbatore bounding box, draws a light map style with Pillow, and writes
a spec-compliant MBTiles SQLite file whose tile rows are TMS (as MBTiles requires).

Attribution: (c) OpenStreetMap contributors, Open Database License (ODbL) 1.0.

Example:
  python tools/coimbatore_map/render_coimbatore_mbtiles.py \
      --pbf /tmp/resqnet_map/tamil_nadu.osm.pbf \
      --out offline_maps/coimbatore-osm-z10-16.mbtiles
"""

from __future__ import annotations

import argparse
import io
import math
import os
import pickle
import sqlite3
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Iterable

import osmium
from PIL import Image, ImageDraw, ImageFont
from shapely.geometry import LineString, MultiLineString, MultiPolygon, Point, Polygon, box
from shapely.geometry import shape as shapely_shape

# --------------------------------------------------------------------------- defaults

DEFAULT_BOUNDS = {
    "north": 11.18,
    "south": 10.88,
    "east": 77.20,
    "west": 76.80,
}
DEFAULT_MIN_ZOOM = 10
DEFAULT_MAX_ZOOM = 16
TILE_SIZE = 256
PACK_NAME = "Coimbatore OSM (z10-16)"
PACK_DESCRIPTION = (
    "Coimbatore, Tamil Nadu, India - OpenStreetMap raster map for RESQNET. "
    "Roads, buildings, parks, water, railways, schools, hospitals and place names. "
    "Data (c) OpenStreetMap contributors, ODbL 1.0."
)
ATTRIBUTION = "(c) OpenStreetMap contributors"
LICENCE = "Open Database License (ODbL) 1.0"

# --------------------------------------------------------------------------- style

BACKGROUND = (248, 247, 243)
LAYER_ORDER = {
    "green": 10,
    "education": 11,
    "hospital_area": 12,
    "airport": 13,
    "water": 14,
    "building": 20,
    "rail": 30,
    "waterline": 35,
    "path": 40,
    "road": 50,
    "poi": 70,
    "label": 80,
}

POLYGON_STYLE = {
    "green": {"fill": (205, 234, 192), "outline": (170, 210, 158), "minzoom": 11},
    "water": {"fill": (170, 211, 223), "outline": (137, 185, 201), "minzoom": 10},
    "education": {"fill": (250, 240, 215), "outline": (229, 212, 171), "minzoom": 12},
    "hospital_area": {"fill": (252, 229, 229), "outline": (235, 190, 190), "minzoom": 12},
    "airport": {"fill": (236, 232, 241), "outline": (205, 198, 218), "minzoom": 10},
    "building": {"fill": (231, 224, 215), "outline": (204, 195, 184), "minzoom": 15},
}

# Road style at zoom 14. Widths grow with zoom and are clamped for low zooms.
# rank: lower numbers are drawn first (under major roads).
ROAD_STYLES = {
    "motorway": {"rank": 90, "fill": (248, 196, 128), "casing": (196, 132, 68), "w": 5.4, "c": 1.8, "minzoom": 8, "label_minzoom": 12, "label_size": 10.0, "bold": True},
    "motorway_link": {"rank": 88, "fill": (248, 196, 128), "casing": (196, 132, 68), "w": 3.8, "c": 1.4, "minzoom": 10, "label_minzoom": 14, "label_size": 9.0, "bold": False},
    "trunk": {"rank": 86, "fill": (248, 199, 135), "casing": (196, 136, 74), "w": 5.2, "c": 1.8, "minzoom": 8, "label_minzoom": 12, "label_size": 10.0, "bold": True},
    "trunk_link": {"rank": 84, "fill": (248, 199, 135), "casing": (196, 136, 74), "w": 3.7, "c": 1.4, "minzoom": 10, "label_minzoom": 14, "label_size": 9.0, "bold": False},
    "primary": {"rank": 80, "fill": (252, 214, 148), "casing": (196, 143, 82), "w": 4.7, "c": 1.6, "minzoom": 9, "label_minzoom": 12, "label_size": 9.6, "bold": True},
    "primary_link": {"rank": 78, "fill": (252, 214, 148), "casing": (196, 143, 82), "w": 3.4, "c": 1.3, "minzoom": 11, "label_minzoom": 14, "label_size": 8.8, "bold": False},
    "secondary": {"rank": 72, "fill": (253, 231, 174), "casing": (193, 161, 102), "w": 3.9, "c": 1.4, "minzoom": 10, "label_minzoom": 13, "label_size": 9.2, "bold": False},
    "secondary_link": {"rank": 70, "fill": (253, 231, 174), "casing": (193, 161, 102), "w": 3.0, "c": 1.2, "minzoom": 12, "label_minzoom": 15, "label_size": 8.6, "bold": False},
    "tertiary": {"rank": 64, "fill": (255, 246, 205), "casing": (184, 170, 130), "w": 3.1, "c": 1.2, "minzoom": 11, "label_minzoom": 14, "label_size": 8.8, "bold": False},
    "tertiary_link": {"rank": 62, "fill": (255, 246, 205), "casing": (184, 170, 130), "w": 2.5, "c": 1.0, "minzoom": 13, "label_minzoom": 15, "label_size": 8.4, "bold": False},
    "residential": {"rank": 50, "fill": (255, 255, 255), "casing": (196, 191, 183), "w": 2.4, "c": 1.0, "minzoom": 12, "label_minzoom": 15, "label_size": 8.2, "bold": False},
    "unclassified": {"rank": 48, "fill": (255, 255, 255), "casing": (196, 191, 183), "w": 2.3, "c": 1.0, "minzoom": 12, "label_minzoom": 15, "label_size": 8.2, "bold": False},
    "road": {"rank": 46, "fill": (255, 255, 255), "casing": (196, 191, 183), "w": 2.2, "c": 1.0, "minzoom": 12, "label_minzoom": 15, "label_size": 8.2, "bold": False},
    "living_street": {"rank": 44, "fill": (246, 241, 232), "casing": (202, 193, 178), "w": 2.1, "c": 0.9, "minzoom": 13, "label_minzoom": 16, "label_size": 8.0, "bold": False},
    "pedestrian": {"rank": 42, "fill": (244, 239, 230), "casing": (200, 191, 177), "w": 2.2, "c": 0.9, "minzoom": 13, "label_minzoom": 16, "label_size": 8.0, "bold": False},
    "service": {"rank": 32, "fill": (247, 247, 246), "casing": (210, 205, 198), "w": 1.7, "c": 0.8, "minzoom": 14, "label_minzoom": 16, "label_size": 7.4, "bold": False},
    "track": {"rank": 24, "fill": (236, 230, 216), "casing": (196, 186, 166), "w": 1.4, "c": 0.6, "minzoom": 14, "label_minzoom": 16, "label_size": 7.4, "bold": False},
    "footway": {"rank": 16, "fill": (176, 148, 124), "casing": None, "w": 1.1, "c": 0.0, "minzoom": 15, "label_minzoom": 16, "label_size": 7.2, "bold": False},
    "cycleway": {"rank": 15, "fill": (150, 164, 126), "casing": None, "w": 1.1, "c": 0.0, "minzoom": 15, "label_minzoom": 16, "label_size": 7.2, "bold": False},
    "path": {"rank": 14, "fill": (190, 164, 140), "casing": None, "w": 1.0, "c": 0.0, "minzoom": 15, "label_minzoom": 16, "label_size": 7.2, "bold": False},
    "steps": {"rank": 13, "fill": (190, 164, 140), "casing": None, "w": 1.0, "c": 0.0, "minzoom": 15, "label_minzoom": 16, "label_size": 7.2, "bold": False},
}

PLACE_STYLE = {
    "city": {"minzoom": 9, "size": 16.0, "priority": 100, "bold": True},
    "municipality": {"minzoom": 10, "size": 13.5, "priority": 92, "bold": True},
    "town": {"minzoom": 10, "size": 13.0, "priority": 90, "bold": True},
    "suburb": {"minzoom": 12, "size": 11.4, "priority": 78, "bold": True},
    "quarter": {"minzoom": 13, "size": 10.6, "priority": 72, "bold": False},
    "neighbourhood": {"minzoom": 13, "size": 10.4, "priority": 70, "bold": False},
    "village": {"minzoom": 13, "size": 10.3, "priority": 68, "bold": False},
    "hamlet": {"minzoom": 14, "size": 9.6, "priority": 60, "bold": False},
    "locality": {"minzoom": 14, "size": 9.4, "priority": 56, "bold": False},
    "isolated_dwelling": {"minzoom": 15, "size": 9.0, "priority": 48, "bold": False},
}

AREA_LABEL_STYLE = {
    "water": {"minzoom": 12, "size": 9.4, "priority": 64, "color": (60, 118, 142), "italic": True},
    "green": {"minzoom": 13, "size": 9.2, "priority": 58, "color": (66, 112, 62), "italic": True},
    "airport": {"minzoom": 11, "size": 10.2, "priority": 76, "color": (86, 73, 118), "bold": True},
    "education": {"minzoom": 14, "size": 8.8, "priority": 62, "color": (120, 91, 45), "italic": False},
    "hospital_area": {"minzoom": 14, "size": 8.8, "priority": 62, "color": (142, 55, 55), "italic": False},
}

POI_STYLE = {
    "hospital": {"minzoom": 15, "size": 9.0, "priority": 86, "color": (190, 52, 52), "icon": "hospital"},
    "school": {"minzoom": 15, "size": 8.7, "priority": 70, "color": (58, 100, 160), "icon": "school"},
    "railway": {"minzoom": 13, "size": 9.0, "priority": 84, "color": (70, 76, 96), "icon": "rail"},
    "bus": {"minzoom": 15, "size": 8.4, "priority": 66, "color": (30, 128, 128), "icon": "bus"},
    "airport": {"minzoom": 11, "size": 9.6, "priority": 88, "color": (94, 72, 142), "icon": "airport"},
    "landmark": {"minzoom": 15, "size": 8.4, "priority": 54, "color": (150, 96, 44), "icon": "landmark"},
    "peak": {"minzoom": 13, "size": 8.4, "priority": 50, "color": (100, 96, 80), "icon": "peak"},
    "worship": {"minzoom": 16, "size": 8.0, "priority": 42, "color": (120, 90, 130), "icon": "landmark"},
}

# --------------------------------------------------------------------------- helpers


def norm_xy(lon: float, lat: float) -> tuple[float, float]:
    """Web Mercator normalized [0,1] coordinates (x east, y south)."""
    lat = max(-85.05112878, min(85.05112878, lat))
    x = (lon + 180.0) / 360.0
    rad = math.radians(lat)
    y = (1.0 - math.asinh(math.tan(rad)) / math.pi) / 2.0
    return x, y


def in_bounds(lon: float, lat: float, b: dict[str, float]) -> bool:
    return b["west"] <= lon <= b["east"] and b["south"] <= lat <= b["north"]


def tile_x(lon: float, zoom: int) -> int:
    n = 1 << zoom
    return max(0, min(n - 1, int(math.floor((lon + 180.0) / 360.0 * n))))


def tile_y(lat: float, zoom: int) -> int:
    n = 1 << zoom
    lat = max(-85.05112878, min(85.05112878, lat))
    rad = math.radians(lat)
    return max(0, min(n - 1, int(math.floor((1.0 - math.asinh(math.tan(rad)) / math.pi) / 2.0 * n))))


def tile_ranges(bounds: dict[str, float], zoom: int) -> tuple[int, int, int, int]:
    """Returns x_min, x_max, y_min, y_max in XYZ (north = 0) numbering."""
    return (
        tile_x(bounds["west"], zoom),
        tile_x(bounds["east"], zoom),
        tile_y(bounds["north"], zoom),
        tile_y(bounds["south"], zoom),
    )


def tile_count(bounds: dict[str, float], min_zoom: int, max_zoom: int) -> int:
    total = 0
    for z in range(min_zoom, max_zoom + 1):
        x0, x1, y0, y1 = tile_ranges(bounds, z)
        total += (x1 - x0 + 1) * (y1 - y0 + 1)
    return total


def bbox_of_points(points: Iterable[tuple[float, float]]) -> tuple[float, float, float, float]:
    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    return min(xs), min(ys), max(xs), max(ys)


def classify_area(tags: Any) -> str | None:
    if tags.get("building") is not None or tags.get("building:part") is not None:
        return "building"
    natural = tags.get("natural")
    landuse = tags.get("landuse")
    leisure = tags.get("leisure")
    amenity = tags.get("amenity")
    healthcare = tags.get("healthcare")
    aeroway = tags.get("aeroway")
    if natural in ("water", "bay", "strait", "lake") or tags.get("water") is not None or landuse in ("reservoir", "basin") or natural == "wetland":
        return "water"
    if amenity in ("school", "college", "university", "kindergarten"):
        return "education"
    if amenity in ("hospital", "clinic") or healthcare in ("hospital", "clinic") or tags.get("emergency") == "yes":
        return "hospital_area"
    if aeroway in ("aerodrome", "helipad"):
        return "airport"
    if leisure in ("park", "garden", "nature_reserve", "recreation_ground", "golf_course", "stadium", "pitch", "sports_centre", "playground", "water_park", "common"):
        return "green"
    if landuse in ("grass", "forest", "meadow", "recreation_ground", "cemetery", "orchard", "farmland", "village_green", "plant_nursery"):
        return "green"
    if natural in ("wood", "scrub", "grassland", "heath"):
        return "green"
    return None


def classify_poi(tags: Any) -> str | None:
    amenity = tags.get("amenity")
    healthcare = tags.get("healthcare")
    railway = tags.get("railway")
    tourism = tags.get("tourism")
    historic = tags.get("historic")
    leisure = tags.get("leisure")
    aeroway = tags.get("aeroway")
    natural = tags.get("natural")
    public_transport = tags.get("public_transport")
    if amenity in ("hospital", "clinic", "doctors") or healthcare in ("hospital", "clinic"):
        return "hospital"
    if amenity in ("school", "college", "university", "kindergarten"):
        return "school"
    if railway in ("station", "halt", "tram_stop") or public_transport == "station":
        return "railway"
    if amenity == "bus_station":
        return "bus"
    if aeroway in ("aerodrome", "terminal", "helipad"):
        return "airport"
    if tourism in ("attraction", "museum", "viewpoint", "zoo", "theme_park", "gallery", "artwork", "information"):
        return "landmark"
    if historic is not None:
        return "landmark"
    if leisure in ("park", "garden", "stadium", "sports_centre", "golf_course", "water_park", "nature_reserve"):
        return "landmark"
    if natural == "peak":
        return "peak"
    if amenity in ("place_of_worship",):
        return "worship"
    if amenity in ("police", "fire_station", "post_office", "library", "townhall", "courthouse", "community_centre", "arts_centre"):
        return "landmark"
    return None


# --------------------------------------------------------------------------- extraction


@dataclass
class Extracted:
    bounds: dict[str, float]
    features: list[dict[str, Any]] = field(default_factory=list)
    labels: list[dict[str, Any]] = field(default_factory=list)
    stats: dict[str, int] = field(default_factory=dict)


class ExtractHandler(osmium.SimpleHandler):
    def __init__(self, data: Extracted):
        super().__init__()
        self.data = data
        self.b = data.bounds
        self.box = box(self.b["west"], self.b["south"], self.b["east"], self.b["north"])
        self.stats: dict[str, int] = {
            "nodes_seen": 0,
            "ways_seen": 0,
            "areas_seen": 0,
            "roads": 0,
            "rail": 0,
            "waterways": 0,
            "airways": 0,
            "polygons": 0,
            "buildings": 0,
            "labels": 0,
        }

    def _clip_line(self, coords: list[tuple[float, float]]) -> list[list[tuple[float, float]]]:
        if len(coords) < 2:
            return []
        minx, miny, maxx, maxy = bbox_of_points(coords)
        if maxx < self.b["west"] or minx > self.b["east"] or maxy < self.b["south"] or miny > self.b["north"]:
            return []
        if minx >= self.b["west"] and maxx <= self.b["east"] and miny >= self.b["south"] and maxy <= self.b["north"]:
            return [coords]
        try:
            clipped = LineString(coords).intersection(self.box)
        except Exception:
            return []
        if clipped.is_empty:
            return []
        if clipped.geom_type == "LineString":
            return [list(clipped.coords)]
        if clipped.geom_type == "MultiLineString":
            return [list(g.coords) for g in clipped.geoms]
        if clipped.geom_type == "GeometryCollection":
            out = []
            for g in clipped.geoms:
                if g.geom_type == "LineString":
                    out.append(list(g.coords))
                elif g.geom_type == "MultiLineString":
                    out.extend(list(x.coords) for x in g.geoms)
            return out
        return []

    def _add_line(self, coords: list[tuple[float, float]], layer: str, subtype: str, name: str | None, minzoom: int, rank: int) -> bool:
        parts = self._clip_line(coords)
        if not parts:
            return False
        norm_parts = [[norm_xy(lon, lat) for lon, lat in part] for part in parts]
        all_pts = [p for part in norm_parts for p in part]
        minx, miny, maxx, maxy = bbox_of_points(all_pts)
        self.data.features.append({
            "kind": "line",
            "layer": layer,
            "subtype": subtype,
            "name": name or "",
            "minzoom": minzoom,
            "rank": rank,
            "parts": norm_parts,
            "bbox": (minx, miny, maxx, maxy),
        })
        return True

    def _add_polygon(self, outer: list[tuple[float, float]], holes: list[list[tuple[float, float]]], layer: str, name: str | None) -> None:
        if len(outer) < 4:
            return
        minx = min(p[0] for p in outer)
        maxx = max(p[0] for p in outer)
        miny = min(p[1] for p in outer)
        maxy = max(p[1] for p in outer)
        if maxx < self.b["west"] or minx > self.b["east"] or maxy < self.b["south"] or miny > self.b["north"]:
            return
        polys: list[tuple[list[tuple[float, float]], list[list[tuple[float, float]]]]] = []
        crosses = minx < self.b["west"] or maxx > self.b["east"] or miny < self.b["south"] or maxy > self.b["north"]
        if crosses:
            try:
                p = Polygon(outer, holes)
                if not p.is_valid:
                    p = p.buffer(0)
                clipped = p.intersection(self.box)
                if clipped.is_empty:
                    return
                geoms = [clipped] if clipped.geom_type == "Polygon" else list(getattr(clipped, "geoms", []))
                for g in geoms:
                    if g.geom_type != "Polygon" or g.is_empty:
                        continue
                    o = list(g.exterior.coords)
                    h = [list(r.coords) for r in g.interiors]
                    polys.append((o, h))
            except Exception:
                return
        else:
            polys.append((outer, holes))
        if not polys:
            return
        norm_polys = []
        for o, h in polys:
            outer_n = [norm_xy(lon, lat) for lon, lat in o]
            holes_n = [[norm_xy(lon, lat) for lon, lat in ring] for ring in h]
            norm_polys.append((outer_n, holes_n))
        all_n = [pt for o, h in norm_polys for pt in o] + [pt for o, h in norm_polys for ring in h for pt in ring]
        bx0, by0, bx1, by1 = bbox_of_points(all_n)
        self.data.features.append({
            "kind": "polygon",
            "layer": layer,
            "subtype": layer,
            "name": name or "",
            "minzoom": POLYGON_STYLE[layer]["minzoom"],
            "rank": LAYER_ORDER[layer],
            "polygons": norm_polys,
            "bbox": (bx0, by0, bx1, by1),
        })
        self.stats["polygons"] += 1
        if layer == "building":
            self.stats["buildings"] += 1
        if name:
            style = AREA_LABEL_STYLE.get(layer)
            if style:
                sx, sy = self._area_anchor(outer, holes, polys)
                if sx is not None:
                    nx, ny = norm_xy(sx, sy)
                    self.data.labels.append({
                        "kind": "area",
                        "subtype": layer,
                        "name": name,
                        "x": nx,
                        "y": ny,
                        "minzoom": style["minzoom"],
                        "priority": style["priority"],
                        "size": style["size"],
                        "color": style["color"],
                        "bold": style.get("bold", False),
                        "italic": style.get("italic", False),
                        "icon": None,
                    })

    def _area_anchor(self, outer, holes, polys) -> tuple[float | None, float | None]:
        try:
            if not polys:
                return None, None
            # Use the largest polygon's representative point for a label that sits on land.
            best = None
            best_area = -1.0
            for o, h in polys:
                p = Polygon(o, h)
                a = abs(p.area)
                if a > best_area:
                    best_area = a
                    best = p
            if best is not None and not best.is_empty:
                pt = best.representative_point()
                return pt.x, pt.y
        except Exception:
            pass
        return None, None

    def node(self, n) -> None:
        self.stats["nodes_seen"] += 1
        tags = n.tags
        if not tags:
            return
        place = tags.get("place")
        name = tags.get("name")
        try:
            lat, lon = n.lat, n.lon
        except Exception:
            return
        if not in_bounds(lon, lat, self.b):
            return
        nx, ny = norm_xy(lon, lat)
        if place in PLACE_STYLE and name:
            st = PLACE_STYLE[place]
            self.data.labels.append({
                "kind": "place",
                "subtype": place,
                "name": name,
                "x": nx,
                "y": ny,
                "minzoom": st["minzoom"],
                "priority": st["priority"],
                "size": st["size"],
                "color": (55, 55, 55) if st["bold"] else (84, 84, 84),
                "bold": st["bold"],
                "italic": False,
                "icon": None,
            })
        kind = classify_poi(tags)
        if kind and name:
            st = POI_STYLE[kind]
            self.data.labels.append({
                "kind": "poi",
                "subtype": kind,
                "name": name,
                "x": nx,
                "y": ny,
                "minzoom": st["minzoom"],
                "priority": st["priority"],
                "size": st["size"],
                "color": st["color"],
                "bold": kind in ("hospital", "airport"),
                "italic": False,
                "icon": st["icon"],
            })

    def way(self, w) -> None:
        self.stats["ways_seen"] += 1
        tags = w.tags
        if not tags:
            return
        name = tags.get("name") or None
        highway = tags.get("highway")
        railway = tags.get("railway")
        waterway = tags.get("waterway")
        aeroway = tags.get("aeroway")
        if highway not in ROAD_STYLES and railway not in ("rail", "light_rail", "subway", "tram", "narrow_gauge", "monorail") and waterway not in ("river", "canal", "stream", "drain", "brook") and aeroway not in ("runway", "taxiway"):
            return
        coords = []
        try:
            for nd in w.nodes:
                if nd.location.valid():
                    coords.append((nd.lon, nd.lat))
        except Exception:
            return
        if len(coords) < 2:
            return
        if highway in ROAD_STYLES:
            st = ROAD_STYLES[highway]
            if self._add_line(coords, "road", highway, name, st["minzoom"], st["rank"]):
                self.stats["roads"] += 1
        elif railway in ("rail", "light_rail", "subway", "tram", "narrow_gauge", "monorail"):
            added = self._add_line(coords, "rail", railway, name, 11, LAYER_ORDER["rail"])
            if added:
                self.stats["rail"] += 1
            mid = coords[len(coords) // 2]
            if added and name and in_bounds(mid[0], mid[1], self.b) and railway in ("rail", "light_rail", "subway", "tram"):
                self.data.labels.append({
                    "kind": "rail",
                    "subtype": "rail",
                    "name": name,
                    "x": norm_xy(coords[len(coords) // 2][0], coords[len(coords) // 2][1])[0],
                    "y": norm_xy(coords[len(coords) // 2][0], coords[len(coords) // 2][1])[1],
                    "minzoom": 14,
                    "priority": 48,
                    "size": 8.0,
                    "color": (96, 96, 96),
                    "bold": False,
                    "italic": True,
                    "icon": None,
                })
        elif waterway in ("river", "canal", "stream", "drain", "brook"):
            added = self._add_line(coords, "waterline", waterway, name, 12, LAYER_ORDER["waterline"])
            if added:
                self.stats["waterways"] += 1
            mid = coords[len(coords) // 2]
            if added and name and in_bounds(mid[0], mid[1], self.b) and waterway in ("river", "canal"):
                nx, ny = norm_xy(mid[0], mid[1])
                self.data.labels.append({
                    "kind": "waterline",
                    "subtype": waterway,
                    "name": name,
                    "x": nx,
                    "y": ny,
                    "minzoom": 14,
                    "priority": 52,
                    "size": 8.6,
                    "color": (60, 118, 142),
                    "bold": False,
                    "italic": True,
                    "icon": None,
                })
        elif aeroway in ("runway", "taxiway"):
            if self._add_line(coords, "airway", aeroway, None, 12, LAYER_ORDER["airport"] + 1):
                self.stats["airways"] += 1

    def area(self, a) -> None:
        self.stats["areas_seen"] += 1
        tags = a.tags
        if not tags:
            return
        layer = classify_area(tags)
        if layer is None:
            return
        name = tags.get("name") or None
        try:
            for outer in a.outer_rings():
                outer_coords = [(nd.lon, nd.lat) for nd in outer if nd.location.valid()]
                if len(outer_coords) < 4:
                    continue
                holes = []
                for inner in a.inner_rings(outer):
                    ring = [(nd.lon, nd.lat) for nd in inner if nd.location.valid()]
                    if len(ring) >= 4:
                        holes.append(ring)
                self._add_polygon(outer_coords, holes, layer, name)
        except Exception:
            return


FILTER_KEYS = (
    "place", "amenity", "healthcare", "railway", "tourism", "historic", "leisure",
    "aeroway", "natural", "public_transport", "highway", "waterway", "landuse",
    "building", "building:part", "water", "emergency",
)


def extract_osm(pbf: str, bounds: dict[str, float]) -> Extracted:
    data = Extracted(bounds=bounds)
    handler = ExtractHandler(data)
    t0 = time.time()
    print(f"Reading {pbf} ...", flush=True)
    # KeyFilter runs inside pyosmium's C++ reader, so Python callbacks are only made for objects
    # with a tag this map style needs (most untagged OSM nodes are skipped there, not in Python).
    processor = (
        osmium.FileProcessor(pbf)
        .with_locations()
        .with_areas()
        .with_filter(osmium.filter.KeyFilter(*FILTER_KEYS))
    )
    for obj in processor:
        if obj.is_node():
            handler.node(obj)
        elif obj.is_way():
            handler.way(obj)
        elif obj.is_area():
            handler.area(obj)
    data.stats.update(handler.stats)
    # Remove obvious duplicate labels (for example a hospital area and its POI node).
    seen: list[dict[str, Any]] = []
    deduped: list[dict[str, Any]] = []
    for lab in sorted(data.labels, key=lambda x: (-x["priority"], x["mindzoom"] if "mindzoom" in x else x["minzoom"])):
        key_name = lab["name"].strip().lower()
        dup = False
        for prev in seen:
            if prev["name"].strip().lower() == key_name:
                dx = prev["x"] - lab["x"]
                dy = prev["y"] - lab["y"]
                if dx * dx + dy * dy < 4e-10:
                    dup = True
                    break
        if dup:
            continue
        seen.append(lab)
        deduped.append(lab)
    data.labels = deduped
    data.stats["labels"] = len(data.labels)
    print(
        "Extracted: "
        + ", ".join(f"{k}={v}" for k, v in data.stats.items())
        + f" in {time.time() - t0:.1f}s",
        flush=True,
    )
    return data


# --------------------------------------------------------------------------- rendering


class Fonts:
    def __init__(self, scale: int):
        self.scale = scale
        self.path = find_font()
        self.cache: dict[tuple[int, bool, bool], ImageFont.FreeTypeFont | ImageFont.ImageFont] = {}
        self.tamil_capable = bool(self.path and ("nirmala" in self.path.lower() or "noto" in self.path.lower() or "latha" in self.path.lower()))
        print(f"Label font: {self.path}", flush=True)

    def get(self, size: float, bold: bool = False, italic: bool = False):
        px = max(6, int(round(size * self.scale)))
        key = (px, bold, italic)
        if key not in self.cache:
            path = self.path
            if path and bold:
                bold_path = find_bold_font(path)
                if bold_path:
                    path = bold_path
            try:
                self.cache[key] = ImageFont.truetype(path, px) if path else ImageFont.load_default()
            except Exception:
                self.cache[key] = ImageFont.load_default()
        return self.cache[key]


def find_font() -> str | None:
    candidates = [
        "C:/Windows/Fonts/Nirmala.ttc",
        "C:/Windows/Fonts/segoeui.ttf",
        "C:/Windows/Fonts/arial.ttf",
        "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/noto/NotoSansTamil-Regular.ttf",
        "/Library/Fonts/Arial Unicode.ttf",
    ]
    for p in candidates:
        if os.path.isfile(p):
            return p
    return None


def find_bold_font(regular: str) -> str | None:
    if "Nirmala" in regular:
        candidate = regular.replace("Nirmala.ttc", "NirmalaB.ttf")
        if os.path.isfile(candidate):
            return candidate
    if "segoeui.ttf" in regular:
        candidate = regular.replace("segoeui.ttf", "segoeuib.ttf")
        if os.path.isfile(candidate):
            return candidate
    if "arial.ttf" in regular:
        candidate = regular.replace("arial.ttf", "arialbd.ttf")
        if os.path.isfile(candidate):
            return candidate
    if "DejaVuSans.ttf" in regular:
        candidate = regular.replace("DejaVuSans.ttf", "DejaVuSans-Bold.ttf")
        if os.path.isfile(candidate):
            return candidate
    return None


@dataclass
class DrawItem:
    feature: dict[str, Any]
    geom: list[Any]
    bbox: tuple[float, float, float, float]


@dataclass
class TileLabel:
    text: str
    x: float
    y: float
    size: float
    priority: int
    color: tuple[int, int, int]
    bold: bool = False
    italic: bool = False
    icon: str | None = None
    kind: str = "label"


def road_width(cls: str, zoom: int) -> tuple[float, float]:
    st = ROAD_STYLES[cls]
    scale = 2.0 ** ((zoom - 14) * 0.75)
    fill = max(0.8, st["w"] * scale)
    casing = fill + max(0.7, st["c"] * scale)
    return fill, casing


def project_feature(feature: dict[str, Any], world: float) -> tuple[list[Any], tuple[float, float, float, float]]:
    if feature["kind"] == "line":
        parts = []
        xs = []
        ys = []
        for part in feature["parts"]:
            pts = [(p[0] * world, p[1] * world) for p in part]
            parts.append(pts)
            xs.extend(p[0] for p in pts)
            ys.extend(p[1] for p in pts)
        return parts, (min(xs), min(ys), max(xs), max(ys))
    polys = []
    xs = []
    ys = []
    for outer, holes in feature["polygons"]:
        o = [(p[0] * world, p[1] * world) for p in outer]
        h = [[(p[0] * world, p[1] * world) for p in ring] for ring in holes]
        polys.append((o, h))
        xs.extend(p[0] for p in o)
        ys.extend(p[1] for p in o)
    return polys, (min(xs), min(ys), max(xs), max(ys))


def build_zoom_index(data: Extracted, zoom: int, bounds: dict[str, float]):
    world = float(TILE_SIZE << zoom)
    x0, x1, y0, y1 = tile_ranges(bounds, zoom)
    tile_features: dict[tuple[int, int], list[DrawItem]] = {}
    tile_labels: dict[tuple[int, int], list[TileLabel]] = {}

    def add_to_tiles(tx0: int, tx1: int, ty0: int, ty1: int, item: DrawItem | None = None, label: TileLabel | None = None):
        tx0 = max(tx0, x0)
        tx1 = min(tx1, x1)
        ty0 = max(ty0, y0)
        ty1 = min(ty1, y1)
        if tx0 > tx1 or ty0 > ty1:
            return
        for tx in range(tx0, tx1 + 1):
            for ty in range(ty0, ty1 + 1):
                key = (tx, ty)
                if item is not None:
                    tile_features.setdefault(key, []).append(item)
                if label is not None:
                    tile_labels.setdefault(key, []).append(label)

    for feature in data.features:
        if feature["minzoom"] > zoom:
            continue
        geom, (bx0, by0, bx1, by1) = project_feature(feature, world)
        item = DrawItem(feature, geom, (bx0, by0, bx1, by1))
        add_to_tiles(
            int(math.floor(bx0 / TILE_SIZE)),
            int(math.floor(bx1 / TILE_SIZE)),
            int(math.floor(by0 / TILE_SIZE)),
            int(math.floor(by1 / TILE_SIZE)),
            item=item,
        )
        # Road and waterway name labels along the line.
        if feature["kind"] == "line" and feature["name"]:
            if feature["layer"] == "road":
                st = ROAD_STYLES[feature["subtype"]]
                if zoom < st["label_minzoom"]:
                    continue
                label_minzoom = st["label_minzoom"]
                size = st["label_size"]
                priority = 35 + st["rank"] // 2
                color = (84, 84, 84)
                bold = st["bold"]
                italic = False
                kind = "road_label"
            elif feature["layer"] == "waterline":
                continue  # static waterway labels are already in labels
            else:
                continue
            if zoom < label_minzoom:
                continue
            for pts in geom:
                if len(pts) < 2:
                    continue
                total_len = 0.0
                seglens = []
                for i in range(1, len(pts)):
                    d = math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1])
                    seglens.append(d)
                    total_len += d
                if total_len < 70.0 * (2 if zoom >= 16 else 1):
                    continue
                spacing = 230.0 if zoom >= 15 else 300.0
                count = max(1, min(6, int(total_len // spacing)))
                for k in range(count):
                    target = total_len * (k + 0.5) / count
                    acc = 0.0
                    for i, d in enumerate(seglens):
                        if acc + d >= target:
                            frac = (target - acc) / d if d > 0 else 0.0
                            ax = pts[i][0] + (pts[i + 1][0] - pts[i][0]) * frac
                            ay = pts[i][1] + (pts[i + 1][1] - pts[i][1]) * frac
                            tx = int(math.floor(ax / TILE_SIZE))
                            ty = int(math.floor(ay / TILE_SIZE))
                            lab = TileLabel(
                                text=feature["name"],
                                x=ax - tx * TILE_SIZE,
                                y=ay - ty * TILE_SIZE,
                                size=size,
                                priority=priority,
                                color=color,
                                bold=bold,
                                italic=italic,
                                icon=None,
                                kind=kind,
                            )
                            add_to_tiles(tx, tx, ty, ty, label=lab)
                            break
                        acc += d

    for lab in data.labels:
        if lab["minzoom"] > zoom:
            continue
        px = lab["x"] * world
        py = lab["y"] * world
        tx = int(math.floor(px / TILE_SIZE))
        ty = int(math.floor(py / TILE_SIZE))
        if not (x0 <= tx <= x1 and y0 <= ty <= y1):
            continue
        tile_labels.setdefault((tx, ty), []).append(TileLabel(
            text=lab["name"],
            x=px - tx * TILE_SIZE,
            y=py - ty * TILE_SIZE,
            size=lab["size"],
            priority=lab["priority"],
            color=lab["color"],
            bold=lab.get("bold", False),
            italic=lab.get("italic", False),
            icon=lab.get("icon"),
            kind=lab["kind"],
        ))
    return tile_features, tile_labels


def format_width(value: float) -> int:
    return max(1, int(round(value)))


def draw_dashed_line(draw: ImageDraw.ImageDraw, pts: list[tuple[float, float]], fill, width: int, dash: float, gap: float):
    if len(pts) < 2:
        return
    phase = 0.0
    drawing = True
    for i in range(1, len(pts)):
        x0, y0 = pts[i - 1]
        x1, y1 = pts[i]
        seg_len = math.hypot(x1 - x0, y1 - y0)
        if seg_len <= 0:
            continue
        pos = 0.0
        while pos < seg_len:
            remain = (dash if drawing else gap) - phase
            step = min(remain, seg_len - pos)
            if drawing:
                a = pos / seg_len
                b = (pos + step) / seg_len
                draw.line(
                    [(x0 + (x1 - x0) * a, y0 + (y1 - y0) * a), (x0 + (x1 - x0) * b, y0 + (y1 - y0) * b)],
                    fill=fill, width=width,
                )
            pos += step
            phase += step
            if phase >= (dash if drawing else gap) - 1e-9:
                phase = 0.0
                drawing = not drawing


def draw_icon(draw: ImageDraw.ImageDraw, icon: str, cx: float, cy: float, size: float, color: tuple[int, int, int]):
    r = size / 2.0
    if icon == "hospital":
        draw.rounded_rectangle([cx - r, cy - r, cx + r, cy + r], radius=r * 0.28, fill=color)
        w = max(2, int(round(size * 0.16)))
        draw.rectangle([cx - r * 0.55, cy - w / 2, cx + r * 0.55, cy + w / 2], fill=(255, 255, 255))
        draw.rectangle([cx - w / 2, cy - r * 0.55, cx + w / 2, cy + r * 0.55], fill=(255, 255, 255))
        return
    if icon == "school":
        draw.rounded_rectangle([cx - r, cy - r, cx + r, cy + r], radius=r * 0.22, fill=color)
        # simple white book / graduation cap
        draw.polygon([(cx - r * 0.62, cy - r * 0.12), (cx, cy - r * 0.48), (cx + r * 0.62, cy - r * 0.12), (cx, cy + r * 0.22)], fill=(255, 255, 255))
        draw.rectangle([cx - r * 0.30, cy + r * 0.16, cx + r * 0.30, cy + r * 0.45], fill=(255, 255, 255))
        return
    if icon == "rail":
        draw.rounded_rectangle([cx - r, cy - r, cx + r, cy + r], radius=r * 0.22, fill=color)
        draw.rectangle([cx - r * 0.50, cy - r * 0.56, cx + r * 0.50, cy + r * 0.22], fill=(255, 255, 255))
        draw.rectangle([cx - r * 0.32, cy - r * 0.34, cx + r * 0.32, cy - r * 0.06], fill=color)
        draw.ellipse([cx - r * 0.48, cy + r * 0.30, cx - r * 0.18, cy + r * 0.60], fill=(255, 255, 255))
        draw.ellipse([cx + r * 0.18, cy + r * 0.30, cx + r * 0.48, cy + r * 0.60], fill=(255, 255, 255))
        return
    if icon == "bus":
        draw.rounded_rectangle([cx - r, cy - r, cx + r, cy + r], radius=r * 0.22, fill=color)
        draw.rounded_rectangle([cx - r * 0.58, cy - r * 0.48, cx + r * 0.58, cy + r * 0.24], radius=r * 0.15, fill=(255, 255, 255))
        draw.rectangle([cx - r * 0.42, cy - r * 0.30, cx + r * 0.42, cy - r * 0.04], fill=color)
        draw.ellipse([cx - r * 0.55, cy + r * 0.32, cx - r * 0.22, cy + r * 0.64], fill=(255, 255, 255))
        draw.ellipse([cx + r * 0.22, cy + r * 0.32, cx + r * 0.55, cy + r * 0.64], fill=(255, 255, 255))
        return
    if icon == "airport":
        draw.rounded_rectangle([cx - r, cy - r, cx + r, cy + r], radius=r * 0.22, fill=color)
        # simple airplane silhouette pointing right
        body = [(cx - r * 0.62, cy + r * 0.02), (cx + r * 0.64, cy - r * 0.08), (cx + r * 0.64, cy + r * 0.05), (cx - r * 0.62, cy + r * 0.16)]
        draw.polygon(body, fill=(255, 255, 255))
        draw.polygon([(cx - r * 0.10, cy - r * 0.02), (cx + r * 0.10, cy - r * 0.55), (cx + r * 0.24, cy - r * 0.55), (cx + r * 0.08, cy - r * 0.02)], fill=(255, 255, 255))
        draw.polygon([(cx - r * 0.10, cy + r * 0.10), (cx + r * 0.10, cy + r * 0.55), (cx + r * 0.24, cy + r * 0.55), (cx + r * 0.08, cy + r * 0.10)], fill=(255, 255, 255))
        return
    if icon == "peak":
        draw.polygon([(cx, cy - r), (cx + r, cy + r), (cx - r, cy + r)], fill=color)
        draw.polygon([(cx, cy - r), (cx + r * 0.36, cy - r * 0.05), (cx, cy - r * 0.28), (cx - r * 0.36, cy - r * 0.05)], fill=(255, 255, 255))
        return
    # landmark: orange diamond with a white dot
    draw.polygon([(cx, cy - r), (cx + r, cy), (cx, cy + r), (cx - r, cy)], fill=color)
    draw.ellipse([cx - r * 0.28, cy - r * 0.28, cx + r * 0.28, cy + r * 0.28], fill=(255, 255, 255))


def draw_tile(
    tx: int, ty: int,
    items_by_layer: dict[str, list[DrawItem]] | None,
    labels: list[TileLabel],
    fonts: Fonts,
    scale: int,
    tamil_capable: bool,
) -> bytes:
    size = TILE_SIZE * scale
    img = Image.new("RGB", (size, size), BACKGROUND)
    draw = ImageDraw.Draw(img)

    def draw_polygon_layer(layer: str):
        items = items_by_layer.get(layer) if items_by_layer else None
        if not items:
            return
        style = POLYGON_STYLE[layer]
        for item in items:
            for outer, holes in item.geom:
                pts = [(p[0] * scale - tx * TILE_SIZE * scale, p[1] * scale - ty * TILE_SIZE * scale) for p in outer]
                if len(pts) >= 3:
                    draw.polygon(pts, fill=style["fill"])
                    if holes:
                        for ring in holes:
                            hpts = [(p[0] * scale - tx * TILE_SIZE * scale, p[1] * scale - ty * TILE_SIZE * scale) for p in ring]
                            if len(hpts) >= 3:
                                draw.polygon(hpts, fill=BACKGROUND)
                                if layer != "building":
                                    draw.line(hpts + [hpts[0]], fill=style["outline"], width=max(1, int(0.7 * scale)), joint="curve")
                    if layer != "building":
                        draw.line(pts + [pts[0]], fill=style["outline"], width=max(1, int(0.7 * scale)), joint="curve")
                    else:
                        draw.line(pts + [pts[0]], fill=style["outline"], width=max(1, int(0.55 * scale)), joint="curve")

    for layer in ("green", "education", "hospital_area", "airport", "water", "building"):
        draw_polygon_layer(layer)

    # Airport runways / taxiways
    for item in (items_by_layer.get("airway") if items_by_layer else []) or []:
        for pts in item.geom:
            p = [(x * scale - tx * TILE_SIZE * scale, y * scale - ty * TILE_SIZE * scale) for x, y in pts]
            if len(p) >= 2:
                draw.line(p, fill=(170, 166, 180), width=max(2, int(3.2 * scale)), joint="curve")
                draw.line(p, fill=(225, 222, 230), width=max(1, int(1.2 * scale)), joint="curve")

    # Waterways
    for item in (items_by_layer.get("waterline") if items_by_layer else []) or []:
        for pts in item.geom:
            p = [(x * scale - tx * TILE_SIZE * scale, y * scale - ty * TILE_SIZE * scale) for x, y in pts]
            if len(p) >= 2:
                w = max(1, int(round((1.4 if item.feature["subtype"] in ("river", "canal") else 0.9) * scale)))
                draw.line(p, fill=(155, 202, 218), width=w, joint="curve")

    # Rail
    for item in (items_by_layer.get("rail") if items_by_layer else []) or []:
        for pts in item.geom:
            p = [(x * scale - tx * TILE_SIZE * scale, y * scale - ty * TILE_SIZE * scale) for x, y in pts]
            if len(p) >= 2:
                w = max(1, int(round(1.8 * scale)))
                draw.line(p, fill=(118, 118, 118), width=w, joint="curve")
                draw_dashed_line(draw, p, (255, 255, 255), max(1, int(round(0.8 * scale))), 5.0 * scale, 5.0 * scale)

    # Roads: draw minor before major so major roads bridge over junctions.
    road_items = (items_by_layer.get("road") if items_by_layer else []) or []
    road_items = sorted(road_items, key=lambda it: it.feature["rank"])
    for item in road_items:
        cls = item.feature["subtype"]
        st = ROAD_STYLES[cls]
        fill_w, casing_w = road_width(cls, 0)  # placeholder, replaced below
        zoom = 0
        # zoom is encoded by scale of coordinates; pass real zoom through feature? use width per zoom via item.zoom
        zoom = getattr(item, "zoom", 0)
        fill_w, casing_w = road_width(cls, zoom)
        fill_px = max(1, int(round(fill_w * scale)))
        casing_px = max(fill_px + 1, int(round(casing_w * scale)))
        for pts in item.geom:
            p = [(x * scale - tx * TILE_SIZE * scale, y * scale - ty * TILE_SIZE * scale) for x, y in pts]
            if len(p) < 2:
                continue
            if cls in ("footway", "cycleway", "path", "steps"):
                draw_dashed_line(draw, p, st["fill"], fill_px, 3.0 * scale, 3.0 * scale)
                continue
            if st["casing"] is not None:
                draw.line(p, fill=st["casing"], width=casing_px, joint="curve")
            draw.line(p, fill=st["fill"], width=fill_px, joint="curve")

    # Labels and icons with simple collision avoidance.
    placed: list[tuple[float, float, float, float]] = []
    # Sort by priority descending, but draw labels in that order.
    labels_sorted = sorted(labels, key=lambda l: -l.priority)
    for lab in labels_sorted:
        if not lab.text:
            continue
        if not tamil_capable and any(ord(ch) > 0x024F for ch in lab.text):
            continue
        font = fonts.get(lab.size, bold=lab.bold, italic=lab.italic)
        bx = lab.x * scale
        by = lab.y * scale
        if lab.icon:
            icon_size = max(9.0, lab.size * 1.35) * scale
            draw_icon(draw, lab.icon, bx, by, icon_size, lab.color)
            text_x = bx + icon_size * 0.62
            text_y = by
            anchor = "lm"
        elif lab.kind == "place":
            text_x = bx
            text_y = by
            anchor = "mm"
        else:
            text_x = bx
            text_y = by
            anchor = "mm"
        stroke = max(1, int(round(1.7 * scale))) if lab.kind in ("place", "road_label", "area", "rail", "waterline", "poi") else 0
        try:
            bbox = draw.textbbox((text_x, text_y), lab.text, font=font, anchor=anchor, stroke_width=stroke)
        except Exception:
            bbox = (text_x - 20, text_y - 6, text_x + 20, text_y + 6)
        pad = 1.0 * scale
        rect = (bbox[0] - pad, bbox[1] - pad, bbox[2] + pad, bbox[3] + pad)
        # Clip to a generous margin so labels partially on a tile are still drawn.
        if rect[2] < -40 * scale or rect[0] > size + 40 * scale or rect[3] < -20 * scale or rect[1] > size + 20 * scale:
            continue
        collides = False
        for pr in placed:
            if rect[0] < pr[2] and rect[2] > pr[0] and rect[1] < pr[3] and rect[3] > pr[1]:
                collides = True
                break
        if collides:
            continue
        placed.append(rect)
        halo = (255, 255, 255) if lab.kind not in ("road_label",) else (250, 249, 246)
        try:
            draw.text(
                (text_x, text_y), lab.text, font=font, fill=lab.color, anchor=anchor,
                stroke_width=stroke, stroke_fill=halo,
            )
        except Exception:
            pass

    if scale != 1:
        img = img.resize((TILE_SIZE, TILE_SIZE), Image.Resampling.LANCZOS)
    buf = io.BytesIO()
    img.save(buf, format="PNG", compress_level=6)
    return buf.getvalue()


def render_mbtiles(data: Extracted, out_path: str, min_zoom: int, max_zoom: int, scale: int, threads: int, sync_flag: str):
    bounds = data.bounds
    out = Path(out_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    part = out.with_suffix(out.suffix + ".part")
    if part.exists():
        part.unlink()
    conn = sqlite3.connect(part)
    conn.execute("PRAGMA journal_mode=OFF")
    conn.execute("PRAGMA synchronous=OFF")
    conn.execute("CREATE TABLE metadata (name TEXT, value TEXT)")
    conn.execute("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
    conn.execute("CREATE UNIQUE INDEX tile_index ON tiles (zoom_level, tile_column, tile_row)")

    metadata = {
        "name": PACK_NAME,
        "format": "png",
        "type": "baselayer",
        "version": "1.0",
        "description": PACK_DESCRIPTION,
        "attribution": ATTRIBUTION,
        "license": LICENCE,
        "bounds": f"{bounds['west']:.6f},{bounds['south']:.6f},{bounds['east']:.6f},{bounds['north']:.6f}",
        "center": "76.9558,11.0168,12",
        "minzoom": str(min_zoom),
        "maxzoom": str(max_zoom),
        "scheme": "tms",
        "resqnet_complete": "1",
        "source": "OpenStreetMap data (ODbL 1.0); Tamil Nadu extract",
    }
    conn.executemany("INSERT INTO metadata (name, value) VALUES (?, ?)", metadata.items())
    conn.commit()

    fonts = Fonts(scale)
    total_tiles = tile_count(bounds, min_zoom, max_zoom)
    expected = 0
    written = 0
    t_all = time.time()
    print(f"Rendering {total_tiles} tiles, zooms {min_zoom}-{max_zoom}, scale {scale}, threads {threads}", flush=True)

    for zoom in range(min_zoom, max_zoom + 1):
        t0 = time.time()
        tile_features, tile_labels = build_zoom_index(data, zoom, bounds)
        x0, x1, y0, y1 = tile_ranges(bounds, zoom)
        tiles = [(tx, ty) for tx in range(x0, x1 + 1) for ty in range(y0, y1 + 1)]
        expected += len(tiles)
        # Group each tile's features by layer and set the zoom on each item for width.
        for key, items in tile_features.items():
            for it in items:
                try:
                    setattr(it, "zoom", zoom)
                except Exception:
                    pass
        by_layer: dict[tuple[int, int], dict[str, list[DrawItem]]] = {}
        for key, items in tile_features.items():
            layers: dict[str, list[DrawItem]] = {}
            for it in items:
                layers.setdefault(it.feature["layer"], []).append(it)
            by_layer[key] = layers

        def render_one(tile):
            tx, ty = tile
            return tx, ty, draw_tile(tx, ty, by_layer.get(tile), tile_labels.get(tile, []), fonts, scale, fonts.tamil_capable)

        rows = []
        if threads > 1:
            with ThreadPoolExecutor(max_workers=threads) as ex:
                for tx, ty, png in ex.map(render_one, tiles, chunksize=16):
                    rows.append((zoom, tx, (1 << zoom) - 1 - ty, sqlite3.Binary(png)))
                    written += 1
        else:
            for tile in tiles:
                tx, ty, png = render_one(tile)
                rows.append((zoom, tx, (1 << zoom) - 1 - ty, sqlite3.Binary(png)))
                written += 1
        conn.executemany("INSERT OR REPLACE INTO tiles (zoom_level, tile_column, tile_row, tile_data) VALUES (?, ?, ?, ?)", rows)
        conn.commit()
        print(f"  zoom {zoom}: {len(tiles)} tiles in {time.time() - t0:.1f}s (total {written}/{total_tiles})", flush=True)

    conn.execute("CREATE TABLE IF NOT EXISTS map (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_id TEXT)")
    conn.execute("CREATE TABLE IF NOT EXISTS images (tile_data BLOB, tile_id TEXT)")
    if sync_flag:
        conn.execute("INSERT OR REPLACE INTO metadata (name, value) VALUES ('resqnet_complete', '1')")
    conn.commit()
    conn.execute("VACUUM")
    conn.commit()
    conn.close()
    if written != expected:
        raise RuntimeError(f"Tile count mismatch: wrote {written}, expected {expected}")
    os.replace(part, out)
    size = out.stat().st_size
    print(f"Done: {out} | tiles={written} | size={size} bytes ({size / (1024 * 1024):.1f} MB) in {time.time() - t_all:.1f}s", flush=True)


def load_or_extract(pbf: str, bounds: dict[str, float], cache: str | None, refresh: bool) -> Extracted:
    if cache and os.path.isfile(cache) and not refresh:
        with open(cache, "rb") as f:
            data = pickle.load(f)
        if data.bounds == bounds:
            print(f"Loaded cached extraction: {cache}", flush=True)
            return data
    data = extract_osm(pbf, bounds)
    if cache:
        tmp = cache + ".tmp"
        with open(tmp, "wb") as f:
            pickle.dump(data, f)
        os.replace(tmp, cache)
        print(f"Saved extraction cache: {cache}", flush=True)
    return data


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--pbf", required=True, help="OpenStreetMap PBF extract")
    ap.add_argument("--out", required=True, help="Output .mbtiles path")
    ap.add_argument("--north", type=float, default=DEFAULT_BOUNDS["north"])
    ap.add_argument("--south", type=float, default=DEFAULT_BOUNDS["south"])
    ap.add_argument("--east", type=float, default=DEFAULT_BOUNDS["east"])
    ap.add_argument("--west", type=float, default=DEFAULT_BOUNDS["west"])
    ap.add_argument("--min-zoom", type=int, default=DEFAULT_MIN_ZOOM)
    ap.add_argument("--max-zoom", type=int, default=DEFAULT_MAX_ZOOM)
    ap.add_argument("--scale", type=int, default=2, help="Supersampling factor (1 or 2)")
    ap.add_argument("--threads", type=int, default=8)
    ap.add_argument("--cache", default=None, help="Optional extraction cache path")
    ap.add_argument("--refresh", action="store_true", help="Ignore and rebuild extraction cache")
    args = ap.parse_args()

    if not os.path.isfile(args.pbf):
        print(f"PBF not found: {args.pbf}", file=sys.stderr)
        return 2
    bounds = {"north": args.north, "south": args.south, "east": args.east, "west": args.west}
    if not (bounds["north"] > bounds["south"] and bounds["east"] > bounds["west"]):
        print("Invalid bounds", file=sys.stderr)
        return 2
    if args.min_zoom < 0 or args.max_zoom > 22 or args.min_zoom > args.max_zoom:
        print("Invalid zoom range", file=sys.stderr)
        return 2
    count = tile_count(bounds, args.min_zoom, args.max_zoom)
    print(f"Bounds: W {bounds['west']} S {bounds['south']} E {bounds['east']} N {bounds['north']}", flush=True)
    print(f"Zoom: {args.min_zoom}-{args.max_zoom}; tiles: {count}", flush=True)
    if count > 25000:
        print("Tile count exceeds the RESQNET import limit (25,000). Reduce bounds or zoom.", file=sys.stderr)
        return 2
    data = load_or_extract(args.pbf, bounds, args.cache, args.refresh)
    render_mbtiles(data, args.out, args.min_zoom, args.max_zoom, max(1, args.scale), max(1, args.threads), "resqnet_complete")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
