#!/usr/bin/env node
/**
 * Offline Cinderwatch -> High-Craft Textured PBR + Normal-Mapped Native PICO Spatial 3D GLB Extractor (v3.0).
 *
 * Executes Cinderwatch's real procedural Three.js builders (buildBoard, blueprint, KIT rigs)
 * in Node.js with zero external npm dependencies, and upgrades every exported glTF 2.0 (.glb) asset with:
 *   1. Real per-layer 128x128 tileable procedural Albedo PNGs (LINEAR_MIPMAP_LINEAR + REPEAT)
 *      derived directly from Cinderwatch's 11 detail layers (masonry, cobble, wood, slate, rock,
 *      metal rivets, dirt, cloth, bone, thatch, plus rippling water).
 *   2. Real 128x128 Tangent-Space Normal Maps (Sobel height-to-normal + vertex TANGENT VEC4)
 *      so directional light & shadows sculpt every brick, cobble, plank, roof tile, and water ripple per pixel!
 *   3. Smooth per-vertex COLOR_0 (interpolated vertex colors + biome cover gradients + crevice AO +
 *      vibrant fantasy tabletop color grading — zero flat per-triangle pixelated blocks!).
 *   4. Angle-weighted 42-degree crease normal smoothing: organic hills, rocks, curved towers, cannons,
 *      and units look silky smooth while 90-degree castle battlements and beams stay crisp.
 *   5. Per-material PBR metallic/roughness/emissive separation (gleaming metal cannons/rings,
 *      glossy reflective water/ice, luminous emissive windows/crystals/lava) at ~8 draw calls (90 FPS locked!).
 */
import fs from 'fs';
import path from 'path';
import vm from 'vm';
import zlib from 'zlib';
import { fileURLToPath } from 'url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.dirname(__dirname);
const REF = path.join(ROOT, 'reference-cinderwatch');
const OUT = path.join(ROOT, 'app', 'src', 'main', 'assets', 'cinderwatch3d');

// ---------------------------------------------------------------------------
// 1. Minimal pure-Node PNG encoder (RGB 8-bit, zero external dependencies)
// ---------------------------------------------------------------------------
const CRC_TABLE = new Uint32Array(256);
for (let n = 0; n < 256; n++) {
  let c = n;
  for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
  CRC_TABLE[n] = c >>> 0;
}
function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}
function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const t = Buffer.from(type, 'ascii');
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(Buffer.concat([t, data])), 0);
  return Buffer.concat([len, t, data, crc]);
}
function encodePngRGB(width, height, rgbBytes) {
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 2; // RGB
  const stride = width * 3;
  const raw = Buffer.alloc((stride + 1) * height);
  for (let y = 0; y < height; y++) {
    raw[y * (stride + 1)] = 0;
    rgbBytes.copy(raw, y * (stride + 1) + 1, y * stride, (y + 1) * stride);
  }
  const idat = zlib.deflateSync(raw, { level: 6 });
  return Buffer.concat([sig, pngChunk('IHDR', ihdr), pngChunk('IDAT', idat), pngChunk('IEND', Buffer.alloc(0))]);
}

function clamp(v, lo, hi) { return v < lo ? lo : (v > hi ? hi : v); }
function smoothstep(e0, e1, x) {
  const t = clamp((x - e0) / (e1 - e0), 0, 1);
  return t * t * (3 - 2 * t);
}

// ---------------------------------------------------------------------------
// 2. Smooth 128x128 Procedural PBR Albedo + Tangent-Space Normal Map Bank
// ---------------------------------------------------------------------------
// Layer indices matching Cinderwatch src/10-gfx.js:
// 0:DIRT, 1:ROCK, 2:MASON, 3:WOOD, 4:COBBLE, 5:METAL, 6:SLATE, 7:CLOTH, 8:PLAIN, 9:BONE, 10:THATCH
const LAYER_SPECS = [
  { key: 'dirt',   metallic: 0.02, roughness: 0.84, bumpScale: 1.45, colorLift: 1.08, sat: 1.16 },
  { key: 'rock',   metallic: 0.05, roughness: 0.72, bumpScale: 2.35, colorLift: 1.10, sat: 1.12 },
  { key: 'mason',  metallic: 0.06, roughness: 0.66, bumpScale: 2.65, colorLift: 1.12, sat: 1.10 },
  { key: 'wood',   metallic: 0.03, roughness: 0.70, bumpScale: 2.15, colorLift: 1.12, sat: 1.18 },
  { key: 'cobble', metallic: 0.08, roughness: 0.56, bumpScale: 2.85, colorLift: 1.14, sat: 1.12 },
  { key: 'metal',  metallic: 0.78, roughness: 0.28, bumpScale: 1.90, colorLift: 1.16, sat: 1.15 },
  { key: 'slate',  metallic: 0.12, roughness: 0.48, bumpScale: 2.40, colorLift: 1.14, sat: 1.16 },
  { key: 'cloth',  metallic: 0.02, roughness: 0.82, bumpScale: 1.35, colorLift: 1.12, sat: 1.22 },
  { key: 'plain',  metallic: 0.05, roughness: 0.74, bumpScale: 0.90, colorLift: 1.12, sat: 1.18 },
  { key: 'bone',   metallic: 0.06, roughness: 0.58, bumpScale: 1.65, colorLift: 1.12, sat: 1.08 },
  { key: 'thatch', metallic: 0.02, roughness: 0.84, bumpScale: 2.00, colorLift: 1.12, sat: 1.18 },
];

function buildTextureBank(EX) {
  const tex = EX.makeDetailTextures();
  const src = tex.albedo.image.data; // 64*64*4*11
  const SN = 64;
  const DN = 128; // Smooth bilinear-upsampled 128x128 tileable textures eliminate pixelation!
  const bank = new Map();

  function sampleSrcBilinear(layer, u, v) {
    const fx = (((u % 1) + 1) % 1) * SN - 0.5;
    const fy = (((v % 1) + 1) % 1) * SN - 0.5;
    const x0 = ((Math.floor(fx) % SN) + SN) % SN;
    const y0 = ((Math.floor(fy) % SN) + SN) % SN;
    const x1 = (x0 + 1) % SN;
    const y1 = (y0 + 1) % SN;
    const tx = fx - Math.floor(fx);
    const ty = fy - Math.floor(fy);
    const read = (x, y) => {
      const o = ((layer * SN + y) * SN + x) * 4;
      return [src[o], src[o + 1], src[o + 2], src[o + 3]];
    };
    const c00 = read(x0, y0), c10 = read(x1, y0), c01 = read(x0, y1), c11 = read(x1, y1);
    const out = [0, 0, 0, 0];
    for (let k = 0; k < 4; k++) {
      const a = c00[k] + (c10[k] - c00[k]) * tx;
      const b = c01[k] + (c11[k] - c01[k]) * tx;
      out[k] = a + (b - a) * ty;
    }
    return out;
  }

  for (let layer = 0; layer < LAYER_SPECS.length; layer++) {
    const spec = LAYER_SPECS[layer];
    const alb = Buffer.alloc(DN * DN * 3);
    const hgt = new Float32Array(DN * DN);

    for (let y = 0; y < DN; y++) {
      for (let x = 0; x < DN; x++) {
        const u = (x + 0.5) / DN;
        const v = (y + 0.5) / DN;
        const s = sampleSrcBilinear(layer, u, v);
        // Original encoding puts neutral 1.0 at byte 127.5; remap cleanly around 0.86 neutral so
        // multiplying with vertex COLOR_0 keeps lush contrast without clipping or going dark!
        const mr = clamp((s[0] / 127.5) * 0.86, 0.25, 1.0);
        const mg = clamp((s[1] / 127.5) * 0.86, 0.25, 1.0);
        const mb = clamp((s[2] / 127.5) * 0.86, 0.25, 1.0);
        // Subtle fine tactile micro-variation at 128px scale (zero blocky 64px pixels)
        const fine = (cwNoise2(x * 0.45 + layer * 13, y * 0.45 + layer * 7) - 0.5) * 0.05;
        const o = (y * DN + x) * 3;
        alb[o]     = clamp(Math.round(Math.pow(clamp(mr + fine, 0.05, 1), 1 / 2.2) * 255), 0, 255);
        alb[o + 1] = clamp(Math.round(Math.pow(clamp(mg + fine, 0.05, 1), 1 / 2.2) * 255), 0, 255);
        alb[o + 2] = clamp(Math.round(Math.pow(clamp(mb + fine, 0.05, 1), 1 / 2.2) * 255), 0, 255);
        hgt[y * DN + x] = (s[3] / 255) + fine * 0.5;
      }
    }

    // Sobel tangent-space normal map from tileable heightfield
    const nrm = Buffer.alloc(DN * DN * 3);
    const H = (x, y) => hgt[(((y % DN) + DN) % DN) * DN + (((x % DN) + DN) % DN)];
    for (let y = 0; y < DN; y++) {
      for (let x = 0; x < DN; x++) {
        const tl = H(x - 1, y - 1), tc = H(x, y - 1), tr = H(x + 1, y - 1);
        const ml = H(x - 1, y),                       mr = H(x + 1, y);
        const bl = H(x - 1, y + 1), bc = H(x, y + 1), br = H(x + 1, y + 1);
        const dx = (tr + 2 * mr + br) - (tl + 2 * ml + bl);
        const dy = (bl + 2 * bc + br) - (tl + 2 * tc + tr);
        let nx = -dx * spec.bumpScale;
        let ny = -dy * spec.bumpScale;
        let nz = 1.0;
        const len = Math.hypot(nx, ny, nz) || 1;
        nx /= len; ny /= len; nz /= len;
        const o = (y * DN + x) * 3;
        nrm[o]     = clamp(Math.round((nx * 0.5 + 0.5) * 255), 0, 255);
        nrm[o + 1] = clamp(Math.round((ny * 0.5 + 0.5) * 255), 0, 255);
        nrm[o + 2] = clamp(Math.round((nz * 0.5 + 0.5) * 255), 0, 255);
      }
    }

    bank.set(spec.key, {
      albedoPng: encodePngRGB(DN, DN, alb),
      normalPng: encodePngRGB(DN, DN, nrm),
      spec,
    });
  }

  // Dedicated high-gloss Rippling Water / Ice Albedo + Normal Map
  {
    const alb = Buffer.alloc(DN * DN * 3);
    const hgt = new Float32Array(DN * DN);
    for (let y = 0; y < DN; y++) {
      for (let x = 0; x < DN; x++) {
        const u = x / DN, v = y / DN;
        // Seamless periodic multi-wave ripple heightfield
        const w1 = Math.sin((u * 3 + v * 1) * Math.PI * 2) * 0.32;
        const w2 = Math.sin((u * 2 - v * 4) * Math.PI * 2 + 1.1) * 0.25;
        const w3 = Math.cos((u * 6 + v * 5) * Math.PI * 2 + 2.3) * 0.14;
        const w4 = Math.sin((u * 9 - v * 7) * Math.PI * 2 + 0.7) * 0.08;
        const h = 0.5 + (w1 + w2 + w3 + w4) * 0.5;
        hgt[y * DN + x] = h;
        const caustic = 0.84 + 0.16 * smoothstep(0.56, 0.85, h);
        const o = (y * DN + x) * 3;
        alb[o]     = clamp(Math.round(caustic * 238), 0, 255);
        alb[o + 1] = clamp(Math.round(caustic * 248), 0, 255);
        alb[o + 2] = clamp(Math.round(caustic * 255), 0, 255);
      }
    }
    const nrm = Buffer.alloc(DN * DN * 3);
    const H = (x, y) => hgt[(((y % DN) + DN) % DN) * DN + (((x % DN) + DN) % DN)];
    for (let y = 0; y < DN; y++) {
      for (let x = 0; x < DN; x++) {
        const dx = (H(x + 1, y) - H(x - 1, y)) * 2.2;
        const dy = (H(x, y + 1) - H(x, y - 1)) * 2.2;
        let nx = -dx, ny = -dy, nz = 1.0;
        const len = Math.hypot(nx, ny, nz) || 1;
        nx /= len; ny /= len; nz /= len;
        const o = (y * DN + x) * 3;
        nrm[o]     = clamp(Math.round((nx * 0.5 + 0.5) * 255), 0, 255);
        nrm[o + 1] = clamp(Math.round((ny * 0.5 + 0.5) * 255), 0, 255);
        nrm[o + 2] = clamp(Math.round((nz * 0.5 + 0.5) * 255), 0, 255);
      }
    }
    bank.set('water', {
      albedoPng: encodePngRGB(DN, DN, alb),
      normalPng: encodePngRGB(DN, DN, nrm),
      spec: { key: 'water', metallic: 0.30, roughness: 0.09, doubleSided: true },
    });
  }

  // Dedicated Luminous Emissive Texture (soft radiant glow noise for lava, crystals, windows, coals)
  {
    const alb = Buffer.alloc(64 * 64 * 3);
    for (let y = 0; y < 64; y++) {
      for (let x = 0; x < 64; x++) {
        const n = 0.88 + 0.12 * Math.sin(x * Math.PI * 2 / 16) * Math.cos(y * Math.PI * 2 / 16);
        const b = clamp(Math.round(n * 255), 0, 255);
        const o = (y * 64 + x) * 3;
        alb[o] = b; alb[o + 1] = b; alb[o + 2] = b;
      }
    }
    bank.set('emissive', {
      albedoPng: encodePngRGB(64, 64, alb),
      normalPng: null,
      spec: { key: 'emissive', metallic: 0.0, roughness: 0.25, emissive: true, emissiveFactor: [1.6, 1.35, 1.05], doubleSided: true },
    });
  }

  return bank;
}

// ---------------------------------------------------------------------------
// 3. Textured + Normal-Mapped + Smooth-Normal Indexed glTF 2.0 Builder
// ---------------------------------------------------------------------------
class RichMeshBucket {
  constructor(texKey, matSpec) {
    this.texKey = texKey;
    this.matSpec = matSpec;
    this.pos = [];  // flat tri-list [x,y,z, ...]
    this.nrm = [];  // flat tri-list [nx,ny,nz, ...]
    this.uv  = [];  // flat tri-list [u,v, ...]
    this.col = [];  // flat tri-list [r,g,b, ...] linear float
  }
  addTri(p0, p1, p2, n0, n1, n2, uv0, uv1, uv2, c0, c1, c2) {
    this.pos.push(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], p2[0], p2[1], p2[2]);
    this.nrm.push(n0[0], n0[1], n0[2], n1[0], n1[1], n1[2], n2[0], n2[1], n2[2]);
    this.uv.push(uv0[0], uv0[1], uv1[0], uv1[1], uv2[0], uv2[1]);
    this.col.push(c0[0], c0[1], c0[2], c1[0], c1[1], c1[2], c2[0], c2[1], c2[2]);
  }
  get triCount() { return this.uv.length / 6; }

  /**
   * Angle-weighted crease normal smoothing (default 42 deg):
   * Smooths rounded terrain, boulders, tree foliage, cylindrical towers, cannons, and organic units
   * while preserving razor-sharp 90-degree castle battlements and beams!
   */
  smoothNormals(creaseDeg = 42) {
    const vCount = this.uv.length / 2;
    if (vCount === 0) return;
    const cosThresh = Math.cos((creaseDeg * Math.PI) / 180);
    const groups = new Map();
    for (let i = 0; i < vCount; i++) {
      const k = `${Math.round(this.pos[i * 3] * 180)}_${Math.round(this.pos[i * 3 + 1] * 180)}_${Math.round(this.pos[i * 3 + 2] * 180)}`;
      let arr = groups.get(k);
      if (!arr) { arr = []; groups.set(k, arr); }
      arr.push(i);
    }
    const out = new Float32Array(this.nrm.length);
    for (const arr of groups.values()) {
      if (arr.length === 1) {
        const i = arr[0];
        out[i * 3] = this.nrm[i * 3];
        out[i * 3 + 1] = this.nrm[i * 3 + 1];
        out[i * 3 + 2] = this.nrm[i * 3 + 2];
        continue;
      }
      for (let a = 0; a < arr.length; a++) {
        const ia = arr[a];
        const nax = this.nrm[ia * 3], nay = this.nrm[ia * 3 + 1], naz = this.nrm[ia * 3 + 2];
        let sx = nax, sy = nay, sz = naz;
        for (let b = 0; b < arr.length; b++) {
          if (a === b) continue;
          const ib = arr[b];
          const nbx = this.nrm[ib * 3], nby = this.nrm[ib * 3 + 1], nbz = this.nrm[ib * 3 + 2];
          if (nax * nbx + nay * nby + naz * nbz >= cosThresh) {
            sx += nbx; sy += nby; sz += nbz;
          }
        }
        const l = Math.hypot(sx, sy, sz) || 1;
        out[ia * 3] = sx / l;
        out[ia * 3 + 1] = sy / l;
        out[ia * 3 + 2] = sz / l;
      }
    }
    this.nrm = out;
  }
}

function writeRichGlb(outPath, buckets, texBank) {
  const active = buckets.filter(b => b.triCount > 0);
  if (!active.length) throw new Error('No triangles to write for ' + outPath);

  const binParts = [];
  let binOffset = 0;
  const bufferViews = [];
  const accessors = [];
  const images = [];
  const textures = [];
  const materials = [];
  const primitives = [];

  function pushBuffer(buf, target) {
    const pad = (4 - (buf.length % 4)) % 4;
    const padded = pad ? Buffer.concat([buf, Buffer.alloc(pad)]) : buf;
    const viewIndex = bufferViews.length;
    const bv = { buffer: 0, byteOffset: binOffset, byteLength: buf.length };
    if (target) bv.target = target;
    bufferViews.push(bv);
    binParts.push(padded);
    binOffset += padded.length;
    return viewIndex;
  }

  // Deduplicate textures per GLB
  const texIndexCache = new Map();
  function ensureTexture(cacheKey, pngBuf) {
    let idx = texIndexCache.get(cacheKey);
    if (idx !== undefined) return idx;
    const iv = pushBuffer(pngBuf, 0);
    const imgIdx = images.length;
    images.push({ bufferView: iv, mimeType: 'image/png' });
    idx = textures.length;
    textures.push({ sampler: 0, source: imgIdx });
    texIndexCache.set(cacheKey, idx);
    return idx;
  }

  for (const b of active) {
    // Smooth organic normals while keeping 90-deg edges crisp!
    b.smoothNormals(42);

    const entry = texBank.get(b.texKey);
    const hasNormalMap = !!entry.normalPng;
    const rawCount = b.uv.length / 2;

    // Precompute per-triangle tangent vectors for valid normal-mapping TBN frame
    const triTan = hasNormalMap ? new Float32Array(rawCount * 4) : null;
    if (hasNormalMap) {
      for (let t = 0; t < rawCount; t += 3) {
        const i0 = t, i1 = t + 1, i2 = t + 2;
        const x0 = b.pos[i0 * 3], y0 = b.pos[i0 * 3 + 1], z0 = b.pos[i0 * 3 + 2];
        const x1 = b.pos[i1 * 3], y1 = b.pos[i1 * 3 + 1], z1 = b.pos[i1 * 3 + 2];
        const x2 = b.pos[i2 * 3], y2 = b.pos[i2 * 3 + 1], z2 = b.pos[i2 * 3 + 2];
        const u0 = b.uv[i0 * 2], v0 = b.uv[i0 * 2 + 1];
        const u1 = b.uv[i1 * 2], v1 = b.uv[i1 * 2 + 1];
        const u2 = b.uv[i2 * 2], v2 = b.uv[i2 * 2 + 1];

        const dx1 = x1 - x0, dy1 = y1 - y0, dz1 = z1 - z0;
        const dx2 = x2 - x0, dy2 = y2 - y0, dz2 = z2 - z0;
        const du1 = u1 - u0, dv1 = v1 - v0;
        const du2 = u2 - u0, dv2 = v2 - v0;
        const det = du1 * dv2 - du2 * dv1;

        let tx, ty, tz, sign = 1.0;
        if (Math.abs(det) > 1e-6) {
          const r = 1.0 / det;
          tx = (dv2 * dx1 - dv1 * dx2) * r;
          ty = (dv2 * dy1 - dv1 * dy2) * r;
          tz = (dv2 * dz1 - dv1 * dz2) * r;
          const bx = (du1 * dx2 - du2 * dx1) * r;
          const by = (du1 * dy2 - du2 * dy1) * r;
          const bz = (du1 * dz2 - du2 * dz1) * r;
          const nx = b.nrm[i0 * 3], ny = b.nrm[i0 * 3 + 1], nz = b.nrm[i0 * 3 + 2];
          // Handedness check: dot(cross(N, T), B)
          const cx = ny * tz - nz * ty, cy = nz * tx - nx * tz, cz = nx * ty - ny * tx;
          sign = (cx * bx + cy * by + cz * bz) < 0 ? -1.0 : 1.0;
        } else {
          // Orthogonal fallback tangent when UVs are degenerate
          const nx = b.nrm[i0 * 3], ny = b.nrm[i0 * 3 + 1], nz = b.nrm[i0 * 3 + 2];
          if (Math.abs(ny) < 0.9) { tx = -nz; ty = 0; tz = nx; }
          else { tx = 1; ty = 0; tz = 0; }
        }
        for (let k = 0; k < 3; k++) {
          const vi = t + k;
          const nx = b.nrm[vi * 3], ny = b.nrm[vi * 3 + 1], nz = b.nrm[vi * 3 + 2];
          // Gram-Schmidt orthogonalize T against vertex smooth normal N
          const dotNT = nx * tx + ny * ty + nz * tz;
          let ox = tx - nx * dotNT;
          let oy = ty - ny * dotNT;
          let oz = tz - nz * dotNT;
          const ol = Math.hypot(ox, oy, oz);
          if (ol > 1e-5) { ox /= ol; oy /= ol; oz /= ol; }
          else {
            if (Math.abs(ny) < 0.9) { const l2 = Math.hypot(nz, nx) || 1; ox = -nz / l2; oy = 0; oz = nx / l2; }
            else { ox = 1; oy = 0; oz = 0; }
          }
          triTan[vi * 4] = ox;
          triTan[vi * 4 + 1] = oy;
          triTan[vi * 4 + 2] = oz;
          triTan[vi * 4 + 3] = sign;
        }
      }
    }

    // Deduplicate vertices into compact indexed buffer
    const vMap = new Map();
    const uPos = [];
    const uNrm = [];
    const uUv  = [];
    const uCol = [];
    const uTan = hasNormalMap ? [] : null;
    const indices = new Uint32Array(rawCount);
    let nextV = 0;

    for (let i = 0; i < rawCount; i++) {
      const px = b.pos[i * 3], py = b.pos[i * 3 + 1], pz = b.pos[i * 3 + 2];
      const nx = b.nrm[i * 3], ny = b.nrm[i * 3 + 1], nz = b.nrm[i * 3 + 2];
      const u = b.uv[i * 2], v = b.uv[i * 2 + 1];
      const cr = b.col[i * 3], cg = b.col[i * 3 + 1], cb = b.col[i * 3 + 2];
      const key = `${Math.round(px * 400)}_${Math.round(py * 400)}_${Math.round(pz * 400)}_${Math.round(nx * 40)}_${Math.round(ny * 40)}_${Math.round(nz * 40)}_${Math.round(u * 60)}_${Math.round(v * 60)}_${Math.round(cr * 40)}_${Math.round(cg * 40)}_${Math.round(cb * 40)}`;
      let vi = vMap.get(key);
      if (vi === undefined) {
        vi = nextV++;
        vMap.set(key, vi);
        uPos.push(px, py, pz);
        uNrm.push(nx, ny, nz);
        uUv.push(u, v);
        uCol.push(cr, cg, cb);
        if (hasNormalMap) {
          uTan.push(triTan[i * 4], triTan[i * 4 + 1], triTan[i * 4 + 2], triTan[i * 4 + 3]);
        }
      }
      indices[i] = vi;
    }

    const vCount = nextV;
    const posArr = new Float32Array(uPos);
    const nrmArr = new Float32Array(uNrm);
    const uvArr  = new Float32Array(uUv);
    const colArr = new Float32Array(uCol);

    const minP = [Infinity, Infinity, Infinity];
    const maxP = [-Infinity, -Infinity, -Infinity];
    for (let i = 0; i < vCount; i++) {
      const x = posArr[i * 3], y = posArr[i * 3 + 1], z = posArr[i * 3 + 2];
      if (x < minP[0]) minP[0] = x; if (y < minP[1]) minP[1] = y; if (z < minP[2]) minP[2] = z;
      if (x > maxP[0]) maxP[0] = x; if (y > maxP[1]) maxP[1] = y; if (z > maxP[2]) maxP[2] = z;
    }

    const useU16 = vCount < 65535;
    const idxBuf = useU16 ? Buffer.from(new Uint16Array(indices).buffer) : Buffer.from(indices.buffer);
    const posView = pushBuffer(Buffer.from(posArr.buffer), 34962);
    const nrmView = pushBuffer(Buffer.from(nrmArr.buffer), 34962);
    const uvView  = pushBuffer(Buffer.from(uvArr.buffer), 34962);
    const colView = pushBuffer(Buffer.from(colArr.buffer), 34962);
    const idxView = pushBuffer(idxBuf, 34963);

    const posAcc = accessors.length;
    accessors.push({ bufferView: posView, componentType: 5126, count: vCount, type: 'VEC3', min: minP, max: maxP });
    const nrmAcc = accessors.length;
    accessors.push({ bufferView: nrmView, componentType: 5126, count: vCount, type: 'VEC3' });
    const uvAcc = accessors.length;
    accessors.push({ bufferView: uvView, componentType: 5126, count: vCount, type: 'VEC2' });
    const colAcc = accessors.length;
    accessors.push({ bufferView: colView, componentType: 5126, count: vCount, type: 'VEC3' });
    const idxAcc = accessors.length;
    accessors.push({ bufferView: idxView, componentType: useU16 ? 5123 : 5125, count: rawCount, type: 'SCALAR' });

    const attrs = { POSITION: posAcc, NORMAL: nrmAcc, TEXCOORD_0: uvAcc, COLOR_0: colAcc };
    if (hasNormalMap) {
      const tanArr = new Float32Array(uTan);
      const tanView = pushBuffer(Buffer.from(tanArr.buffer), 34962);
      const tanAcc = accessors.length;
      accessors.push({ bufferView: tanView, componentType: 5126, count: vCount, type: 'VEC4' });
      attrs.TANGENT = tanAcc;
    }

    const albTexIdx = ensureTexture(`alb_${b.texKey}`, entry.albedoPng);
    const matIdx = materials.length;
    const mat = {
      name: `mat_${b.texKey}`,
      pbrMetallicRoughness: {
        baseColorTexture: { index: albTexIdx },
        metallicFactor: b.matSpec.metallic ?? 0.05,
        roughnessFactor: b.matSpec.roughness ?? 0.72,
      },
      doubleSided: !!b.matSpec.doubleSided,
    };
    if (hasNormalMap) {
      const nrmTexIdx = ensureTexture(`nrm_${b.texKey}`, entry.normalPng);
      mat.normalTexture = { index: nrmTexIdx, scale: b.texKey === 'water' ? 0.65 : 0.85 };
    }
    if (b.matSpec.emissive) {
      mat.emissiveTexture = { index: albTexIdx };
      mat.emissiveFactor = b.matSpec.emissiveFactor || [1.6, 1.35, 1.05];
    }
    materials.push(mat);

    primitives.push({
      attributes: attrs,
      indices: idxAcc,
      material: matIdx,
      mode: 4,
    });
  }

  const gltf = {
    asset: { version: '2.0', generator: 'CinderwatchXR-PBR-v3' },
    scene: 0,
    scenes: [{ nodes: [0] }],
    nodes: [{ mesh: 0, name: path.basename(outPath, '.glb') }],
    meshes: [{ name: path.basename(outPath, '.glb'), primitives }],
    materials,
    textures,
    // LINEAR magFilter + LINEAR_MIPMAP_LINEAR minFilter + REPEAT wrap -> silky smooth zero-pixelation PBR!
    samplers: [{ magFilter: 9729, minFilter: 9987, wrapS: 10497, wrapT: 10497 }],
    images,
    accessors,
    bufferViews,
    buffers: [{ byteLength: binOffset }],
  };

  let jsonBuf = Buffer.from(JSON.stringify(gltf), 'utf8');
  const jPad = (4 - (jsonBuf.length % 4)) % 4;
  if (jPad) jsonBuf = Buffer.concat([jsonBuf, Buffer.alloc(jPad, 0x20)]);

  const binBuf = Buffer.concat(binParts);
  const totalLen = 12 + 8 + jsonBuf.length + 8 + binBuf.length;

  const header = Buffer.alloc(12);
  header.writeUInt32LE(0x46546c67, 0);
  header.writeUInt32LE(2, 4);
  header.writeUInt32LE(totalLen, 8);

  const jHdr = Buffer.alloc(8);
  jHdr.writeUInt32LE(jsonBuf.length, 0);
  jHdr.writeUInt32LE(0x4e4f534a, 4);

  const bHdr = Buffer.alloc(8);
  bHdr.writeUInt32LE(binBuf.length, 0);
  bHdr.writeUInt32LE(0x004e4942, 4);

  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, Buffer.concat([header, jHdr, jsonBuf, bHdr, binBuf]));
  return { bytes: totalLen, tris: active.reduce((s, b) => s + b.triCount, 0), mats: active.length };
}

// ---------------------------------------------------------------------------
// 4. Boot Cinderwatch's Real Three.js Procedural Core in a Headless VM
// ---------------------------------------------------------------------------
function loadCinderwatchCore() {
  const threeSrc = fs.readFileSync(path.join(REF, 'vendor', 'three.module.min.js'), 'utf8');
  const i = threeSrc.lastIndexOf('export{');
  const j = threeSrc.lastIndexOf('}');
  const body = threeSrc.slice(0, i);
  const names = threeSrc.slice(i + 7, j);
  const pairs = names.split(',').map(s => s.trim()).filter(Boolean).map(item => {
    if (item.includes(' as ')) {
      const [local, pub] = item.split(' as ');
      return `${pub.trim()}:${local.trim()}`;
    }
    return `${item}:${item}`;
  });
  const threeCode = `var THREE=(function(){${body}\nreturn {${pairs.join(',')}};})();`;

  const modules = [
    '00-util.js', '10-gfx.js', '29-biome.js', '30-layout.js', '31-terrain.js',
    '32-props.js', '33-flora.js', '50-rig.js', '51-bestiary.js', '60-towers.js', '61-monsters.js',
  ];
  const gameParts = modules.map(f => fs.readFileSync(path.join(REF, 'src', f), 'utf8'));

  const sandbox = {
    console, Math, Float32Array, Uint8Array, Uint16Array, Int32Array, Array, Object, Map, Set, Number, String, JSON,
    performance: { now: () => 0 },
    location: { hash: '' },
    window: {},
    document: { getElementById: () => null },
  };
  sandbox.window = sandbox;
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);

  vm.runInContext(threeCode, sandbox);
  vm.runInContext(`
    const R = { scene: new THREE.Scene(), cam: new THREE.OrthographicCamera(-1,1,1,-1,1,200), dw: 1280, dh: 720, iw: 640, ih: 360, mats: { atmo: { uniforms: { uMistAmb: { value: new THREE.Vector3() }, uMist: { value: new THREE.Vector4() } } }, comp: { uniforms: { uLift: { value: new THREE.Vector3() }, uGrade: { value: new THREE.Vector4() } } } }, renderer: { setClearColor(){} } };
    const LT = { hemi: { color: new THREE.Color(), groundColor: new THREE.Color(), intensity: 1 }, moon: { color: new THREE.Color(), intensity: 1, position: new THREE.Vector3(), target: { position: new THREE.Vector3() } }, fill: { color: new THREE.Color(), intensity: 1 }, emitters: [], env: [] };
    const FX = { alpha: { mesh: { material: { uniforms: { uAmb: { value: new THREE.Vector3() } } } } }, add: [], groundAt: () => 0, shake: 0 };
    const WX = { u: { uAmb: { value: new THREE.Vector3() }, uFade: { value: 1 } }, fade: 1 };
    const UI = { goldShown: 0, hbars: [], coinFrom(){}, sawMonster(){}, ping(){}, banner(){}, closeMenu(){}, playerActive: () => false };
    const AU = { ready: false, muted: true };
    function sfx(){} function setWeather(){} function addFlame(){ return {}; } function removeFlame(){}
    function fxDust(){} function fxEmbers(){} function fxSmoke(){} function fxPart(){} function fxTimed(){}
    function fxRing(){} function fxLightning(){} function lightFlash(){} function shatter(){} function setBoardCasting(){}
  `, sandbox);

  const combined = gameParts.join('\n') + `\n
    globalThis.__EX = {
      THREE, makeDetailTextures, initMaterials, initKits, buildBoard, biomeFor, applyBiomePalette,
      BIOMES, BIOME, COL, COL0, MAT, SH, KIT, MON, TOWER, TOWER_KINDS, Soup, blueprint,
      drawMonster, drawFootman, rigMonster, rigHuman, SPEC, gOct,
      buildTowerComplete(kind, lvl) {
        soupRng = makeRng(100 + lvl * 17);
        const bp = blueprint(kind, lvl);
        const M = new Soup();
        for (const p of bp.pieces) M.merge(p.soup, { p: [0, p.y, 0], ao: [0, 1.0, 0.75] });
        if (kind === 'bombard') {
          const mt = bp.mounts, L = mt.gunLen, r = mt.gunR, br = lvl === 2 ? COL.iron : COL.bronze;
          const Cg = new Soup();
          Cg.cyl(.42, .12, 0, .06, 0, COL.woodD, { n: 10, l: L_WOOD });
          for (const sg of [-1, 1]) {
            Cg.box(.09, .34, .62, sg * (r + .07), .26, 0, COL.wood, { l: L_WOOD });
            Cg.cyl(.17, .07, sg * (r + .16), .17, -.12, COL.woodD, { n: 10, r: [0, 0, HPI], l: L_WOOD });
          }
          M.merge(Cg, { p: mt.gun });
          const Bq = new Soup(), o = () => ({ n: 10, l: L_METAL, r: [HPI, 0, 0], rough: .32 });
          Bq.cyl(r, L, 0, 0, L / 2 - .28, br, Object.assign(o(), { rt: .8 }));
          Bq.cyl(r * 1.16, .12, 0, 0, L - .3, br, o());
          Bq.cyl(r * .62, .03, 0, 0, L - .235, COL.black, Object.assign(o(), { jit: 0 }));
          for (const z of [-.2, L * .25, L * .55]) Bq.cyl(r * 1.1 - z * .03, .07, 0, 0, z, mulC(br, .8), o());
          Bq.sph(r * .9, 0, 0, -.3, br, { l: L_METAL, w: 8, h: 6, smooth: true, rough: .32 });
          M.merge(Bq, { p: [mt.gun[0], mt.gun[1] + 0.4, mt.gun[2]], r: [-0.35, 0, 0] });
        }
        if (kind === 'spire') {
          const mt = bp.mounts;
          const Cr = new Soup();
          const sc = lvl === 2 ? 0.34 : (lvl === 1 ? 0.28 : 0.23);
          Cr.add(gOct(), { s: [sc, sc * 1.85, sc], p: mt.lightAt || [0, mt.top - 0.5, 0], c: [0.55, 0.85, 1.0], emis: 0.9, jit: 0 });
          M.merge(Cr, {});
        }
        return { soup: M, mounts: bp.mounts };
      },
      captureUnit(type) {
        const parts = [];
        RIG_CAPTURE = (batch, mat, tint) => {
          parts.push({ geo: batch.mesh.geometry, mat: mat.clone(), tint: tint ? tint.slice() : null });
        };
        if (type === 'footman') {
          const f = { x: 0, y: 0, z: 0, yaw: 0, scale: 1, ph: 0.4, mv: 0.6, atk: -1, flash: 0, shield: true, dead: false };
          drawFootman(f);
        } else {
          const def = MON[type];
          const m = {
            type, def, x: 0, y: 0, z: 0, yaw: 0, scale: def.scale || 1,
            ph: 0.5, mv: 0.7, atk: -1, flash: 0, dead: false, vis: true,
            fly: !!def.fly, tint: def.tint ? def.tint.slice() : null,
            hp: def.hp, maxHp: def.hp, shield: def.shield || 0, keg: !!def.keg,
            torch: false, glowL: false, fade: 1, chill: 0, hop: 0,
            s: 0, lat: 0, hitH: def.hitH || 0.7,
          };
          drawMonster(m, 0.4);
        }
        RIG_CAPTURE = null;
        return parts;
      },
    };
  `;
  vm.runInContext(combined, sandbox);
  sandbox.__EX.initMaterials();
  sandbox.__EX.initKits();
  return sandbox.__EX;
}

function cwNoise2(px, py) {
  const hash = (x, y) => {
    let p3x = (x * 0.1031) % 1; if (p3x < 0) p3x += 1;
    let p3y = (y * 0.1031) % 1; if (p3y < 0) p3y += 1;
    let p3z = p3x;
    const d = p3x * (p3y + 33.33) + p3y * (p3z + 33.33) + p3z * (p3x + 33.33);
    const r = ((p3x + d) + (p3y + d)) * (p3z + d);
    return r - Math.floor(r);
  };
  const ix = Math.floor(px), iy = Math.floor(py);
  const fx = px - ix, fy = py - iy;
  const ux = fx * fx * (3 - 2 * fx), uy = fy * fy * (3 - 2 * fy);
  const a = hash(ix, iy), b = hash(ix + 1, iy), c = hash(ix, iy + 1), d = hash(ix + 1, iy + 1);
  return a + (b - a) * ux + (c - a) * uy + (a - b - c + d) * ux * uy;
}

function gradeLinearColor(r, g, b, lift, sat) {
  let rr = Math.pow(Math.max(0, r), 0.90) * lift;
  let gg = Math.pow(Math.max(0, g), 0.90) * lift;
  let bb = Math.pow(Math.max(0, b), 0.90) * lift;
  const lum = rr * 0.2126 + gg * 0.7152 + bb * 0.0722;
  rr = clamp(lum + (rr - lum) * sat, 0.015, 1.0);
  gg = clamp(lum + (gg - lum) * sat, 0.015, 1.0);
  bb = clamp(lum + (bb - lum) * sat, 0.015, 1.0);
  return [rr, gg, bb];
}

function makeBucketMap(texBank) {
  const map = new Map();
  for (const [key, entry] of texBank.entries()) {
    map.set(key, new RichMeshBucket(key, entry.spec));
  }
  return map;
}

function bakeRichGeometry(geo, matWorld, bio, mode, bucketMap, tint) {
  const pos = geo.attributes.position;
  const nrm = geo.attributes.normal;
  const col = geo.attributes.color;
  const uv  = geo.attributes.uv;
  const surf = geo.attributes.aSurf;
  if (!pos || !nrm) return;

  const idx = geo.index ? geo.index.array : null;
  const triCount = idx ? idx.length / 3 : pos.count / 3;

  const v = [[0,0,0], [0,0,0], [0,0,0]];
  const n = [[0,0,0], [0,0,0], [0,0,0]];
  const tUv = [[0,0], [0,0], [0,0]];
  const vc = [[0,0,0], [0,0,0], [0,0,0]];
  const m = matWorld ? matWorld.elements : null;

  const xformP = (x, y, z, out) => {
    if (!m) { out[0] = x; out[1] = y; out[2] = z; return; }
    out[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
    out[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
    out[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
  };
  const xformN = (x, y, z, out) => {
    if (!m) { out[0] = x; out[1] = y; out[2] = z; return; }
    const nx = m[0] * x + m[4] * y + m[8] * z;
    const ny = m[1] * x + m[5] * y + m[9] * z;
    const nz = m[2] * x + m[6] * y + m[10] * z;
    const l = Math.hypot(nx, ny, nz) || 1;
    out[0] = nx / l; out[1] = ny / l; out[2] = nz / l;
  };

  for (let t = 0; t < triCount; t++) {
    const ids = [
      idx ? idx[t * 3] : t * 3,
      idx ? idx[t * 3 + 1] : t * 3 + 1,
      idx ? idx[t * 3 + 2] : t * 3 + 2,
    ];
    for (let k = 0; k < 3; k++) {
      const vi = ids[k];
      xformP(pos.getX(vi), pos.getY(vi), pos.getZ(vi), v[k]);
      xformN(nrm.getX(vi), nrm.getY(vi), nrm.getZ(vi), n[k]);
      tUv[k][0] = uv ? uv.getX(vi) : (v[k][0] + v[k][2]) * 0.25;
      tUv[k][1] = uv ? uv.getY(vi) : (v[k][1] + v[k][2]) * 0.25;
    }

    const layer = clamp(Math.round(surf ? surf.getX(ids[0]) : 8), 0, LAYER_SPECS.length - 1);
    const sway  = surf ? surf.getZ(ids[0]) : 0;
    const emis  = surf ? (surf.getW(ids[0]) + surf.getW(ids[1]) + surf.getW(ids[2])) / 3 : 0;
    const cy = (v[0][1] + v[1][1] + v[2][1]) / 3;
    const wny = (n[0][1] + n[1][1] + n[2][1]) / 3;

    // Keep performance budget locked at 90 FPS by pruning invisible underside & microscopic grass needles
    if (mode === 'world') {
      if (layer === 8 && sway >= 0.35 && emis < 0.02) continue;
      if (wny < -0.75 && cy < -2.0) continue;
      const e1x = v[1][0] - v[0][0], e1y = v[1][1] - v[0][1], e1z = v[1][2] - v[0][2];
      const e2x = v[2][0] - v[0][0], e2y = v[2][1] - v[0][1], e2z = v[2][2] - v[0][2];
      const ax = e1y * e2z - e1z * e2y, ay = e1z * e2x - e1x * e2z, az = e1x * e2y - e1y * e2x;
      if (Math.hypot(ax, ay, az) < 0.028 && emis < 0.05) continue;
    }

    if (mode === 'water') {
      const wat = bio.wat;
      const wA = bio.watA, wB = bio.watB;
      for (let k = 0; k < 3; k++) {
        const uu = tUv[k][0], vv = tUv[k][1];
        const wn1 = cwNoise2(uu * 1.6 + 3, vv * 0.8 + 3);
        const wn2 = cwNoise2(uu * 5.0 + 11, vv * 2.6 + 11);
        if (wat[0] > 1.5 && wat[0] < 2.5) {
          const c1 = cwNoise2(uu * 2.1, vv * 1.1);
          const c2 = cwNoise2(uu * 4.6 + 7, vv * 2.4);
          const ra = 1 - Math.abs(2 * c1 - 1);
          const rb = 1 - Math.abs(2 * c2 - 1);
          const crack = Math.max(Math.pow(ra, 2.5), Math.pow(rb, 3.2) * 0.85);
          const pool = smoothstep(0.46, 0.72, c1 * 0.55 + wn2 * 0.45);
          const heat = Math.min(1, crack * 0.92 + pool);
          vc[k] = [clamp(0.32 + heat * 0.95, 0, 1), clamp(0.06 + heat * heat * 0.62, 0, 1), clamp(0.02 + heat * heat * 0.12, 0, 1)];
        } else if (wat[0] > 0.5 && wat[0] < 1.5) {
          const frost = smoothstep(0.35, 0.72, wn1 * 0.65 + wn2 * 0.35);
          vc[k] = gradeLinearColor((wA[0] + (wB[0] - wA[0]) * frost) * 1.65, (wA[1] + (wB[1] - wA[1]) * frost) * 1.85, (wA[2] + (wB[2] - wA[2]) * frost) * 2.05, 1.15, 1.2);
        } else if (wat[0] > 2.5) {
          const mask = smoothstep(0.52, 0.68, wn1 * 0.55 + wn2 * 0.45);
          vc[k] = gradeLinearColor((wA[0] + (wB[0] - wA[0]) * mask) * 2.3, (wA[1] + (wB[1] - wA[1]) * mask) * 2.6, (wA[2] + (wB[2] - wA[2]) * mask) * 2.1, 1.12, 1.25);
        } else {
          const sh = 0.52 + 0.48 * wn2;
          vc[k] = gradeLinearColor((wA[0] + wB[0] * 0.25) * sh * 2.6, (wA[1] + wB[1] * 0.34) * sh * 3.0, (wA[2] + wB[2] * 0.42) * sh * 3.4, 1.15, 1.25);
        }
        // Scale water UVs for fine realistic ripples
        tUv[k][0] *= 2.2;
        tUv[k][1] *= 2.2;
      }
      const bkt = (wat[0] > 1.5 && wat[0] < 2.5) ? bucketMap.get('emissive') : bucketMap.get('water');
      bkt.addTri(v[0], v[1], v[2], n[0], n[1], n[2], tUv[0], tUv[1], tUv[2], vc[0], vc[1], vc[2]);
      continue;
    }

    if (mode === 'fall') {
      const fA = bio.fallA, fB = bio.fallB;
      const isLava = bio.fall[0] > 1.5;
      for (let k = 0; k < 3; k++) {
        const mixK = 0.35 + 0.55 * smoothstep(0.0, 0.75, tUv[k][1]);
        const r = fA[0] + (fB[0] - fA[0]) * mixK;
        const g = fA[1] + (fB[1] - fA[1]) * mixK;
        const b = fA[2] + (fB[2] - fA[2]) * mixK;
        vc[k] = isLava
          ? [clamp(r * 1.25, 0, 1), clamp(g * 1.15, 0, 1), clamp(b * 1.0, 0, 1)]
          : gradeLinearColor(r * 2.6, g * 2.8, b * 3.1, 1.15, 1.2);
      }
      const bkt = isLava ? bucketMap.get('emissive') : bucketMap.get('water');
      bkt.addTri(v[0], v[1], v[2], n[0], n[1], n[2], tUv[0], tUv[1], tUv[2], vc[0], vc[1], vc[2]);
      continue;
    }

    // Per-vertex rich color evaluation (smooth interpolation + biome snow/moss/ash/sand + subtle crevice/height AO!)
    const spec = LAYER_SPECS[layer];
    for (let k = 0; k < 3; k++) {
      const vi = ids[k];
      let r = col ? col.getX(vi) : 0.62;
      let g = col ? col.getY(vi) : 0.62;
      let b = col ? col.getZ(vi) : 0.62;
      if (tint) { r *= tint[0]; g *= tint[1]; b *= tint[2]; }

      const vx = v[k][0], vy = v[k][1], vz = v[k][2];
      const ny = n[k][1];

      if (bio && mode === 'world' && bio.cover[0] > 0.001 && emis < 0.02) {
        const n1 = cwNoise2(vx * 0.8 + 17, vz * 0.8 + 17);
        const n2 = cwNoise2(vx * 3.4 + vy * 1.3, vz * 3.4 + vy * 1.3);
        const nn = n1 * 0.62 + n2 * 0.38;
        let cv = smoothstep(bio.cover[1], bio.cover[1] + 0.22, ny + (nn - 0.5) * bio.cover[2]);
        if (layer === 4) cv *= bio.cover[3] * 0.65;
        cv *= bio.cover[0];
        const cc = bio.coverCol;
        const cm = 0.9 + 0.2 * n1;
        r = r + (cc[0] * cm - r) * cv;
        g = g + (cc[1] * cm - g) * cv;
        b = b + (cc[2] * cm - b) * cv;
      }

      // Subtle baked height + hemisphere AO gives rich miniature-diorama depth!
      if (mode === 'world' && emis <= 0.08) {
        const hemiAo = 0.80 + 0.24 * clamp(ny * 0.5 + 0.5, 0, 1);
        const elevLift = 0.90 + 0.16 * smoothstep(-1.2, 5.5, vy);
        const ao = hemiAo * elevLift;
        r *= ao; g *= ao; b *= ao;
      } else if (mode === 'tower' && emis <= 0.08) {
        // Warm top-down tower ambient occlusion (darker stone base, bright sunlit battlements)
        const towerAo = 0.78 + 0.28 * smoothstep(0.0, 3.8, vy);
        r *= towerAo; g *= towerAo; b *= towerAo;
      }

      if (emis > 0.08) {
        const emBoost = Math.min(2.0, 0.95 + emis * 1.2);
        vc[k] = [clamp(r * emBoost, 0, 1), clamp(g * emBoost, 0, 1), clamp(b * emBoost, 0, 1)];
      } else {
        const lift = (mode === 'world' ? 1.26 : 1.36) * spec.colorLift;
        vc[k] = gradeLinearColor(r, g, b, lift, spec.sat);
      }
    }

    const bkt = (emis > 0.08) ? bucketMap.get('emissive') : bucketMap.get(spec.key);
    bkt.addTri(v[0], v[1], v[2], n[0], n[1], n[2], tUv[0], tUv[1], tUv[2], vc[0], vc[1], vc[2]);
  }
}

// ---------------------------------------------------------------------------
// 5. Main Export Routine: 5 Biomes + 12 Towers + 26 Units/Bosses
// ---------------------------------------------------------------------------
function main() {
  console.log('Booting Cinderwatch procedural core + PBR/NormalMap synthesizer (v3.0)...');
  const EX = loadCinderwatchCore();
  const texBank = buildTextureBank(EX);
  console.log(`Synthesized ${texBank.size} tileable 128x128 PBR Albedo + Tangent-Space Normal Map pairs.`);

  fs.rmSync(OUT, { recursive: true, force: true });
  fs.mkdirSync(path.join(OUT, 'biomes'), { recursive: true });
  fs.mkdirSync(path.join(OUT, 'towers'), { recursive: true });
  fs.mkdirSync(path.join(OUT, 'units'), { recursive: true });

  // A. Export ALL 5 Biomes
  const BIOME_SEEDS = [4, 17, 29, 43, 58];
  const biomeManifest = [];
  for (let bi = 0; bi < EX.BIOMES.length; bi++) {
    EX.BIOME.start = bi;
    const B = EX.buildBoard(BIOME_SEEDS[bi], 0);
    B.group.updateMatrixWorld(true);

    const bucketMap = makeBucketMap(texBank);
    B.group.traverse(obj => {
      if (!obj.isMesh || !obj.geometry || obj.material === EX.MAT.caster || obj.material === EX.MAT.dark) return;
      const mode = obj.material === EX.MAT.water ? 'water' : (obj.material === EX.MAT.fall ? 'fall' : 'world');
      bakeRichGeometry(obj.geometry, obj.matrixWorld, B.bio, mode, bucketMap, null);
    });

    const glbName = `biome_${bi}_${B.bio.key}.glb`;
    const stat = writeRichGlb(path.join(OUT, 'biomes', glbName), Array.from(bucketMap.values()), texBank);

    const HN = 73;
    const heights = [];
    for (let j = 0; j < HN; j++) {
      for (let i = 0; i < HN; i++) {
        heights.push(Number(B.heightAt(-18 + i * 0.5, -18 + j * 0.5).toFixed(3)));
      }
    }

    const road = [];
    for (let k = 0; k < B.n; k += 2) {
      road.push([
        Number(B.px[k].toFixed(3)), Number(B.py[k].toFixed(3)), Number(B.pz[k].toFixed(3)),
        Number(B.tx[k].toFixed(3)), Number(B.tz[k].toFixed(3)),
      ]);
    }
    if ((B.n - 1) % 2 !== 0) {
      const k = B.n - 1;
      road.push([Number(B.px[k].toFixed(3)), Number(B.py[k].toFixed(3)), Number(B.pz[k].toFixed(3)), Number(B.tx[k].toFixed(3)), Number(B.tz[k].toFixed(3))]);
    }

    const meta = {
      index: bi, key: B.bio.key, name: B.bio.name,
      glb: `cinderwatch3d/biomes/${glbName}`,
      boss: B.bio.boss[0],
      moonColor: B.bio.moon[0], moonIntensity: B.bio.moon[1],
      hemiSky: B.bio.hemi[0], hemiGround: B.bio.hemi[1], fillColor: B.bio.fill[0],
      spray: B.bio.spray, wispHex: B.bio.wispHex,
      pathLength: Number(B.L.toFixed(3)),
      beacon: { x: Number(B.beacon.x.toFixed(3)), y: Number(B.beacon.y.toFixed(3)), z: Number(B.beacon.z.toFixed(3)) },
      cave:   { x: Number(B.cave.x.toFixed(3)),   y: Number(B.cave.y.toFixed(3)),   z: Number(B.cave.z.toFixed(3)) },
      gate:   { x: Number(B.gate.x.toFixed(3)),   y: Number(B.gate.y.toFixed(3)),   z: Number(B.gate.z.toFixed(3)) },
      fallAt: B.fallAt ? {
        x: Number(B.fallAt.x.toFixed(3)), y: Number(B.fallAt.y.toFixed(3)), z: Number(B.fallAt.z.toFixed(3)),
        ox: Number(B.fallAt.ox.toFixed(3)), oz: Number(B.fallAt.oz.toFixed(3)),
        w: Number(B.fallAt.w.toFixed(3)), ext: Number(B.fallAt.ext.toFixed(3)), v0: Number(B.fallAt.v0.toFixed(3)),
      } : null,
      fires: B.fires.slice(0, 12).map(f => ({ x: Number(f.x.toFixed(3)), y: Number(f.y.toFixed(3)), z: Number(f.z.toFixed(3)), size: Number((f.size || 0.7).toFixed(2)) })),
      pads: B.pads.map((p, idx) => ({
        id: idx, x: Number(p.x.toFixed(3)), y: Number(p.y.toFixed(3)), z: Number(p.z.toFixed(3)),
        s: Number(p.s.toFixed(3)), face: Number(p.face.toFixed(4)),
      })),
      road, heightGridN: HN, heights,
    };
    fs.writeFileSync(path.join(OUT, 'biomes', `biome_${bi}_${B.bio.key}.json`), JSON.stringify(meta));
    biomeManifest.push({ index: bi, key: B.bio.key, name: B.bio.name, json: `cinderwatch3d/biomes/biome_${bi}_${B.bio.key}.json`, glb: meta.glb });
    console.log(`  [Biome ${bi}] ${B.bio.name.padEnd(11)} -> ${glbName}: ${stat.tris} tris, ${stat.mats} PBR mats, ${(stat.bytes / 1024).toFixed(1)} KB`);
  }

  EX.applyBiomePalette(EX.BIOMES[0]);

  // B. Export ALL 4 Towers x 3 Levels (12 GLBs + towers.json)
  const towerMounts = {};
  for (const kind of EX.TOWER_KINDS) {
    towerMounts[kind] = [];
    for (let lvl = 0; lvl < 3; lvl++) {
      const { soup, mounts } = EX.buildTowerComplete(kind, lvl);
      const geo = soup.build();
      const bucketMap = makeBucketMap(texBank);
      bakeRichGeometry(geo, null, null, 'tower', bucketMap, null);
      const glbName = `${kind}_${lvl}.glb`;
      const stat = writeRichGlb(path.join(OUT, 'towers', glbName), Array.from(bucketMap.values()), texBank);
      towerMounts[kind].push({
        glb: `cinderwatch3d/towers/${glbName}`,
        flame: mounts.flame ? mounts.flame.map(n => Number(n.toFixed(3))) : null,
        flameSize: mounts.flameSize ? Number(mounts.flameSize.toFixed(2)) : 0.4,
        lightAt: mounts.lightAt ? mounts.lightAt.map(n => Number(n.toFixed(3))) : null,
        top: Number((mounts.top || 2.5).toFixed(2)),
      });
      console.log(`  [Tower] ${glbName.padEnd(14)} -> ${stat.tris} tris, ${stat.mats} mats, ${(stat.bytes / 1024).toFixed(1)} KB`);
    }
  }
  fs.writeFileSync(path.join(OUT, 'towers', 'towers.json'), JSON.stringify(towerMounts, null, 2));

  // C. Export 26 Articulated Units
  const unitTypes = [
    'footman',
    'skel', 'rat', 'slime', 'knight', 'bat', 'ghoul', 'wolf', 'spider', 'scarab',
    'bomber', 'wraith', 'toad', 'wisp', 'drummer', 'gargoyle', 'necro', 'mummy', 'brute', 'golem', 'brood',
    'giant', 'jotun', 'queen', 'colossus', 'king',
  ];
  let totalUnitBytes = 0;
  for (const type of unitTypes) {
    const parts = EX.captureUnit(type);
    const bucketMap = makeBucketMap(texBank);
    for (const part of parts) {
      bakeRichGeometry(part.geo, part.mat, null, 'unit', bucketMap, part.tint);
    }
    const glbName = `${type}.glb`;
    const stat = writeRichGlb(path.join(OUT, 'units', glbName), Array.from(bucketMap.values()), texBank);
    totalUnitBytes += stat.bytes;
  }

  fs.writeFileSync(path.join(OUT, 'manifest.json'), JSON.stringify({ biomes: biomeManifest, units: unitTypes }, null, 2));
  console.log(`\nDONE! Exported 5 biomes + 12 towers + ${unitTypes.length} units (units total ${(totalUnitBytes / 1024).toFixed(0)} KB).`);
}

main();
