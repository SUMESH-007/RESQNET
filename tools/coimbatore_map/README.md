# Coimbatore raster MBTiles builder

This folder contains a reproducible builder for the Coimbatore offline map pack used by RESQNET.
It reads raw OpenStreetMap data, draws a light raster map style with Pillow, and writes a
spec-compliant MBTiles file with TMS tile rows. It does not use public OSM tile servers, Google
Maps tiles, or any cloud map service.

## Requirements

- Python 3.12
- Packages in `requirements.txt`:

```bash
python -m pip install -r tools/coimbatore_map/requirements.txt
```

- A Windows/Linux/macOS font with Latin support; on Windows the script prefers
  `C:/Windows/Fonts/Nirmala.ttc` (Latin + Tamil), then Segoe UI/Arial, then DejaVu Sans/Noto Sans.
- An OpenStreetMap PBF extract that contains Tamil Nadu.

## 1. Get an authorised OpenStreetMap extract

The pack in this repository was built from the Tamil Nadu PBF extract at Geo2Day (a mirror of
OpenStreetMap extracts under ODbL):

```bash
curl -L --fail --retry 3 -o /tmp/resqnet_map/tamil_nadu.osm.pbf \
  https://geo2day.com/asia/india/tamil_nadu.pbf
```

Downloaded 19 December 2026: 130,576,197 bytes, SHA-256
`d5461fcdf5d6a0979a5fc7a1f3add7d7ab9defeca8ac4e3615eddb46c3cd8912`.
The server reported Last-Modified `Fri, 18 Dec 2026 13:34:46 GMT`. The extract is updated daily,
so a fresh download can have different bytes.

An alternative official extract is Geofabrik's Southern Zone PBF:
`https://download.geofabrik.de/asia/india/southern-zone-latest.osm.pbf` (about 535 MB).
Only the configured Coimbatore bounding box is kept from the extract; the whole India/South
India dataset is never rendered.

## 2. Build the MBTiles pack

```bash
python tools/coimbatore_map/render_coimbatore_mbtiles.py \
  --pbf /tmp/resqnet_map/tamil_nadu.osm.pbf \
  --out offline_maps/coimbatore-osm-z10-16.mbtiles \
  --west 76.80 --south 10.88 --east 77.20 --north 11.18 \
  --min-zoom 10 --max-zoom 16 \
  --scale 2 --threads 16 \
  --cache /tmp/resqnet_map/coimbatore_features.pkl
```

On Windows run this with Windows paths (for example `C:/Users/.../AppData/Local/Temp/...`).
`--cache` is optional: it caches the extracted OSM features so a re-render does not parse the
PBF again. Use `--refresh` to rebuild the cache.

Defaults: bounds `76.80,10.88,77.20,11.18`, zooms 10–16, 2× supersampling, 8 render threads.
All bounds and zoom levels are command-line options, so nearby districts or other regions can be
built later with the same script, as long as the tile count stays under RESQNET's 25,000-tile
and 500 MB limits. The builder refuses a request above 25,000 tiles.

The build took about 192 seconds on the build machine (16 CPU threads) and produced:

| Item | Value |
|---|---|
| File | `offline_maps/coimbatore-osm-z10-16.mbtiles` |
| Size | 144,736,256 bytes (138.03 MB) |
| SHA-256 | `068bb3d392116304e4c5c44131e0d0ac7dc6dda3228ca3417d839953a13bf7f8` |
| Tiles | 5,645 |
| Zooms | 10–16 |
| Bounds | W 76.80, S 10.88, E 77.20, N 11.18 |

Tile counts per zoom: z10 = 4, z11 = 12, z12 = 30, z13 = 80, z14 = 285, z15 = 1,073, z16 = 4,161.

### What the script does

1. Reads the PBF with `pyosmium` using a C++ `KeyFilter` for keys used by the style.
2. Extracts features intersecting the bounds: roads, buildings, water, waterway lines, parks,
   schools, hospitals, railways, airport runways, place/POI labels. Features crossing the boundary
   are clipped with Shapely; features wholly outside are dropped.
3. Draws every tile in the complete tile grid for the declared bounds and zooms:
   - background, parks/green, education/hospital/airport areas, water bodies (with holes),
     building footprints, waterways, railways, roads with casings and fills, footpaths
   - labels with white halos and collision avoidance, POI icons (hospital cross, school, rail,
     bus, airport, landmark), place and neighbourhood names
   - 2× supersampling with LANCZOS downscale, 256×256 PNG output
4. Writes MBTiles with `tiles` (unique index on zoom/column/row) and `metadata` tables. Tile rows
   are stored in **TMS** order (`row = 2^z - 1 - xyz_y`) and metadata declares `scheme=tms`.
5. Writes to a temporary `.part` file, checks the written count equals the expected count, runs
   `VACUUM`, and only then renames the file into place. A partial file never looks like a
   finished pack.

### Style

- Background: warm white `#F8F7F3`
- Parks/woods: light green, outline green
- Water: light blue, outline blue-grey
- Buildings: light warm grey with subtle outline (shown at z15–16)
- Roads: motorway/trunk orange, primary amber, secondary yellow, tertiary pale yellow, residential
  white with grey casing, footpaths thin dashed brown
- Railways: grey line with white dashes
- Hospitals: red cross icon; schools: blue icon; airport: purple icon; landmarks: orange diamond
- Labels: dark grey with white halo; place names larger and bolder; Tamil and Latin names render
  with Nirmala UI when available

## 3. Verify the pack

```bash
python tools/coimbatore_map/verify_coimbatore_mbtiles.py \
  --mbtiles offline_maps/coimbatore-osm-z10-16.mbtiles \
  --report offline_maps/coimbatore-map-verification.json \
  --preview offline_maps/coimbatore-preview.png
```

The verifier checks schema, required metadata, ODbL attribution, TMS row ranges against bounds,
complete coverage for every zoom level, decodes every stored tile as a 256×256 PNG, checks the
tile count and size limits, and checks non-blank tiles at 10 representative locations. The
current pack passes all checks; see `offline_maps/coimbatore-map-verification.json`.

## 4. Device tests

`app/src/androidTest/java/com/resqnet/map/offline/CoimbatoreMapPackTest.kt` validates the real
pack with RESQNET's own `MapPackArchive.verify`, `probeTileZoom`, `MapPackRepository.import`,
`availability`, `OfflineMapTiles.provider` and osmdroid `MBTilesFileArchive` + `BitmapFactory`.
Push the pack to a staging path before running the instrumentation tests:

```bash
adb push offline_maps/coimbatore-osm-z10-16.mbtiles \
  /data/local/tmp/coimbatore-osm-z10-16.mbtiles
./gradlew :app:connectedDevDebugAndroidTest --no-daemon
```

The test copies the staged file into the app's map folder (creating that folder inside the app
process, so storage ownership is correct) and then checks verification, coverage, osmdroid
rendering and the full `MapPackRepository.import` flow. You can also push the pack directly to
`/sdcard/Android/data/com.resqnet.dev/files/map_packs/` after the app has created that folder.
The test is skipped when the large pack file is not present on the device, so the normal
instrumentation suite still runs without it.

## Notes and limits

- The PBF extract is not stored in the project; only the derived MBTiles pack and build scripts
  are stored. Re-download the PBF from the URL above to rebuild.
- The map is raster imagery, not vector tiles. It cannot rotate text; road labels are horizontal.
- Only OpenStreetMap data is shown. Places or roads not mapped in OSM are not drawn.
- The pack is a derived work of OpenStreetMap data under ODbL 1.0. Keep the attribution
  `© OpenStreetMap contributors` and the ODbL notice in the MBTiles metadata and in the app.
- The renderer uses fonts from the build machine for label glyphs; the tile images themselves
  contain the rendered text, so the phone does not need the font.
