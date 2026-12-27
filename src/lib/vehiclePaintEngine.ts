import type { TeslaModelId } from './teslaProtocol.ts';

export type VehiclePaintViewProfile = 'hero_34' | 'charging_rear34' | 'overhead_topdown';

interface EllipseMask {
  cx: number;
  cy: number;
  rx: number;
  ry: number;
  strength?: number;
}

interface ModelExclusionGeometry {
  floorY: number;
  exclusions: EllipseMask[];
}

/**
 * Calibrated normalized (0..1) wheel-well, greenhouse glass glare, and LED headlamp
 * exclusion masks per Tesla model in the 16:9 3/4 studio renders.
 * Keeping these regions neutral preserves metallic alloy wheels, jet-black tires,
 * dark smoked glass reflections, and blazing white LED headlights while painting
 * ONLY the metallic body panels.
 */
const HERO_34_GEOMETRY: Record<TeslaModelId, ModelExclusionGeometry> = {
  model_y: {
    floorY: 0.78,
    exclusions: [
      { cx: 0.422, cy: 0.672, rx: 0.088, ry: 0.165, strength: 1 }, // Front wheel
      { cx: 0.838, cy: 0.630, rx: 0.072, ry: 0.140, strength: 1 }, // Rear wheel
      { cx: 0.295, cy: 0.502, rx: 0.072, ry: 0.052, strength: 0.95 }, // Right headlight
      { cx: 0.125, cy: 0.485, rx: 0.036, ry: 0.048, strength: 0.95 }, // Far headlight
      { cx: 0.435, cy: 0.312, rx: 0.145, ry: 0.092, strength: 0.85 }, // Windshield glass
      { cx: 0.655, cy: 0.320, rx: 0.145, ry: 0.085, strength: 0.85 }, // Side glass
    ],
  },
  model_3: {
    floorY: 0.78,
    exclusions: [
      { cx: 0.398, cy: 0.675, rx: 0.082, ry: 0.155, strength: 1 },
      { cx: 0.852, cy: 0.642, rx: 0.068, ry: 0.132, strength: 1 },
      { cx: 0.270, cy: 0.530, rx: 0.078, ry: 0.040, strength: 0.95 },
      { cx: 0.440, cy: 0.340, rx: 0.145, ry: 0.085, strength: 0.85 },
      { cx: 0.665, cy: 0.345, rx: 0.145, ry: 0.082, strength: 0.85 },
    ],
  },
  model_s: {
    floorY: 0.79,
    exclusions: [
      { cx: 0.428, cy: 0.678, rx: 0.080, ry: 0.155, strength: 1 },
      { cx: 0.852, cy: 0.640, rx: 0.068, ry: 0.135, strength: 1 },
      { cx: 0.285, cy: 0.542, rx: 0.080, ry: 0.045, strength: 0.95 },
      { cx: 0.448, cy: 0.342, rx: 0.145, ry: 0.082, strength: 0.85 },
      { cx: 0.675, cy: 0.342, rx: 0.140, ry: 0.078, strength: 0.85 },
    ],
  },
  model_x: {
    floorY: 0.79,
    exclusions: [
      { cx: 0.435, cy: 0.678, rx: 0.084, ry: 0.158, strength: 1 },
      { cx: 0.842, cy: 0.640, rx: 0.070, ry: 0.135, strength: 1 },
      { cx: 0.308, cy: 0.518, rx: 0.076, ry: 0.042, strength: 0.95 },
      { cx: 0.440, cy: 0.320, rx: 0.145, ry: 0.090, strength: 0.85 },
      { cx: 0.670, cy: 0.322, rx: 0.145, ry: 0.084, strength: 0.85 },
    ],
  },
  cybertruck: {
    floorY: 0.80,
    exclusions: [
      { cx: 0.438, cy: 0.675, rx: 0.088, ry: 0.165, strength: 1 }, // Front wheel + rugged tire
      { cx: 0.815, cy: 0.625, rx: 0.072, ry: 0.138, strength: 1 }, // Rear wheel
      { cx: 0.205, cy: 0.720, rx: 0.070, ry: 0.072, strength: 1 }, // Far front tire
      { cx: 0.248, cy: 0.475, rx: 0.135, ry: 0.036, strength: 1 }, // Full-width LED lightbar
      { cx: 0.380, cy: 0.312, rx: 0.165, ry: 0.085, strength: 0.90 }, // Sloped windshield glass
      { cx: 0.610, cy: 0.322, rx: 0.125, ry: 0.075, strength: 0.90 }, // Side windows
    ],
  },
  roadster: {
    floorY: 0.76,
    exclusions: [
      { cx: 0.492, cy: 0.612, rx: 0.082, ry: 0.158, strength: 1 },
      { cx: 0.892, cy: 0.568, rx: 0.070, ry: 0.142, strength: 1 },
      { cx: 0.320, cy: 0.542, rx: 0.085, ry: 0.036, strength: 0.95 },
      { cx: 0.100, cy: 0.535, rx: 0.035, ry: 0.040, strength: 0.95 },
      { cx: 0.440, cy: 0.352, rx: 0.145, ry: 0.080, strength: 0.88 },
      { cx: 0.622, cy: 0.355, rx: 0.095, ry: 0.068, strength: 0.88 },
    ],
  },
};

const CHARGING_REAR34_GEOMETRY: ModelExclusionGeometry = {
  floorY: 0.80,
  exclusions: [
    { cx: 0.55, cy: 0.70, rx: 0.11, ry: 0.16, strength: 0.92 }, // Rear wheel
    { cx: 0.82, cy: 0.64, rx: 0.08, ry: 0.13, strength: 0.92 }, // Front wheel
    { cx: 0.59, cy: 0.35, rx: 0.18, ry: 0.10, strength: 0.82 }, // Side/rear glass
  ],
};

const OVERHEAD_TOPDOWN_GEOMETRY: ModelExclusionGeometry = {
  floorY: 0.98,
  exclusions: [
    { cx: 0.50, cy: 0.52, rx: 0.175, ry: 0.245, strength: 0.92 }, // Panoramic glass roof & windshield
  ],
};

interface PaintCurve {
  /** Basecoat RGB in mid-shadows (L ≈ 0.25) */
  shadow: [number, number, number];
  /** Basecoat RGB in primary diffuse lighting (L ≈ 0.55) */
  mid: [number, number, number];
  /** Basecoat RGB on lit body ridges before clearcoat white (L ≈ 0.82) */
  high: [number, number, number];
  /** Clearcoat Fresnel specular strength (0..1) */
  clearcoat: number;
  /** Specular threshold luminance */
  specStart: number;
  /** Specular tint (warm/cool studio softbox white) */
  specColor: [number, number, number];
  /** Overall paint mix weight (0..1) */
  mix: number;
}

export const PAINT_CURVES: Record<string, PaintCurve> = {
  ultra_red: {
    shadow: [78, 7, 16],
    mid: [188, 18, 38],
    high: [232, 46, 62],
    clearcoat: 0.82,
    specStart: 0.72,
    specColor: [255, 244, 245],
    mix: 0.96,
  },
  deep_blue: {
    shadow: [8, 22, 54],
    mid: [24, 68, 152],
    high: [66, 124, 214],
    clearcoat: 0.82,
    specStart: 0.72,
    specColor: [240, 247, 255],
    mix: 0.96,
  },
  pearl_white: {
    shadow: [186, 194, 206],
    mid: [238, 242, 248],
    high: [252, 253, 255],
    clearcoat: 0.65,
    specStart: 0.78,
    specColor: [255, 255, 255],
    mix: 0.92,
  },
  solid_black: {
    shadow: [7, 8, 11],
    mid: [22, 25, 31],
    high: [72, 78, 88],
    clearcoat: 0.90,
    specStart: 0.68,
    specColor: [236, 242, 250],
    mix: 0.96,
  },
  stealth_grey: {
    shadow: [26, 30, 38],
    mid: [68, 75, 88],
    high: [132, 142, 158],
    clearcoat: 0.72,
    specStart: 0.74,
    specColor: [238, 242, 248],
    mix: 0.94,
  },
};

function smoothstep(edge0: number, edge1: number, x: number): number {
  if (edge1 === edge0) return x < edge0 ? 0 : 1;
  const t = Math.max(0, Math.min(1, (x - edge0) / (edge1 - edge0)));
  return t * t * (3 - 2 * t);
}

function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t;
}

function evalExclusionWeight(nx: number, ny: number, exclusions: EllipseMask[]): number {
  let keepOriginal = 0;
  for (let i = 0; i < exclusions.length; i++) {
    const e = exclusions[i];
    const dx = (nx - e.cx) / e.rx;
    const dy = (ny - e.cy) / e.ry;
    const d2 = dx * dx + dy * dy;
    if (d2 < 1.35) {
      const w = (1 - smoothstep(0.62, 1.32, d2)) * (e.strength ?? 1);
      if (w > keepOriginal) keepOriginal = w;
    }
  }
  return keepOriginal;
}

/**
 * Pure per-pixel 2-layer automotive clearcoat shader.
 * Recolors ONLY neutral metallic body panels while keeping obsidian studio background,
 * black tires, gunmetal wheels, dark smoked glass, emissive white LED headlights,
 * red taillights, and green charging cables untouched.
 */
export function shadeAutomotivePaintPixel(
  r: number,
  g: number,
  b: number,
  nx: number,
  ny: number,
  paintId: string,
  modelId: TeslaModelId,
  profile: VehiclePaintViewProfile
): [number, number, number] {
  const curve = PAINT_CURVES[paintId];
  if (!curve) return [r, g, b];

  const maxC = Math.max(r, g, b);
  const minC = Math.min(r, g, b);
  const sat = (maxC - minC) / 255;
  const lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255;

  // 1. Preserve pure obsidian background, deep shadows, and rubber tires
  if (lum <= 0.11) return [r, g, b];

  // 2. Preserve existing colored light sources (red taillights, green charge cable, amber hazards)
  const satGate = 1 - smoothstep(0.14, 0.28, sat);
  if (satGate <= 0.01) return [r, g, b];

  // 3. Luminance mask: gently fade in from dark shadow (0.11..0.24), protect blazing white LEDs (>0.92)
  const shadowGate = smoothstep(0.11, 0.25, lum);
  const emissiveGate = 1 - smoothstep(0.91, 0.985, lum);

  // 4. Spatial exclusion masks (wheel wells, glass greenhouse, headlights, floor)
  const geom =
    profile === 'hero_34'
      ? HERO_34_GEOMETRY[modelId] ?? HERO_34_GEOMETRY.model_y
      : profile === 'charging_rear34'
      ? CHARGING_REAR34_GEOMETRY
      : OVERHEAD_TOPDOWN_GEOMETRY;

  const excl = evalExclusionWeight(nx, ny, geom.exclusions);
  // Subtle tinted floor reflection (22%) below floorY so car reflects naturally on obsidian floor
  const floorGate =
    ny > geom.floorY ? lerp(1.0, 0.22, smoothstep(geom.floorY, geom.floorY + 0.07, ny)) : 1.0;

  // Cybertruck stainless steel has slightly crisper metallic reflectance on colored wraps
  const modelWeight = modelId === 'cybertruck' && paintId !== 'solid_black' ? 0.92 : 1.0;

  const paintMask = shadowGate * emissiveGate * satGate * (1 - excl) * floorGate * curve.mix * modelWeight;
  if (paintMask <= 0.005) return [r, g, b];

  // 5. Evaluate 3-stop metallic basecoat response curve from source luminance
  const tNorm = Math.max(0, Math.min(1, (lum - 0.12) / 0.78));
  let baseR: number;
  let baseG: number;
  let baseB: number;

  if (tNorm < 0.5) {
    const k = tNorm * 2;
    baseR = lerp(curve.shadow[0], curve.mid[0], k);
    baseG = lerp(curve.shadow[1], curve.mid[1], k);
    baseB = lerp(curve.shadow[2], curve.mid[2], k);
  } else {
    const k = (tNorm - 0.5) * 2;
    baseR = lerp(curve.mid[0], curve.high[0], k);
    baseG = lerp(curve.mid[1], curve.high[1], k);
    baseB = lerp(curve.mid[2], curve.high[2], k);
  }

  // 6. Add crisp studio clearcoat Fresnel specular highlight on bright body curves
  const specRaw = smoothstep(curve.specStart, 0.97, lum);
  const spec = Math.pow(specRaw, 1.6) * curve.clearcoat;
  const finalR = lerp(baseR, curve.specColor[0], spec);
  const finalG = lerp(baseG, curve.specColor[1], spec);
  const finalB = lerp(baseB, curve.specColor[2], spec);

  return [
    Math.round(Math.max(0, Math.min(255, lerp(r, finalR, paintMask)))),
    Math.round(Math.max(0, Math.min(255, lerp(g, finalG, paintMask)))),
    Math.round(Math.max(0, Math.min(255, lerp(b, finalB, paintMask)))),
  ];
}

/**
 * Applies the automotive clearcoat paint shader in-place over an RGBA Uint8ClampedArray.
 */
export function applyAutomotivePaintToBuffer(
  data: Uint8ClampedArray,
  width: number,
  height: number,
  paintId: string,
  modelId: TeslaModelId,
  profile: VehiclePaintViewProfile
): void {
  if (!PAINT_CURVES[paintId]) return;
  const invW = width > 1 ? 1 / (width - 1) : 0;
  const invH = height > 1 ? 1 / (height - 1) : 0;

  let idx = 0;
  for (let y = 0; y < height; y++) {
    const ny = y * invH;
    for (let x = 0; x < width; x++) {
      const nx = x * invW;
      const [nr, ng, nb] = shadeAutomotivePaintPixel(
        data[idx],
        data[idx + 1],
        data[idx + 2],
        nx,
        ny,
        paintId,
        modelId,
        profile
      );
      data[idx] = nr;
      data[idx + 1] = ng;
      data[idx + 2] = nb;
      idx += 4;
    }
  }
}
