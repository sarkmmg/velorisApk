import React from 'react';
import {
  TeslaModelId,
  TeslaModelPreset,
  TeslaPaintPreset,
  VehicleGear,
} from '../lib/teslaProtocol';
import { PaintedVehicleCanvas } from './PaintedVehicleCanvas';
import modelSHero from '../assets/images/tesla_model_s_hero_1796831182711.jpg';
import model3Hero from '../assets/images/tesla_model_3_hero_1796831183775.jpg';
import modelXHero from '../assets/images/tesla_model_x_hero_1796831186023.jpg';
import modelYHero from '../assets/images/tesla_model_y_hero_1796831186724.jpg';
import cybertruckHero from '../assets/images/tesla_cybertruck_hero_1796831187203.jpg';
import roadsterHero from '../assets/images/tesla_roadster_hero_1796831187895.jpg';

interface TeslaHeroVehicleSvgProps {
  model: TeslaModelPreset;
  paint: TeslaPaintPreset;
  isCharging: boolean;
  chargePortOpen: boolean;
  lightsFlashing: boolean;
  headlightsOn?: boolean;
  fogLightsOn?: boolean;
  taillightsOn?: boolean;
  brakePressed?: boolean;
  hazardsOn: boolean;
  frunkOpen?: boolean;
  trunkOpen?: boolean;
  windowPositionPct?: number;
  mirrorsFolded?: boolean;
  gear?: VehicleGear;
  asleep: boolean;
}

const MODEL_IMAGE_MAP: Record<TeslaModelId, string> = {
  model_s: modelSHero,
  model_3: model3Hero,
  model_x: modelXHero,
  model_y: modelYHero,
  cybertruck: cybertruckHero,
  roadster: roadsterHero,
};

interface ModelOpticalAnchors {
  nearHeadlightX: number;
  nearHeadlightY: number;
  farHeadlightX: number;
  farHeadlightY: number;
  nearFogX: number;
  nearFogY: number;
  farFogX: number;
  farFogY: number;
  rearLampX: number;
  rearLampY: number;
  chmslX: number;
  chmslY: number;
  rearPortX: number;
  rearPortY: number;
  frunkPivotX: number;
  frunkPivotY: number;
  frunkTipX: number;
  frunkTipY: number;
  trunkPivotX: number;
  trunkPivotY: number;
  trunkTipX: number;
  trunkTipY: number;
  mirrorX: number;
  mirrorY: number;
  windowFrontX: number;
  windowTopY: number;
  windowWidth: number;
  windowHeight: number;
}

/**
 * Calibrated optical & mechanical anchor points (viewBox 0..380 x 0..214) for every Tesla model.
 */
const MODEL_ANCHORS: Record<TeslaModelId, ModelOpticalAnchors> = {
  model_y: {
    nearHeadlightX: 112,
    nearHeadlightY: 110,
    farHeadlightX: 52,
    farHeadlightY: 109,
    nearFogX: 102,
    nearFogY: 136,
    farFogX: 50,
    farFogY: 132,
    rearLampX: 334,
    rearLampY: 96,
    chmslX: 294,
    chmslY: 68,
    rearPortX: 326,
    rearPortY: 98,
    frunkPivotX: 146,
    frunkPivotY: 88,
    frunkTipX: 60,
    frunkTipY: 104,
    trunkPivotX: 294,
    trunkPivotY: 64,
    trunkTipX: 338,
    trunkTipY: 90,
    mirrorX: 178,
    mirrorY: 91,
    windowFrontX: 186,
    windowTopY: 69,
    windowWidth: 92,
    windowHeight: 24,
  },
  model_3: {
    nearHeadlightX: 104,
    nearHeadlightY: 116,
    farHeadlightX: 48,
    farHeadlightY: 114,
    nearFogX: 95,
    nearFogY: 140,
    farFogX: 46,
    farFogY: 136,
    rearLampX: 336,
    rearLampY: 100,
    chmslX: 296,
    chmslY: 74,
    rearPortX: 330,
    rearPortY: 102,
    frunkPivotX: 148,
    frunkPivotY: 94,
    frunkTipX: 58,
    frunkTipY: 112,
    trunkPivotX: 300,
    trunkPivotY: 74,
    trunkTipX: 342,
    trunkTipY: 96,
    mirrorX: 176,
    mirrorY: 96,
    windowFrontX: 184,
    windowTopY: 76,
    windowWidth: 94,
    windowHeight: 21,
  },
  model_s: {
    nearHeadlightX: 108,
    nearHeadlightY: 116,
    farHeadlightX: 46,
    farHeadlightY: 114,
    nearFogX: 98,
    nearFogY: 140,
    farFogX: 45,
    farFogY: 136,
    rearLampX: 338,
    rearLampY: 101,
    chmslX: 298,
    chmslY: 75,
    rearPortX: 332,
    rearPortY: 102,
    frunkPivotX: 150,
    frunkPivotY: 94,
    frunkTipX: 54,
    frunkTipY: 112,
    trunkPivotX: 298,
    trunkPivotY: 74,
    trunkTipX: 344,
    trunkTipY: 96,
    mirrorX: 178,
    mirrorY: 96,
    windowFrontX: 186,
    windowTopY: 76,
    windowWidth: 96,
    windowHeight: 20,
  },
  model_x: {
    nearHeadlightX: 112,
    nearHeadlightY: 108,
    farHeadlightX: 52,
    farHeadlightY: 108,
    nearFogX: 102,
    nearFogY: 134,
    farFogX: 50,
    farFogY: 131,
    rearLampX: 334,
    rearLampY: 96,
    chmslX: 294,
    chmslY: 66,
    rearPortX: 328,
    rearPortY: 98,
    frunkPivotX: 148,
    frunkPivotY: 86,
    frunkTipX: 60,
    frunkTipY: 104,
    trunkPivotX: 294,
    trunkPivotY: 63,
    trunkTipX: 338,
    trunkTipY: 90,
    mirrorX: 178,
    mirrorY: 90,
    windowFrontX: 186,
    windowTopY: 67,
    windowWidth: 94,
    windowHeight: 24,
  },
  cybertruck: {
    nearHeadlightX: 102,
    nearHeadlightY: 100,
    farHeadlightX: 42,
    farHeadlightY: 99,
    nearFogX: 98,
    nearFogY: 126,
    farFogX: 44,
    farFogY: 123,
    rearLampX: 328,
    rearLampY: 104,
    chmslX: 256,
    chmslY: 68,
    rearPortX: 322,
    rearPortY: 106,
    frunkPivotX: 134,
    frunkPivotY: 82,
    frunkTipX: 48,
    frunkTipY: 97,
    trunkPivotX: 266,
    trunkPivotY: 72,
    trunkTipX: 334,
    trunkTipY: 96,
    mirrorX: 162,
    mirrorY: 92,
    windowFrontX: 170,
    windowTopY: 68,
    windowWidth: 94,
    windowHeight: 24,
  },
  roadster: {
    nearHeadlightX: 118,
    nearHeadlightY: 118,
    farHeadlightX: 56,
    farHeadlightY: 116,
    nearFogX: 108,
    nearFogY: 140,
    farFogX: 54,
    farFogY: 136,
    rearLampX: 336,
    rearLampY: 102,
    chmslX: 290,
    chmslY: 80,
    rearPortX: 330,
    rearPortY: 104,
    frunkPivotX: 152,
    frunkPivotY: 98,
    frunkTipX: 66,
    frunkTipY: 114,
    trunkPivotX: 294,
    trunkPivotY: 80,
    trunkTipX: 340,
    trunkTipY: 98,
    mirrorX: 184,
    mirrorY: 98,
    windowFrontX: 192,
    windowTopY: 82,
    windowWidth: 74,
    windowHeight: 18,
  },
};

export const TeslaHeroVehicleSvg: React.FC<TeslaHeroVehicleSvgProps> = ({
  model,
  paint,
  isCharging,
  chargePortOpen,
  lightsFlashing,
  headlightsOn = false,
  fogLightsOn = false,
  taillightsOn = false,
  brakePressed = false,
  hazardsOn,
  frunkOpen = false,
  trunkOpen = false,
  windowPositionPct = 0,
  mirrorsFolded = false,
  gear = 'P',
  asleep,
}) => {
  const imageSrc = MODEL_IMAGE_MAP[model.id] ?? modelYHero;
  const a = MODEL_ANCHORS[model.id] ?? MODEL_ANCHORS.model_y;

  const beamsActive = headlightsOn || lightsFlashing;
  const highBeamIntensity = lightsFlashing ? 1 : 0.84;
  const tailActive = taillightsOn || headlightsOn || brakePressed;
  const clampedWindow = Math.min(100, Math.max(0, Math.round(windowPositionPct)));
  const windowDropPx = (clampedWindow / 100) * (a.windowHeight - 4);
  const driveHazardAlert = (gear === 'D' || gear === 'R') && (frunkOpen || trunkOpen || chargePortOpen);

  return (
    <div
      data-testid="vehicle-hero-stage"
      data-headlights={beamsActive ? 'on' : 'off'}
      data-fog={fogLightsOn ? 'on' : 'off'}
      data-brake={brakePressed ? 'on' : 'off'}
      data-frunk={frunkOpen ? 'open' : 'closed'}
      data-trunk={trunkOpen ? 'open' : 'closed'}
      data-windows={clampedWindow}
      data-mirrors={mirrorsFolded ? 'folded' : 'unfolded'}
      data-gear={gear}
      className="relative w-full aspect-[16/9] overflow-hidden rounded-xl bg-black select-none"
    >
      {/* Ambient studio + live headlight/brake floor bounce glow */}
      <div
        className="pointer-events-none absolute inset-0 transition-all duration-500"
        style={{
          background: isCharging
            ? 'radial-gradient(ellipse 72% 48% at 52% 68%, rgba(16, 185, 129, 0.22), transparent 72%)'
            : brakePressed
            ? 'radial-gradient(ellipse 52% 42% at 86% 62%, rgba(239, 68, 68, 0.30), transparent 70%)'
            : beamsActive
            ? 'radial-gradient(ellipse 68% 48% at 24% 66%, rgba(224, 242, 254, 0.18), transparent 72%)'
            : 'radial-gradient(ellipse 65% 42% at 50% 60%, rgba(255, 255, 255, 0.06), transparent 70%)',
        }}
      />

      {/* Photorealistic 3/4 Studio Render with Body-Only Metallic Clearcoat Paint Shader */}
      <PaintedVehicleCanvas
        src={imageSrc}
        alt={`${model.name} ${paint.nameEn} studio view`}
        paintId={paint.id}
        modelId={model.id}
        profile="hero_34"
        className="relative z-10 h-full w-full object-cover object-center transition-all duration-300"
        style={{
          filter: asleep ? 'brightness(0.68)' : undefined,
          transform: 'scale(1.06)',
        }}
      />

      {/* Subtle Tesla Gear & Mechanical Telemetry Pill (top-left) */}
      <div className="pointer-events-none absolute top-2 left-2.5 z-30 flex items-center gap-1.5">
        <span
          className={`inline-flex items-center gap-1 rounded-lg border px-2 py-0.5 text-[10px] font-mono font-bold backdrop-blur-md transition-colors ${
            driveHazardAlert
              ? 'border-red-500/80 bg-red-950/80 text-red-200 animate-pulse'
              : gear === 'D' || gear === 'R'
              ? 'border-sky-400/60 bg-sky-950/75 text-sky-200'
              : 'border-white/15 bg-black/70 text-zinc-200'
          }`}
        >
          <span>{gear}</span>
        </span>
        {clampedWindow > 0 && (
          <span className="rounded-lg border border-sky-400/45 bg-black/75 px-1.5 py-0.5 text-[9.5px] font-mono text-sky-300 backdrop-blur-md tabular-nums">
            WIN {clampedWindow}%
          </span>
        )}
        {mirrorsFolded && (
          <span className="rounded-lg border border-amber-400/45 bg-black/75 px-1.5 py-0.5 text-[9.5px] font-mono text-amber-300 backdrop-blur-md">
            MIRRORS FOLD
          </span>
        )}
      </div>

      {/* Ultra-Realistic Multi-Layer Optical Lighting & Mechanical Animation Layer */}
      <svg
        viewBox="0 0 380 214"
        className="pointer-events-none absolute inset-0 z-20 h-full w-full"
        aria-hidden="true"
      >
        <defs>
          {/* Optical Blur Filters for True Photorealistic Light Dispersion */}
          <filter id="s3xyBloomSoft" x="-50%" y="-50%" width="200%" height="200%">
            <feGaussianBlur stdDeviation="5.5" />
          </filter>
          <filter id="s3xyBloomTight" x="-40%" y="-40%" width="180%" height="180%">
            <feGaussianBlur stdDeviation="2.2" />
          </filter>
          <filter id="s3xyBeamScatter" x="-30%" y="-40%" width="160%" height="180%">
            <feGaussianBlur stdDeviation="7.5" />
          </filter>

          {/* Dual-Projector Volumetric Headlight Cone (Cool Xenon Core -> Ice Dispersion) */}
          <linearGradient id="s3xyVolumetricBeam" x1="1" y1="0.45" x2="0" y2="0.62">
            <stop offset="0%" stopColor="#ffffff" stopOpacity="0.92" />
            <stop offset="22%" stopColor="#e0f2fe" stopOpacity="0.56" />
            <stop offset="58%" stopColor="#7dd3fc" stopOpacity="0.20" />
            <stop offset="100%" stopColor="#38bdf8" stopOpacity="0" />
          </linearGradient>

          {/* Ground Asphalt Reflection Wash from Headlights */}
          <radialGradient id="s3xyRoadWash" cx="72%" cy="46%" r="65%">
            <stop offset="0%" stopColor="#e0f2fe" stopOpacity="0.46" />
            <stop offset="48%" stopColor="#7dd3fc" stopOpacity="0.18" />
            <stop offset="100%" stopColor="#38bdf8" stopOpacity="0" />
          </radialGradient>

          {/* Warm/Ice Wide-Angle Fog Beam */}
          <linearGradient id="s3xyFogBeam" x1="1" y1="0.5" x2="0" y2="0.65">
            <stop offset="0%" stopColor="#fef9c3" stopOpacity="0.88" />
            <stop offset="36%" stopColor="#fde68a" stopOpacity="0.38" />
            <stop offset="100%" stopColor="#bae6fd" stopOpacity="0" />
          </linearGradient>

          {/* Rear Crimson Taillight & High-Intensity Brake Stop Bloom */}
          <radialGradient id="s3xyBrakeBloom" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#ff6b6b" stopOpacity="1" />
            <stop offset="32%" stopColor="#ef4444" stopOpacity="0.82" />
            <stop offset="68%" stopColor="#dc2626" stopOpacity="0.30" />
            <stop offset="100%" stopColor="#991b1b" stopOpacity="0" />
          </radialGradient>

          <radialGradient id="s3xyTailGlow" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#ff4d4d" stopOpacity="0.92" />
            <stop offset="50%" stopColor="#dc2626" stopOpacity="0.42" />
            <stop offset="100%" stopColor="#7f1d1d" stopOpacity="0" />
          </radialGradient>

          <radialGradient id="tmFxHazardGlow" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#fde047" stopOpacity="0.98" />
            <stop offset="42%" stopColor="#f59e0b" stopOpacity="0.65" />
            <stop offset="100%" stopColor="#d97706" stopOpacity="0" />
          </radialGradient>

          <radialGradient id="tmFxPortGlow" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor={isCharging ? '#34d399' : '#fbbf24'} stopOpacity="0.95" />
            <stop offset="55%" stopColor={isCharging ? '#10b981' : '#f59e0b'} stopOpacity="0.35" />
            <stop offset="100%" stopColor="#10b981" stopOpacity="0" />
          </radialGradient>

          <linearGradient id="tmFxCableGrad" x1="1" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#6ee7b7" />
            <stop offset="55%" stopColor="#10b981" />
            <stop offset="100%" stopColor="#059669" stopOpacity="0.2" />
          </linearGradient>

          {/* Interior Cargo Bay LED Glow when Frunk or Trunk opens */}
          <linearGradient id="s3xyCargoInteriorGlow" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#fef3c7" stopOpacity="0.72" />
            <stop offset="55%" stopColor="#38bdf8" stopOpacity="0.28" />
            <stop offset="100%" stopColor="#0f172a" stopOpacity="0" />
          </linearGradient>

          <linearGradient id="s3xyPanelEdgeGrad" x1="0" y1="0" x2="1" y2="0">
            <stop offset="0%" stopColor="#ffffff" stopOpacity="0.88" />
            <stop offset="55%" stopColor={paint.highlightHex} stopOpacity="0.72" />
            <stop offset="100%" stopColor="#ffffff" stopOpacity="0.35" />
          </linearGradient>
        </defs>

        {/* 1. Charging Orbital Energy Rings & Illuminated Energy Cable */}
        {isCharging && (
          <g>
            <ellipse
              cx="192"
              cy="176"
              rx="172"
              ry="26"
              fill="none"
              stroke="#10b981"
              strokeOpacity="0.72"
              strokeWidth="2.2"
              className="animate-pulse"
            />
            <ellipse
              cx="192"
              cy="176"
              rx="150"
              ry="19"
              fill="none"
              stroke="#34d399"
              strokeOpacity="0.35"
              strokeWidth="1.2"
            />
            <path
              d={`M ${a.rearPortX} ${a.rearPortY} C ${a.rearPortX + 22} ${
                a.rearPortY + 34
              }, ${a.rearPortX + 8} 178, 250 194`}
              fill="none"
              stroke="url(#tmFxCableGrad)"
              strokeWidth="2.8"
              strokeLinecap="round"
            />
            <circle cx="250" cy="194" r="3" fill="#6ee7b7" className="animate-pulse" />
          </g>
        )}

        {/* 2. Rear-Left Charge Port LED Halo */}
        {(chargePortOpen || isCharging) && (
          <g>
            <circle
              cx={a.rearPortX}
              cy={a.rearPortY}
              r="14"
              fill="url(#tmFxPortGlow)"
              className="animate-pulse"
            />
            <circle
              cx={a.rearPortX}
              cy={a.rearPortY}
              r="3"
              fill={isCharging ? '#6ee7b7' : '#fde047'}
            />
          </g>
        )}

        {/* 3. MULTI-LAYER VOLUMETRIC DUAL-PROJECTOR HEADLIGHTS (Telemetry + Flash) */}
        <g
          style={{
            opacity: beamsActive ? highBeamIntensity : 0,
            transition: 'opacity 260ms cubic-bezier(0.22, 1, 0.36, 1)',
            mixBlendMode: 'screen',
          }}
        >
          {/* Road Surface Light Pool Reflection */}
          <ellipse
            cx={a.nearHeadlightX - 72}
            cy="176"
            rx="94"
            ry="20"
            fill="url(#s3xyRoadWash)"
            filter="url(#s3xyBeamScatter)"
          />

          {/* Near-side primary optical projector beam */}
          <path
            d={`M ${a.nearHeadlightX} ${a.nearHeadlightY - 3} L 0 ${
              a.nearHeadlightY - 32
            } L 0 ${a.nearHeadlightY + 58} L ${a.nearHeadlightX} ${a.nearHeadlightY + 5} Z`}
            fill="url(#s3xyVolumetricBeam)"
            filter="url(#s3xyBeamScatter)"
          />

          {/* Far-side secondary optical projector beam */}
          <path
            d={`M ${a.farHeadlightX} ${a.farHeadlightY - 2} L 0 ${
              a.farHeadlightY - 24
            } L 0 ${a.farHeadlightY + 42} L ${a.farHeadlightX} ${a.farHeadlightY + 4} Z`}
            fill="url(#s3xyVolumetricBeam)"
            opacity="0.78"
            filter="url(#s3xyBeamScatter)"
          />

          {/* Crisp Projector Housing Core & Fresnel Lens Starburst (Near Lamp) */}
          <ellipse
            cx={a.nearHeadlightX}
            cy={a.nearHeadlightY}
            rx="16"
            ry="6.5"
            fill="#e0f2fe"
            filter="url(#s3xyBloomSoft)"
          />
          <ellipse
            cx={a.nearHeadlightX}
            cy={a.nearHeadlightY}
            rx="8.5"
            ry="3.2"
            fill="#ffffff"
            filter="url(#s3xyBloomTight)"
          />
          {/* Horizontal Anamorphic Optical Lens Flare Streak */}
          <line
            x1={a.nearHeadlightX - 28}
            y1={a.nearHeadlightY}
            x2={a.nearHeadlightX + 18}
            y2={a.nearHeadlightY}
            stroke="#bae6fd"
            strokeWidth="1.2"
            strokeOpacity="0.85"
            filter="url(#s3xyBloomTight)"
          />
          {/* Far-side LED Housing Bloom */}
          <ellipse
            cx={a.farHeadlightX}
            cy={a.farHeadlightY}
            rx="10"
            ry="4.5"
            fill="#e0f2fe"
            filter="url(#s3xyBloomSoft)"
          />
          <ellipse cx={a.farHeadlightX} cy={a.farHeadlightY} rx="5" ry="2.2" fill="#ffffff" />
        </g>

        {/* 4. LOW WIDE FRONT FOG LIGHTS (Telemetry-Driven) */}
        <g
          style={{
            opacity: fogLightsOn ? 1 : 0,
            transition: 'opacity 280ms ease-out',
            mixBlendMode: 'screen',
          }}
        >
          <path
            d={`M ${a.nearFogX} ${a.nearFogY - 2} L 0 ${a.nearFogY + 4} L 0 ${
              a.nearFogY + 48
            } L ${a.nearFogX} ${a.nearFogY + 5} Z`}
            fill="url(#s3xyFogBeam)"
            filter="url(#s3xyBeamScatter)"
          />
          <path
            d={`M ${a.farFogX} ${a.farFogY - 2} L 0 ${a.farFogY + 6} L 0 ${
              a.farFogY + 38
            } L ${a.farFogX} ${a.farFogY + 4} Z`}
            fill="url(#s3xyFogBeam)"
            opacity="0.72"
            filter="url(#s3xyBeamScatter)"
          />
          <ellipse
            cx={a.nearFogX}
            cy={a.nearFogY}
            rx="8"
            ry="3.5"
            fill="#fef08a"
            filter="url(#s3xyBloomTight)"
          />
          <ellipse cx={a.nearFogX} cy={a.nearFogY} rx="4" ry="1.8" fill="#ffffff" />
          <ellipse
            cx={a.farFogX}
            cy={a.farFogY}
            rx="5.5"
            ry="2.6"
            fill="#fef08a"
            filter="url(#s3xyBloomTight)"
          />
        </g>

        {/* 5. REAR TAILLIGHTS (Running Crimson Blade) */}
        <g
          style={{
            opacity: tailActive ? 1 : 0,
            transition: 'opacity 240ms ease-out',
            mixBlendMode: 'screen',
          }}
        >
          <ellipse
            cx={a.rearLampX}
            cy={a.rearLampY}
            rx="16"
            ry="9"
            fill="url(#s3xyTailGlow)"
            filter="url(#s3xyBloomTight)"
          />
          <path
            d={`M ${a.rearLampX - 10} ${a.rearLampY + 2} Q ${a.rearLampX} ${
              a.rearLampY - 4
            } ${a.rearLampX + 11} ${a.rearLampY + 1}`}
            fill="none"
            stroke="#ff3b30"
            strokeWidth="2.4"
            strokeLinecap="round"
            filter="url(#s3xyBloomTight)"
          />
        </g>

        {/* 6. HIGH-INTENSITY BRAKE LIGHTS + CHMSL THIRD STOP BAR + GROUND SPILL */}
        <g
          style={{
            opacity: brakePressed ? 1 : 0,
            transition: 'opacity 140ms ease-out',
            mixBlendMode: 'screen',
          }}
        >
          {/* Intense Crimson Rear Stop Lamp Bloom */}
          <ellipse
            cx={a.rearLampX}
            cy={a.rearLampY}
            rx="28"
            ry="17"
            fill="url(#s3xyBrakeBloom)"
            filter="url(#s3xyBloomSoft)"
          />
          <ellipse
            cx={a.rearLampX}
            cy={a.rearLampY}
            rx="10"
            ry="4.5"
            fill="#ff9999"
            filter="url(#s3xyBloomTight)"
          />
          {/* Third High-Mount Center Brake Bar (CHMSL) */}
          <line
            x1={a.chmslX - 11}
            y1={a.chmslY}
            x2={a.chmslX + 11}
            y2={a.chmslY + 2}
            stroke="#ff2d3a"
            strokeWidth="4.2"
            strokeLinecap="round"
            filter="url(#s3xyBloomSoft)"
          />
          <line
            x1={a.chmslX - 9}
            y1={a.chmslY}
            x2={a.chmslX + 9}
            y2={a.chmslY + 2}
            stroke="#fecaca"
            strokeWidth="1.8"
            strokeLinecap="round"
          />
          {/* Crimson Brake Light Floor Reflection */}
          <ellipse
            cx={a.rearLampX + 10}
            cy="168"
            rx="44"
            ry="14"
            fill="#dc2626"
            fillOpacity="0.34"
            filter="url(#s3xyBeamScatter)"
          />
        </g>

        {/* 7. SYNCHRONIZED AMBER HAZARD / TURN SIGNAL PULSES */}
        {hazardsOn && (
          <g className="animate-pulse" style={{ mixBlendMode: 'screen' }}>
            <circle
              cx={a.nearHeadlightX - 4}
              cy={a.nearHeadlightY + 3}
              r="22"
              fill="url(#tmFxHazardGlow)"
              filter="url(#s3xyBloomTight)"
            />
            <circle
              cx={a.farHeadlightX}
              cy={a.farHeadlightY + 2}
              r="14"
              fill="url(#tmFxHazardGlow)"
            />
            <circle
              cx={a.rearLampX + 2}
              cy={a.rearLampY + 3}
              r="22"
              fill="url(#tmFxHazardGlow)"
              filter="url(#s3xyBloomTight)"
            />
          </g>
        )}

        {/* 8. ANIMATED SIDE-WINDOW GLASS LOWERING / RAISING (0%..100%) */}
        <g
          style={{
            opacity: clampedWindow > 0 ? 1 : 0,
            transition: 'opacity 280ms ease',
          }}
        >
          {/* Open dark cabin air gap at top of window frame */}
          <rect
            x={a.windowFrontX}
            y={a.windowTopY}
            width={a.windowWidth}
            height={windowDropPx}
            rx="4"
            fill="#020617"
            fillOpacity="0.72"
            style={{ transition: 'height 380ms cubic-bezier(0.22, 1, 0.36, 1)' }}
          />
          {/* Translucent sliding glass top-edge specular reflection */}
          <line
            x1={a.windowFrontX + 3}
            y1={a.windowTopY + windowDropPx}
            x2={a.windowFrontX + a.windowWidth - 3}
            y2={a.windowTopY + windowDropPx}
            stroke="#7dd3fc"
            strokeWidth="1.6"
            strokeOpacity="0.88"
            strokeLinecap="round"
            style={{ transition: 'all 380ms cubic-bezier(0.22, 1, 0.36, 1)' }}
          />
        </g>

        {/* 9. SIDE MIRROR FOLD / UNFOLD MECHANICAL ANIMATION */}
        <g
          style={{
            transformOrigin: `${a.mirrorX}px ${a.mirrorY}px`,
            transform: mirrorsFolded ? 'scaleX(0.42) translateX(6px)' : 'scaleX(1)',
            transition: 'transform 420ms cubic-bezier(0.22, 1, 0.36, 1)',
          }}
        >
          <ellipse
            cx={a.mirrorX}
            cy={a.mirrorY}
            rx="10"
            ry="4.5"
            fill={mirrorsFolded ? '#fbbf24' : '#38bdf8'}
            fillOpacity={mirrorsFolded ? '0.32' : '0.10'}
            stroke={mirrorsFolded ? '#fbbf24' : '#94a3b8'}
            strokeOpacity={mirrorsFolded ? '0.85' : '0.28'}
            strokeWidth="1.1"
          />
        </g>

        {/* 10. ANIMATED FRUNK (FRONT HOOD) LIFT & CARGO BAY INTERIOR ILLUMINATION */}
        <g
          style={{
            opacity: frunkOpen ? 1 : 0,
            transition: 'opacity 320ms ease',
          }}
        >
          {/* Warm-white interior frunk cargo bay glow */}
          <path
            d={`M ${a.frunkPivotX} ${a.frunkPivotY} L ${a.frunkTipX + 8} ${
              a.frunkTipY - 24
            } L ${a.frunkTipX + 4} ${a.frunkTipY + 4} L ${a.frunkPivotX - 8} ${
              a.frunkPivotY + 12
            } Z`}
            fill="url(#s3xyCargoInteriorGlow)"
          />
          {/* Hinged Front Hood Leaf Lifting Smoothly */}
          <path
            d={`M ${a.frunkPivotX} ${a.frunkPivotY} Q ${(a.frunkPivotX + a.frunkTipX) / 2} ${
              a.frunkPivotY - 18
            } ${a.frunkTipX + 8} ${a.frunkTipY - 26}`}
            fill="none"
            stroke="url(#s3xyPanelEdgeGrad)"
            strokeWidth="3.2"
            strokeLinecap="round"
            style={{
              transformOrigin: `${a.frunkPivotX}px ${a.frunkPivotY}px`,
              transform: frunkOpen ? 'rotate(0deg)' : 'rotate(-24deg)',
              transition: 'transform 520ms cubic-bezier(0.22, 1, 0.36, 1)',
            }}
          />
          {/* Hydraulic strut detail */}
          <line
            x1={a.frunkPivotX - 24}
            y1={a.frunkPivotY + 8}
            x2={a.frunkPivotX - 36}
            y2={a.frunkPivotY - 11}
            stroke="#cbd5e1"
            strokeWidth="1.2"
            strokeOpacity="0.8"
          />
        </g>

        {/* 11. ANIMATED REAR TRUNK LIFTGATE ELEVATION & CARGO BAY GLOW */}
        <g
          style={{
            opacity: trunkOpen ? 1 : 0,
            transition: 'opacity 320ms ease',
          }}
        >
          {/* Illuminated rear cargo bay */}
          <path
            d={`M ${a.trunkPivotX} ${a.trunkPivotY} L ${a.trunkTipX + 12} ${
              a.trunkTipY - 34
            } L ${a.trunkTipX - 2} ${a.trunkTipY + 4} L ${a.trunkPivotX + 6} ${
              a.trunkPivotY + 16
            } Z`}
            fill="url(#s3xyCargoInteriorGlow)"
          />
          {/* Lifted Rear Liftgate Silhouette Edge */}
          <path
            d={`M ${a.trunkPivotX} ${a.trunkPivotY} Q ${(a.trunkPivotX + a.trunkTipX) / 2 + 10} ${
              a.trunkPivotY - 16
            } ${a.trunkTipX + 14} ${a.trunkTipY - 34}`}
            fill="none"
            stroke="url(#s3xyPanelEdgeGrad)"
            strokeWidth="3.2"
            strokeLinecap="round"
            style={{
              transformOrigin: `${a.trunkPivotX}px ${a.trunkPivotY}px`,
              transform: trunkOpen ? 'rotate(0deg)' : 'rotate(30deg)',
              transition: 'transform 540ms cubic-bezier(0.22, 1, 0.36, 1)',
            }}
          />
          {/* Dual rear strut indicator */}
          <line
            x1={a.trunkPivotX + 18}
            y1={a.trunkPivotY + 16}
            x2={a.trunkPivotX + 30}
            y2={a.trunkPivotY - 6}
            stroke="#cbd5e1"
            strokeWidth="1.2"
            strokeOpacity="0.82"
          />
        </g>
      </svg>

      {/* Seamless Dark Studio Edge Vignette so image melts into obsidian card */}
      <div
        className="pointer-events-none absolute inset-0 z-20"
        style={{
          background:
            'radial-gradient(ellipse 84% 80% at 50% 54%, transparent 56%, rgba(9, 9, 11, 0.92) 100%)',
        }}
      />
    </div>
  );
};
