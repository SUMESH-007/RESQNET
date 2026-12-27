#!/usr/bin/env python3
"""Verify a raster MBTiles map pack the same way RESQNET validates imported packs.

Checks schema, metadata, TMS row orientation, complete tile coverage for the declared
bounds and zoom levels, PNG/JPEG image validity, size/tile limits, real tiles at
representative Coimbatore locations, and writes preview images for visual inspection.

Usage:
  python tools/coimbatore_map/verify_coimbatore_mbtiles.py \
      --mbtiles offline_maps/coimbatore-osm-z10-16.mbtiles \
      --report offline_maps/coimbatore-map-verification.json \
      --preview /tmp/coimbatore_preview.png
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import math
import os
import sqlite3
import sys
from collections import Counter
from pathlib import Path

from PIL import Image

DEFAULT_BOUNDS = {"north": 11.18, "south": 10.88, "east": 77.20, "west": 76.80}
DEFAULT_MIN_ZOOM = 10
DEFAULT_MAX_ZOOM = 16
TILE_SIZE = 256
MAX_IMPORT_BYTES = 600 * 1024 * 1024
MAX_TILES = 25000

REPRESENTATIVE = [
    ("Coimbatore city centre (Gandhipuram)", 11.0170, 76.9670),
    ("R.S. Puram", 11.0060, 76.9490),
    ("Peelamedu", 11.0260, 77.0050),
    ("Ukkadam lake", 10.9920, 76.9555),
    ("Coimbatore International Airport", 11.0300, 77.0400),
    ("Perur", 10.9760, 76.9230),
    ("Thudiyalur", 11.0800, 76.9440),
    ("Madukkarai", 10.9000, 77.0050),
    ("Annur", 11.1200, 77.1500),
    ("Marudhamalai", 11.0500, 76.8700),
]


def tile_x(lon: float, zoom: int) -> int:
    n = 1 << zoom
    return max(0, min(n - 1, int(math.floor((lon + 180.0) / 360.0 * n))))


def tile_y(lat: float, zoom: int) -> int:
    n = 1 << zoom
    lat = max(-85.05112878, min(85.05112878, lat))
    rad = math.radians(lat)
    return max(0, min(n - 1, int(math.floor((1.0 - math.asinh(math.tan(rad)) / math.pi) / 2.0 * n))))


def tile_ranges(bounds, zoom):
    return (
        tile_x(bounds["west"], zoom),
        tile_x(bounds["east"], zoom),
        tile_y(bounds["north"], zoom),
        tile_y(bounds["south"], zoom),
    )


def expected_tiles(bounds, min_zoom, max_zoom):
    total = 0
    for z in range(min_zoom, max_zoom + 1):
        x0, x1, y0, y1 = tile_ranges(bounds, z)
        total += (x1 - x0 + 1) * (y1 - y0 + 1)
    return total


def image_stats(data: bytes) -> tuple[bool, dict]:
    try:
        img = Image.open(io.BytesIO(data))
        fmt = img.format
        img.load()
        rgb = img.convert("RGB")
        colors = rgb.getcolors(maxcolors=256 * 256)
        ncolors = len(colors) if colors is not None else 257
        # Count pixels that are not the flat background (248,247,243).
        bg = (248, 247, 243)
        non_bg = sum(cnt for cnt, c in colors if c != bg) if colors is not None else -1
        return fmt in ("PNG", "JPEG") and img.size == (TILE_SIZE, TILE_SIZE), {
            "format": fmt,
            "width": img.size[0],
            "height": img.size[1],
            "colors": ncolors,
            "non_background_pixels": non_bg,
        }
    except Exception as e:
        return False, {"error": str(e)}


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--mbtiles", required=True)
    ap.add_argument("--report", default=None)
    ap.add_argument("--preview", default=None)
    ap.add_argument("--preview-zoom", type=int, default=14)
    args = ap.parse_args()

    path = Path(args.mbtiles)
    errors: list[str] = []
    report: dict = {"file": str(path), "checks": {}, "representative_locations": []}
    if not path.is_file():
        print(f"FAIL: file not found: {path}", file=sys.stderr)
        return 2

    size = path.stat().st_size
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    report["size_bytes"] = size
    report["size_mb"] = round(size / (1024 * 1024), 2)
    report["sha256"] = sha
    with open(path, "rb") as f:
        header = f.read(16)
    checks = report["checks"]
    checks["sqlite_header"] = header == b"SQLite format 3\x00"
    checks["size_within_limit"] = 8 * 1024 <= size <= MAX_IMPORT_BYTES
    if not checks["sqlite_header"]:
        errors.append("not an SQLite file")
    if not checks["size_within_limit"]:
        errors.append("file size outside app import limits")

    conn = sqlite3.connect(f"file:{path.as_posix()}?mode=ro", uri=True)
    tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    checks["has_tiles_and_metadata_tables"] = {"tiles", "metadata"} <= tables
    metadata = dict(conn.execute("SELECT name, value FROM metadata").fetchall())
    report["metadata"] = metadata
    checks["required_metadata"] = all(
        metadata.get(k) for k in ("name", "format", "bounds", "minzoom", "maxzoom", "attribution", "license")
    )
    checks["format_png"] = metadata.get("format") == "png"
    checks["complete_marker"] = metadata.get("resqnet_complete") == "1"
    checks["tms_scheme"] = metadata.get("scheme") == "tms"
    checks["attribution_odbl"] = "OpenStreetMap" in metadata.get("attribution", "") and "ODbL" in metadata.get("license", "")
    try:
        parts = [float(x) for x in metadata.get("bounds", "").split(",")]
        bounds = {"west": parts[0], "south": parts[1], "east": parts[2], "north": parts[3]}
    except Exception:
        bounds = dict(DEFAULT_BOUNDS)
        errors.append("invalid bounds metadata")
    min_zoom = int(metadata.get("minzoom", DEFAULT_MIN_ZOOM))
    max_zoom = int(metadata.get("maxzoom", DEFAULT_MAX_ZOOM))
    report["bounds"] = bounds
    report["min_zoom"] = min_zoom
    report["max_zoom"] = max_zoom
    checks["valid_bounds"] = bounds["north"] > bounds["south"] and bounds["east"] > bounds["west"]
    checks["valid_zoom"] = 0 <= min_zoom <= max_zoom <= 22

    tilt = conn.execute("SELECT COUNT(*) FROM tiles").fetchone()[0]
    report["tile_count"] = tilt
    checks["tile_count_within_limit"] = 0 < tilt <= MAX_TILES

    per_zoom = {}
    grid_ok = True
    sample_bad = []
    total_bad_images = 0
    for z, x0, x1, y0, y1, count in conn.execute(
        "SELECT zoom_level, MIN(tile_column), MAX(tile_column), MIN(tile_row), MAX(tile_row), COUNT(*) "
        "FROM tiles GROUP BY zoom_level ORDER BY zoom_level"
    ):
        size_grid = 1 << z
        expected = 0
        ex0, ex1, ey0, ey1 = tile_ranges(bounds, z)
        expected = (ex1 - ex0 + 1) * (ey1 - ey0 + 1)
        # Coordinates must be valid; TMS row = size-1-xyz, and bounds cover the XYZ range.
        tms_ok = (
            x0 >= 0 and x1 < size_grid and y0 >= 0 and y1 < size_grid
            and x0 <= ex0 and x1 >= ex1 and y0 <= (size_grid - 1 - ey1) and y1 >= (size_grid - 1 - ey0)
        )
        if not tms_ok:
            grid_ok = False
        per_zoom[str(z)] = {
            "tiles": count,
            "expected_tiles_for_declared_bounds": expected,
            "columns": [x0, x1],
            "tile_rows_tms": [y0, y1],
            "complete": count == expected,
            "tms_bounds_match": tms_ok,
        }
        if count != expected:
            errors.append(f"z{z}: {count} tiles, expected {expected} for declared bounds")
        if not tms_ok:
            errors.append(f"z{z}: tile coordinate range does not match declared bounds (TMS orientation)")
    report["zoom_stats"] = per_zoom
    checks["zoom_grid_valid"] = grid_ok
    checks["complete_tile_coverage"] = all(v["complete"] for v in per_zoom.values())
    checks["all_declared_zooms_present"] = all(str(z) in per_zoom for z in range(min_zoom, max_zoom + 1))

    # Decode every stored tile: no corrupt, missing or non-image tile may exist.
    t0 = __import__("time").time()
    for (blob,) in conn.execute("SELECT tile_data FROM tiles"):
        ok, st = image_stats(blob)
        if not ok:
            total_bad_images += 1
            if len(sample_bad) < 5:
                sample_bad.append(st)
    report["decoded_all_tiles"] = tilt
    report["decode_seconds"] = round(__import__("time").time() - t0, 1)
    report["bad_images"] = total_bad_images
    checks["all_tiles_valid_images"] = total_bad_images == 0 and tilt > 0
    if total_bad_images:
        errors.append(f"{total_bad_images} invalid tile images")
    conn.close()
    checks["tile_count_within_limit"] = checks["tile_count_within_limit"] and not errors

    # Real tile at each representative location, at max zoom and one overview zoom.
    conn = sqlite3.connect(f"file:{path.as_posix()}?mode=ro", uri=True)
    preview_tiles: dict[tuple[int, int, int], Image.Image] = {}
    for name, lat, lon in REPRESENTATIVE:
        entry = {"name": name, "lat": lat, "lon": lon, "inside_bounds": bounds["south"] <= lat <= bounds["north"] and bounds["west"] <= lon <= bounds["east"]}
        for z in (max_zoom, min(max_zoom, 14)):
            x = tile_x(lon, z)
            y = tile_y(lat, z)
            tms_row = (1 << z) - 1 - y
            row = conn.execute(
                "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?",
                (z, x, tms_row),
            ).fetchone()
            if row is None:
                entry[f"z{z}"] = {"exists": False, "tile": [x, y], "tms_row": tms_row}
                if entry["inside_bounds"] and z == max_zoom:
                    errors.append(f"no tile at {name} (z{z} x{x} y{y})")
                continue
            ok, st = image_stats(row[0])
            # A city tile must contain drawn map content (roads/buildings/labels), not just background.
            entry[f"z{z}"] = {
                "exists": True,
                "tile": [x, y],
                "tms_row": tms_row,
                "bytes": len(row[0]),
                "valid_image": ok,
                "non_background_pixels": st.get("non_background_pixels"),
                "colors": st.get("colors"),
            }
            if not ok:
                errors.append(f"invalid tile at {name} z{z}")
            if entry["inside_bounds"] and z == max_zoom and st.get("non_background_pixels", 0) <= 500:
                errors.append(f"tile at {name} z{z} looks blank ({st.get('non_background_pixels')} non-background pixels)")
            if ok and z == max_zoom:
                img = Image.open(io.BytesIO(row[0])).convert("RGB")
                preview_tiles[(z, x, y)] = img
        report["representative_locations"].append(entry)

    checks["representative_locations_have_tiles"] = all(
        e.get(f"z{max_zoom}", {}).get("exists") and e.get(f"z{max_zoom}", {}).get("non_background_pixels", 0) > 500
        for e in report["representative_locations"] if e["inside_bounds"]
    )

    # Optional stitched preview for visual inspection.
    if args.preview and preview_tiles:
        z = max_zoom
        xs = [k[1] for k in preview_tiles]
        ys = [k[2] for k in preview_tiles]
        # Make a compact contact sheet (one tile per representative location, 4 columns).
        items = [(k, v) for k, v in preview_tiles.items()]
        cols = 4
        rows = (len(items) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * TILE_SIZE, rows * TILE_SIZE), (255, 255, 255))
        for i, (k, img) in enumerate(items):
            sheet.paste(img, ((i % cols) * TILE_SIZE, (i // cols) * TILE_SIZE))
        Path(args.preview).parent.mkdir(parents=True, exist_ok=True)
        sheet.save(args.preview)
        report["preview"] = str(args.preview)
    conn.close()

    checks["no_errors"] = len(errors) == 0
    report["errors"] = errors
    report["status"] = "PASS" if not errors else "FAIL"
    if args.report:
        Path(args.report).parent.mkdir(parents=True, exist_ok=True)
        Path(args.report).write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps({
        "status": report["status"],
        "file": str(path),
        "size_bytes": size,
        "size_mb": report["size_mb"],
        "sha256": sha,
        "tile_count": tilt,
        "bounds": bounds,
        "zooms": [min_zoom, max_zoom],
        "checks": {k: v for k, v in checks.items()},
        "errors": errors,
        "decode_seconds": report["decode_seconds"],
    }, indent=2))
    return 0 if not errors else 1


if __name__ == "__main__":
    raise SystemExit(main())
