/**
 * Interview Arena — brand asset generator.
 *
 *   node scripts/generate-assets.mjs            # write the final asset set
 *   node scripts/generate-assets.mjs --review   # write the concept comparison sheet
 *
 * The project has no design tooling and no binary assets to copy, so everything is
 * rasterised here with a tiny PNG encoder (zlib + CRC32 from Node's standard library)
 * and a coverage-based scanline renderer (8x vertical supersampling, exact horizontal
 * spans) so shapes stay clean from 1024px down to 32px.
 *
 * The identity is a geometric monogram built on the letter A — Arena, Achievement,
 * ascent — drawn from flat-topped and pointed architectural forms rather than the old
 * neon ring + checkmark. Palette: midnight navy #080B18, electric violet #7857FF,
 * royal blue #3867FF, cyan #38DDF5, white #FFFFFF.
 */
import { deflateSync } from "node:zlib";
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const HERE = dirname(fileURLToPath(import.meta.url));
const OUT = resolve(HERE, "../assets/images");
const REVIEW = resolve(HERE, "../assets/brand");
// HERE is mobile/scripts, so one level up is mobile/ — the real Android project.
const ANDROID_RES = resolve(HERE, "../android/app/src/main/res");

/* --------------------------------- Palette -------------------------------- */

const COL = {
  navy: [8, 11, 24],       // #080B18 midnight navy
  violet: [120, 87, 255],  // #7857FF electric violet
  blue: [56, 103, 255],    // #3867FF royal blue
  cyan: [56, 221, 245],    // #38DDF5 cyan accent
  white: [255, 255, 255],
  slate: [26, 31, 48],     // review-sheet panel
};

const clamp = (v, a, b) => (v < a ? a : v > b ? b : v);
const lerp = (a, b, t) => a + (b - a) * t;
const mixc = (a, b, t) => [lerp(a[0], b[0], t), lerp(a[1], b[1], t), lerp(a[2], b[2], t)];

/* ------------------------------- PNG encoder ------------------------------ */

const CRC_TABLE = (() => {
  const table = new Int32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c;
  }
  return table;
})();

function crc32(buffer) {
  let c = 0xffffffff;
  for (const byte of buffer) c = CRC_TABLE[(c ^ byte) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const length = Buffer.alloc(4);
  length.writeUInt32BE(data.length, 0);
  const body = Buffer.concat([Buffer.from(type, "ascii"), data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(body), 0);
  return Buffer.concat([length, body, crc]);
}

/** Writes an 8-bit RGBA PNG. `pixels` is a Uint8Array of width * height * 4 bytes. */
function encodePng(width, height, pixels) {
  const raw = Buffer.alloc((width * 4 + 1) * height);
  for (let y = 0; y < height; y++) {
    const rowStart = y * (width * 4 + 1);
    raw[rowStart] = 0; // no filter
    Buffer.from(pixels.buffer, pixels.byteOffset + y * width * 4, width * 4).copy(raw, rowStart + 1);
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8;  // bit depth
  ihdr[9] = 6;  // colour type: RGBA
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", ihdr),
    chunk("IDAT", deflateSync(raw, { level: 9 })),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

/* -------------------------------- Raster ---------------------------------- */

/** Accumulate a fractional horizontal span into a scanline accumulator. */
function span(row, xa, xb, w) {
  const S = row.length;
  if (!(xb > xa) || xb <= 0 || xa >= S) return;
  if (xa < 0) xa = 0;
  if (xb > S) xb = S;
  const ia = Math.floor(xa);
  const ib = Math.floor(xb);
  if (ia === ib) { row[ia] += (xb - xa) * w; return; }
  row[ia] += (ia + 1 - xa) * w;
  for (let i = ia + 1; i < ib; i++) row[i] += w;
  if (ib < S) row[ib] += (xb - ib) * w;
}

class Raster {
  constructor(w, h) {
    this.w = w;
    this.h = h;
    this.cov = new Float32Array(w * h);
    this.px = new Uint8Array(w * h * 4);
  }

  /** Fill every pixel with an opaque colour. */
  fill(color) {
    for (let i = 0; i < this.w * this.h; i++) {
      this.px[i * 4] = color[0];
      this.px[i * 4 + 1] = color[1];
      this.px[i * 4 + 2] = color[2];
      this.px[i * 4 + 3] = 255;
    }
  }

  /** Antialiased even-odd fill of one or more polygons (coords in pixels). */
  poly(polys) {
    const W = this.w, H = this.h, cov = this.cov, SUB = 8;
    const edges = [];
    for (const poly of polys) {
      for (let i = 0; i < poly.length; i++) {
        const a = poly[i], b = poly[(i + 1) % poly.length];
        if (a[1] === b[1]) continue;
        edges.push([a[0], a[1], b[0], b[1]]);
      }
    }
    const row = new Float32Array(W);
    for (let y = 0; y < H; y++) {
      row.fill(0);
      for (let s = 0; s < SUB; s++) {
        const ys = y + (s + 0.5) / SUB;
        const xs = [];
        for (let e = 0; e < edges.length; e++) {
          const [x0, y0, x1, y1] = edges[e];
          if ((ys >= y0 && ys < y1) || (ys >= y1 && ys < y0)) {
            xs.push(x0 + ((ys - y0) / (y1 - y0)) * (x1 - x0));
          }
        }
        if (xs.length < 2) continue;
        xs.sort((p, q) => p - q);
        for (let i = 0; i + 1 < xs.length; i += 2) span(row, xs[i], xs[i + 1], 1 / SUB);
      }
      for (let x = 0; x < W; x++) { const v = row[x]; cov[y * W + x] = v > 1 ? 1 : v; }
    }
  }

  /** Antialiased round-capped stroke: union of discs sampled along the path. */
  stroke(points, t) {
    const cov = this.cov;
    cov.fill(0);
    const r = t / 2;
    const step = Math.max(0.75, r / 4);
    for (let i = 1; i < points.length; i++) {
      const [x0, y0] = points[i - 1];
      const [x1, y1] = points[i];
      const len = Math.hypot(x1 - x0, y1 - y0);
      const n = Math.max(1, Math.ceil(len / step));
      for (let k = 0; k <= n; k++) {
        const u = k / n;
        this._disc(x0 + (x1 - x0) * u, y0 + (y1 - y0) * u, r);
      }
    }
  }

  _disc(cx, cy, r) {
    const W = this.w, H = this.h, cov = this.cov;
    const x0 = Math.max(0, Math.floor(cx - r - 1)), x1 = Math.min(W - 1, Math.ceil(cx + r + 1));
    const y0 = Math.max(0, Math.floor(cy - r - 1)), y1 = Math.min(H - 1, Math.ceil(cy + r + 1));
    for (let y = y0; y <= y1; y++) {
      for (let x = x0; x <= x1; x++) {
        const d = Math.hypot(x + 0.5 - cx, y + 0.5 - cy);
        let c = r + 0.5 - d;
        if (c <= 0) continue;
        if (c > 1) c = 1;
        const i = y * W + x;
        if (c > cov[i]) cov[i] = c;
      }
    }
  }

  /** Composite the current coverage through `fn(x,y) -> [r,g,b]` (source-over). */
  paint(fn) {
    const W = this.w, H = this.h, cov = this.cov, px = this.px;
    for (let y = 0; y < H; y++) {
      for (let x = 0; x < W; x++) {
        const a = cov[y * W + x];
        if (a <= 0.004) continue;
        const c = fn(x, y);
        const i = (y * W + x) * 4;
        const da = px[i + 3] / 255;
        const inv = 1 - a;
        const oa = a + da * inv;
        px[i] = Math.round((c[0] * a + px[i] * da * inv) / oa);
        px[i + 1] = Math.round((c[1] * a + px[i + 1] * da * inv) / oa);
        px[i + 2] = Math.round((c[2] * a + px[i + 2] * da * inv) / oa);
        px[i + 3] = Math.round(oa * 255);
      }
    }
  }

  clone() {
    const r = new Raster(this.w, this.h);
    r.px.set(this.px);
    return r;
  }
}

/** Nearest-neighbour upscale (used only to make small renders legible in the review sheet). */
function upscale(src, k) {
  const r = new Raster(src.w * k, src.h * k);
  for (let y = 0; y < r.h; y++) {
    for (let x = 0; x < r.w; x++) {
      const si = ((y / k | 0) * src.w + (x / k | 0)) * 4;
      const di = (y * r.w + x) * 4;
      r.px[di] = src.px[si];
      r.px[di + 1] = src.px[si + 1];
      r.px[di + 2] = src.px[si + 2];
      r.px[di + 3] = src.px[si + 3];
    }
  }
  return r;
}

function blit(dst, src, ox, oy) {
  for (let y = 0; y < src.h; y++) {
    const dy = oy + y;
    if (dy < 0 || dy >= dst.h) continue;
    for (let x = 0; x < src.w; x++) {
      const dx = ox + x;
      if (dx < 0 || dx >= dst.w) continue;
      const si = (y * src.w + x) * 4;
      const di = (dy * dst.w + dx) * 4;
      const a = src.px[si + 3] / 255;
      if (a <= 0) continue;
      const da = dst.px[di + 3] / 255;
      const oa = a + da * (1 - a);
      dst.px[di] = Math.round((src.px[si] * a + dst.px[di] * da * (1 - a)) / oa);
      dst.px[di + 1] = Math.round((src.px[si + 1] * a + dst.px[di + 1] * da * (1 - a)) / oa);
      dst.px[di + 2] = Math.round((src.px[si + 2] * a + dst.px[di + 2] * da * (1 - a)) / oa);
      dst.px[di + 3] = Math.round(oa * 255);
    }
  }
}

function rect(dst, x, y, w, h, color) {
  for (let j = 0; j < h; j++) {
    const dy = y + j;
    if (dy < 0 || dy >= dst.h) continue;
    for (let i = 0; i < w; i++) {
      const dx = x + i;
      if (dx < 0 || dx >= dst.w) continue;
      const di = (dy * dst.w + dx) * 4;
      dst.px[di] = color[0];
      dst.px[di + 1] = color[1];
      dst.px[di + 2] = color[2];
      dst.px[di + 3] = 255;
    }
  }
}

/* ------------------------------ Concept shapes ---------------------------- */
/*
 * All concepts are authored in a 1000x1000 design box (y down), roughly filling
 * x 140..860 and y 150..850. Each returns a list of parts:
 *   { kind: "poly" | "stroke", pts, w?, role: "body" | "accent" }
 */

function arcPts(cx, cy, r, a0, a1, n) {
  const p = [];
  for (let i = 0; i <= n; i++) {
    const a = a0 + ((a1 - a0) * i) / n;
    p.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]);
  }
  return p;
}

/**
 * CONCEPT 1 — GATEWAY
 * Architectural, flat-truncated apex with an arched counter: a portal/arena entrance
 * held between two splayed piers, closed by a flush horizontal beam.
 */
function conceptGateway() {
  const body = [
    [430, 150],            // flat top, left
    [570, 150],            // flat top, right
    [860, 850],            // outer right foot
    [746.4, 850],          // inner right foot
    [560, 400],            // right spring of the arch
    ...arcPts(500, 400, 60, 0, -Math.PI, 30).slice(1), // arch over the top
    [440, 400],            // left spring of the arch
    [253.6, 850],          // inner left foot
    [140, 850],            // outer left foot
  ];
  const bar = [
    [243.6, 600], [756.4, 600], [793.7, 690], [206.3, 690],
  ];
  return [
    { kind: "poly", pts: body, role: "body" },
    { kind: "poly", pts: bar, role: "accent" },
  ];
}

/**
 * CONCEPT 2 — ASCENT
 * Sharp pointed apex, long splayed legs and a triangular counter (an inherent upward
 * arrow), with a beam that overshoots both legs so the silhouette reads as a level or
 * horizon — a mark of progress rather than a closed shape.
 */
function conceptAscent() {
  const body = [
    [500, 150],            // apex
    [860, 850],            // outer right foot
    [762.3, 850],          // inner right foot
    [500, 340],            // inner apex (counter)
    [237.7, 850],          // inner left foot
    [140, 850],            // outer left foot
  ];
  const bar = [
    [223.6, 600], [776.4, 600], [822.7, 690], [177.3, 690],
  ];
  return [
    { kind: "poly", pts: body, role: "body" },
    { kind: "poly", pts: bar, role: "accent" },
  ];
}

/**
 * CONCEPT 3 — VECTOR
 * A monoline A: three strokes of one constant weight with round caps and joins.
 * Precision, systems, technical confidence — the most obviously "software" of the three,
 * but the lightest mass at 32px.
 */
function conceptVector() {
  const T = 140;
  return [
    { kind: "stroke", pts: [[245, 800], [500, 215]], w: T, role: "body" },
    { kind: "stroke", pts: [[755, 800], [500, 215]], w: T, role: "body" },
    { kind: "stroke", pts: [[314.7, 640], [685.3, 640]], w: T, role: "accent" },
  ];
}

const CONCEPTS = [
  { id: "gateway", name: "GATEWAY", build: conceptGateway },
  { id: "ascent", name: "ASCENT", build: conceptAscent },
  { id: "vector", name: "VECTOR", build: conceptVector },
];

/* ------------------------------ Painting ---------------------------------- */

/** Diagonal two/three-stop gradient across a design-space box. */
function gradient(box, stops) {
  const x0 = box.minX, y0 = box.minY, dx = box.maxX - box.minX, dy = box.maxY - box.minY;
  const denom = dx * dx + dy * dy || 1;
  return (x, y) => {
    let t = clamp(((x - x0) * dx + (y - y0) * dy) / denom, 0, 1);
    let i = 0;
    while (i < stops.length - 2 && t > stops[i + 1][0]) i++;
    const [ta, ca] = stops[i];
    const [tb, cb] = stops[i + 1];
    const u = tb === ta ? 0 : (t - ta) / (tb - ta);
    return mixc(ca, cb, clamp(u, 0, 1));
  };
}

/* ------------------------------ Fitting ----------------------------------- */

/** Design-space extents of a part list, strokes included. */
function partsBounds(parts) {
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  for (const p of parts) {
    const pad = p.kind === "stroke" ? p.w / 2 : 0;
    for (const [x, y] of p.pts) {
      minX = Math.min(minX, x - pad); maxX = Math.max(maxX, x + pad);
      minY = Math.min(minY, y - pad); maxY = Math.max(maxY, y + pad);
    }
  }
  return { minX, minY, maxX, maxY };
}

/**
 * Map design coords into a canvas so that the mark's true extreme vertices sit exactly
 * `radius` px from the canvas centre — the guarantee that an Android circular mask can
 * never clip the symbol.
 */
function makeMapper(parts, w, h, radius) {
  const b = partsBounds(parts);
  const cx = (b.minX + b.maxX) / 2;
  const cy = (b.minY + b.maxY) / 2;
  let rDesign = 0;
  for (const p of parts) {
    const pad = p.kind === "stroke" ? p.w / 2 : 0;
    for (const [x, y] of p.pts) {
      rDesign = Math.max(rDesign, Math.hypot(x - cx + (x > cx ? pad : -pad), y - cy + (y > cy ? pad : -pad)));
    }
  }
  const k = radius / rDesign;
  const ox = w / 2 - cx * k;
  const oy = h / 2 - cy * k;
  return { map: (x, y) => [x * k + ox, y * k + oy], k, ox, oy, bounds: b };
}

/* --------------------------- Mark rendering -------------------------------- */

/**
 * Render one concept into `raster`.
 * opts: { radius, mode: "gradient" | "mono", accent: "cyan" | "body", bg: [r,g,b] | null }
 */
function renderMark(raster, parts, opts) {
  const { radius, mode = "gradient", accent = "cyan", bg = null, stops } = opts;
  if (bg) raster.fill(bg);
  else raster.px.fill(0);

  const { map, bounds } = makeMapper(parts, raster.w, raster.h, radius);
  // The gradient box must be in *canvas* pixels — paint() is called with canvas coords.
  const c0 = map(bounds.minX, bounds.minY);
  const c1 = map(bounds.maxX, bounds.maxY);
  const box = { minX: c0[0], minY: c0[1], maxX: c1[0], maxY: c1[1] };

  const bodyPaint = mode === "mono"
    ? () => COL.white
    : gradient(box, stops || [[0, COL.violet], [1, COL.blue]]);
  const accentPaint = mode === "mono" || accent === "body"
    ? bodyPaint
    : () => (accent === "blue" ? COL.blue : COL.cyan);

  for (const part of parts) {
    const paint = part.role === "accent" ? accentPaint : bodyPaint;
    const pts = part.pts.map(([x, y]) => map(x, y));
    if (part.kind === "stroke") raster.stroke(pts, part.w * (map(1, 0)[0] - map(0, 0)[0]));
    else raster.poly([pts]);
    raster.paint(paint);
  }
}

/* -------------------------------- Wordmark -------------------------------- */
/*
 * "Interview Arena" set in a geometric monoline built from the same primitives as the
 * symbol: constant stroke weight, circular bowls, flat terminals. Glyph coordinates are
 * cap-height 100 units, y down, baseline at y = 100, x-height top at y = 46.
 */

const arcPtsU = (cx, cy, r, a0, a1, n) => {
  const p = [];
  for (let i = 0; i <= n; i++) {
    const t = ((a0 + ((a1 - a0) * i) / n) * Math.PI) / 180;
    p.push([cx + r * Math.cos(t), cy - r * Math.sin(t)]);
  }
  return p;
};

const GLYPHS = {
  _sw: 11,
  " ": { adv: 28, s: [] },
  I: { adv: 30, s: [[[15, 0], [15, 100]]] },
  A: { adv: 90, s: [[[3, 100], [43, 0], [83, 100]], [[16.6, 66], [69.4, 66]]] },
  n: { adv: 64, s: [[[0, 100], [0, 72], ...arcPtsU(26, 72, 26, 180, 0, 22), [52, 72], [52, 100]]] },
  t: { adv: 50, s: [[[23, 12], [23, 100]], [[2, 46], [44, 46]]] },
  e: { adv: 66, s: [[[6, 73], [60, 73]], arcPtsU(33, 73, 27, 0, 330, 44)] },
  r: { adv: 48, s: [[[0, 100], [0, 46]], arcPtsU(22, 68, 22, 180, 45, 14)] },
  v: { adv: 74, s: [[[0, 46], [34, 100], [68, 46]]] },
  i: { adv: 30, s: [[[15, 46], [15, 100]], [[15, 26], [15, 26.01]]] },
  w: { adv: 74, s: [[[0, 46], [17, 100], [34, 60], [51, 100], [68, 46]]] },
  a: { adv: 66, s: [arcPtsU(27, 73, 27, 0, 360, 46), [[54, 46], [54, 100]]] },
};

const WORDMARK_TEXT = "Interview Arena";
const WORDMARK_LS = 18; // tracking, cap-100 units

function wordmarkWidth(scale) {
  let w = 0;
  const chars = [...WORDMARK_TEXT];
  chars.forEach((ch, i) => {
    const g = GLYPHS[ch];
    if (!g) return;
    w += g.adv * scale;
    if (i < chars.length - 1) w += WORDMARK_LS * scale;
  });
  return w;
}

/**
 * Horizontal lockup: symbol + wordmark, on transparent.
 * `textColor` picks the lettering; the symbol keeps the full-colour treatment.
 */
function buildWordmark({ capPx = 120, markH = 210, textColor = COL.white, pad = 48, gap = 70 } = {}) {
  const scale = capPx / 100;
  const sw = GLYPHS._sw * scale;
  const textW = wordmarkWidth(scale);

  // Symbol raster sized so its true height is exactly `markH`.
  const k = markH / 700;                       // design box is 720 x 700
  const mW = Math.ceil(720 * k);
  const mH = Math.ceil(700 * k);
  const markRaster = new Raster(mW, mH);
  renderMark(markRaster, PARTS, { radius: 502 * k, mode: "gradient", accent: "cyan" });

  const W = Math.ceil(pad + mW + gap + textW + pad);
  const H = Math.ceil(pad * 2 + mH);
  const canvas = new Raster(W, H);
  canvas.px.fill(0);

  blit(canvas, markRaster, Math.round(pad), Math.round(pad));

  const capTop = pad + (mH - capPx) / 2;
  const textPaint = () => textColor;
  let x = pad + mW + gap;
  for (const ch of [...WORDMARK_TEXT]) {
    const g = GLYPHS[ch];
    if (!g) continue;
    for (const stroke of g.s) {
      const pts = stroke.map(([gx, gy]) => [x + gx * scale, capTop + gy * scale]);
      canvas.stroke(pts, sw);
      canvas.paint(textPaint);
    }
    x += g.adv * scale + WORDMARK_LS * scale;
  }

  return { canvas, W, H };
}

/* --------------------------- Writing helpers ------------------------------- */

function write(dir, name, buffer) {
  mkdirSync(dir, { recursive: true });
  writeFileSync(resolve(dir, name), buffer);
  console.log(`  ✓ ${name} (${(buffer.length / 1024).toFixed(1)} kB)`);
}

/* ------------------------------ Review sheet ------------------------------- */

function buildReviewSheet() {
  const TILE = 460;
  const GAP = 22;
  const COLS = [TILE, TILE, 300, 300, 300]; // 512 colour, 512 mono, 96, 48, 32 (upscaled)
  const rowH = TILE;
  const W = COLS.reduce((a, b) => a + b, 0) + GAP * (COLS.length + 1);
  const H = rowH * CONCEPTS.length + GAP * (CONCEPTS.length + 1);

  const sheet = new Raster(W, H);
  sheet.fill([18, 21, 33]);

  CONCEPTS.forEach((c, row) => {
    const parts = c.build();
    const y = GAP + row * (rowH + GAP);
    let x = GAP;

    const colour = new Raster(TILE, TILE);
    renderMark(colour, parts, { radius: TILE * 0.30, mode: "gradient", accent: "cyan", bg: COL.navy });
    blit(sheet, colour, x, y); x += TILE + GAP;

    const mono = new Raster(TILE, TILE);
    renderMark(mono, parts, { radius: TILE * 0.30, mode: "mono", bg: COL.slate });
    blit(sheet, mono, x, y); x += TILE + GAP;

    for (const [size, scale] of [[96, 3], [48, 6], [32, 9]]) {
      const small = new Raster(size, size);
      renderMark(small, parts, { radius: size * 0.30, mode: "gradient", accent: "cyan", bg: COL.navy });
      const big = upscale(small, scale);
      const dy = y + Math.floor((TILE - big.h) / 2);
      blit(sheet, big, x, dy);
      x += 300 + GAP;
    }
  });

  return sheet;
}

/* ---------------------------- Final asset set ------------------------------ */

/** The selected concept — ASCENT won on silhouette, memorability and 32px legibility. */
const FINAL = CONCEPTS.find((c) => c.id === "ascent");
const PARTS = FINAL.build();

const DARK_BG = COL.navy;
const LIGHT_BG = COL.white;

/** Square tile: navy (or given) background + mark centred at `rf` of the canvas width. */
function tile(size, rf, opts = {}) {
  const r = new Raster(size, size);
  renderMark(r, PARTS, { radius: size * rf, ...opts });
  return encodePng(size, size, r.px);
}

/** Transparent canvas carrying only the mark. */
function markOnly(w, h, rf, opts = {}) {
  const r = new Raster(w, h);
  renderMark(r, PARTS, { radius: Math.min(w, h) * rf, ...opts });
  return encodePng(w, h, r.px);
}

function emitCore() {
  console.log(`Selected concept: ${FINAL.name}`);
  console.log("\nBrand assets → assets/images/");

  // 1. Primary app icon — square 1024, full bleed, generous mask margin.
  write(OUT, "icon.png", tile(1024, 0.36, { mode: "gradient", accent: "cyan", bg: DARK_BG }));

  // 2. Simplified icons — larger mark, less detail for 48 / 96 px.
  write(OUT, "icon-48.png", tile(48, 0.42, { mode: "gradient", accent: "cyan", bg: DARK_BG }));
  write(OUT, "icon-96.png", tile(96, 0.42, { mode: "gradient", accent: "cyan", bg: DARK_BG }));

  // 3. Monochrome — white symbol, transparent, for themed/tinted surfaces.
  write(OUT, "logo-monochrome.png", markOnly(1024, 1024, 0.44, { mode: "mono" }));

  // 4 / 5. Light- and dark-background lockups.
  write(OUT, "logo-light.png", tile(1024, 0.40, { mode: "gradient", accent: "cyan", bg: LIGHT_BG }));
  write(OUT, "logo-dark.png", tile(1024, 0.40, { mode: "gradient", accent: "cyan", bg: DARK_BG }));

  // 7. Android adaptive icon layers.
  write(OUT, "adaptive-icon-foreground.png", markOnly(1024, 1024, 0.30, { mode: "gradient", accent: "cyan" }));
  {
    const bg = new Raster(1024, 1024);
    bg.fill(DARK_BG);
    write(OUT, "adaptive-icon-background.png", encodePng(1024, 1024, bg.px));
  }

  // Splash mark (transparent, sits on the configured background colour).
  write(OUT, "splash-icon.png", markOnly(512, 512, 0.34, { mode: "gradient", accent: "cyan" }));

  // Transparent full-colour mark for use on the app's own navy surfaces (login, signup, settings).
  write(OUT, "logo-mark.png", markOnly(512, 512, 0.46, { mode: "gradient", accent: "cyan" }));

  // Browser favicon.
  write(OUT, "favicon.png", tile(96, 0.42, { mode: "gradient", accent: "cyan", bg: DARK_BG }));

  // 8. Google Auth Platform logo (square, white field so it reads in the Cloud console).
  write(OUT, "google-auth-logo.png", tile(512, 0.44, { mode: "gradient", accent: "cyan", bg: LIGHT_BG }));

  // 9. Google Play Store icon (512, full bleed, mask-safe).
  write(OUT, "play-store-icon.png", tile(512, 0.38, { mode: "gradient", accent: "cyan", bg: DARK_BG }));

  // 6. Horizontal wordmark "Interview Arena" — transparent, on dark and on light.
  {
    const onDark = buildWordmark({ textColor: COL.white });
    write(OUT, "wordmark-on-dark.png", encodePng(onDark.W, onDark.H, onDark.canvas.px));
    const onLight = buildWordmark({ textColor: COL.navy });
    write(OUT, "wordmark-on-light.png", encodePng(onLight.W, onLight.H, onLight.canvas.px));
  }
}

/* --------------------------- Android res tree ------------------------------ */

const DENSITIES = [
  { dir: "mdpi", launcher: 48, foreground: 108, splash: 288 },
  { dir: "hdpi", launcher: 72, foreground: 162, splash: 432 },
  { dir: "xhdpi", launcher: 96, foreground: 216, splash: 576 },
  { dir: "xxhdpi", launcher: 144, foreground: 324, splash: 864 },
  { dir: "xxxhdpi", launcher: 192, foreground: 432, splash: 1152 },
];

function emitAndroidRes() {
  console.log("\nAndroid resources → android/app/src/main/res/");

  for (const d of DENSITIES) {
    const dir = resolve(ANDROID_RES, `mipmap-${d.dir}`);
    mkdirSync(dir, { recursive: true });

    // Legacy launcher tiles: navy field + mark, kept inside Android's maskable zone.
    const launcher = tile(d.launcher, 0.36, { mode: "gradient", accent: "cyan", bg: DARK_BG });
    writeFileSync(resolve(dir, "ic_launcher.png"), launcher);
    writeFileSync(resolve(dir, "ic_launcher_round.png"), launcher);
    console.log(`    mipmap-${d.dir}: ic_launcher + ic_launcher_round`);

    // Adaptive foreground: transparent, mark inside the 66dp safe zone (0.30 of canvas).
    writeFileSync(
      resolve(dir, "ic_launcher_foreground.png"),
      markOnly(d.foreground, d.foreground, 0.30, { mode: "gradient", accent: "cyan" }),
    );
    console.log(`    mipmap-${d.dir}: ic_launcher_foreground`);

    // Drop stale Expo-generated .webp so aapt2 never sees duplicate ic_launcher entries.
    for (const base of ["ic_launcher", "ic_launcher_round", "ic_launcher_foreground"]) {
      rmSync(resolve(dir, `${base}.webp`), { force: true });
    }
  }

  for (const d of DENSITIES) {
    const dir = resolve(ANDROID_RES, `drawable-${d.dir}`);
    mkdirSync(dir, { recursive: true });
    writeFileSync(
      resolve(dir, "splashscreen_logo.png"),
      markOnly(d.splash, d.splash, 0.34, { mode: "gradient", accent: "cyan" }),
    );
    console.log(`    drawable-${d.dir}: splashscreen_logo`);
  }
}

/* --------------------------------- Main ------------------------------------ */

const review = process.argv.includes("--review");

if (review) {
  console.log("Generating concept review sheet…");
  const sheet = buildReviewSheet();
  write(REVIEW, "concept-review.png", encodePng(sheet.w, sheet.h, sheet.px));
  console.log("Done.");
} else {
  console.log("Generating Interview Arena assets…");
  emitCore();
  emitAndroidRes();
  console.log("\nDone.");
}
