# Coimbatore offline map pack for RESQNET

This folder contains the ready-to-import raster MBTiles map pack for Coimbatore, Tamil Nadu.

## Pack files

| Item | Value |
|---|---|
| Map file | `offline_maps/coimbatore-osm-z10-16.mbtiles` |
| File size | 144,736,256 bytes (138.03 MB) |
| SHA-256 | `068bb3d392116304e4c5c44131e0d0ac7dc6dda3228ca3417d839953a13bf7f8` |
| Name | `Coimbatore OSM (z10-16)` |
| Format | PNG raster tiles, MBTiles 1.3 (SQLite), TMS rows |
| Bounds (W, S, E, N) | 76.80, 10.88, 77.20, 11.18 |
| Zoom levels | 10 to 16 |
| Tile count | 5,645 (z10: 4, z11: 12, z12: 30, z13: 80, z14: 285, z15: 1,073, z16: 4,161) |
| Metadata complete marker | `resqnet_complete=1` |
| Data licence | Open Database License (ODbL) 1.0 |
| Attribution | © OpenStreetMap contributors |

The area covers Coimbatore city, Gandhipuram, R.S. Puram, Peelamedu, Ukkadam, Perur,
Thudiyalur, Madukkarai, Annur, Marudhamalai, Coimbatore International Airport and the
surrounding countryside inside the rectangle above.

## Map content

The pack was rendered from OpenStreetMap data for the Tamil Nadu extract dated
18 December 2026 (source PBF SHA-256 `d5461fcdf5d6a0979a5fc7a1f3add7d7ab9defeca8ac4e3615eddb46c3cd8912`).
It contains 230,861 extracted features inside the bounds, including:

- 165,820 building footprints
- 63,144 road ways (motorway, trunk, primary, secondary, tertiary, residential, service, paths)
- 567 parks / green areas, 206 water areas, 376 waterway lines
- 364 railway lines, 75 airport runway/taxiway lines, 4 airport areas
- 248 school/college areas, 57 hospital areas
- Place labels (city, towns, suburbs, neighbourhoods, villages) and named POIs
  (hospitals, schools, railway stations, bus stations, airport, landmarks)

Only data present in OpenStreetMap is rendered. No roads, buildings or features are invented.

## Import into RESQNET

1. Copy `coimbatore-osm-z10-16.mbtiles` to the phone (USB, Bluetooth, or `adb push` to
   `/sdcard/Download/`).
2. Open RESQNET → **Map** → **Offline maps** (or **Import map pack**).
3. Tap **Import a map pack file (.mbtiles)**.
4. Select `coimbatore-osm-z10-16.mbtiles`.
5. RESQNET validates the SQLite structure, metadata, bounds, zoom range, tile images, TMS rows
   and coverage, copies the file into the app's private `map_packs` folder, and registers it.
6. Open **Map**. In the Coimbatore area the map renders from the local file with no internet,
   mobile data or Wi-Fi. Outside the bounds the app shows its clean map-unavailable panel.

The app's import limit is 500 MB estimated / 25,000 tiles. This pack is 138 MB and 5,645 tiles,
so it is accepted. Keep about 300 MB free during import because the app copies the picked file
to a temporary `.part` file before swapping it in.

For automated emulator tests, stage the pack at `/data/local/tmp/coimbatore-osm-z10-16.mbtiles`
and run `./gradlew :app:connectedDevDebugAndroidTest --no-daemon`; the device test copies it into
the app map folder and runs the full import path. A direct push to
`/sdcard/Android/data/com.resqnet.dev/files/map_packs/` also works after the app has created that
folder.

For normal use, import through the app picker. Do not push the file into `map_packs` as a
replacement for the import step: the app's catalog must register the pack.

## Verification

`offline_maps/coimbatore-map-verification.json` is the result of:

```bash
python tools/coimbatore_map/verify_coimbatore_mbtiles.py \
  --mbtiles offline_maps/coimbatore-osm-z10-16.mbtiles \
  --report offline_maps/coimbatore-map-verification.json \
  --preview offline_maps/coimbatore-preview.png
```

Result: **PASS** — valid SQLite/MBTiles schema, complete tile coverage for all declared bounds
and zooms, all 5,645 tiles decode as 256×256 PNG images, TMS row range matches the bounds, and
representative locations (city centre, R.S. Puram, Peelamedu, Ukkadam lake, airport, Perur,
Thudiyalur, Madukkarai, Annur, Marudhamalai) have real non-blank tiles.

`offline_maps/coimbatore-preview.png` is a contact sheet of z16 tiles at the representative
locations. It is a preview only; the app never reads it.

## Licence

Map data © OpenStreetMap contributors, available under the Open Database License (ODbL) 1.0.
The attribution and licence are stored in the MBTiles metadata and shown in RESQNET's Offline
maps screen. Any public use or redistribution of this derived map must keep the attribution and
follow ODbL 1.0.

## Rebuild

See `tools/coimbatore_map/README.md` for the reproducible build process and configurable bounds.
