import React from 'react';
import { TeslaModelId, TeslaModelPreset, TeslaPaintPreset } from '../lib/teslaProtocol';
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
  hazardsOn: boolean;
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

/**
 * Calibrated anchor points (in SVG viewBox 0..380 x 0..214) for each photorealistic
 * 3/4 studio render so headlights, rear charge port, and hazard glows sit precisely
 * on the actual lamps & charge port of every model.
 */
const MODEL_ANCHORS: Record<
  TeslaModelId,
  {
    frontLampX: number;
    frontLampY: number;
    rearPortX: number;
    rearPortY: number;
  }
> = {
  model_y: { frontLampX: 112, frontLampY: 108, rearPortX: 332, rearPortY: 96 },
  model_3: { frontLampX: 102, frontLampY: 114, rearPortX: 336, rearPortY: 100 },
  model_s: { frontLampX: 108, frontLampY: 114, rearPortX: 338, rearPortY: 100 },
  model_x: { frontLampX: 112, frontLampY: 108, rearPortX: 334, rearPortY: 98 },
  cybertruck: { frontLampX: 102, frontLampY: 100, rearPortX: 326, rearPortY: 106 },
  roadster: { frontLampX: 118, frontLampY: 116, rearPortX: 336, rearPortY: 102 },
};

export const TeslaHeroVehicleSvg: React.FC<TeslaHeroVehicleSvgProps> = ({
  model,
  paint,
  isCharging,
  chargePortOpen,
  lightsFlashing,
  hazardsOn,
  asleep,
}) => {
  const imageSrc = MODEL_IMAGE_MAP[model.id] ?? modelYHero;
  const anchors = MODEL_ANCHORS[model.id] ?? MODEL_ANCHORS.model_y;

  return (
    <div className="relative w-full aspect-[16/9] overflow-hidden rounded-xl bg-black select-none">
      {/* Ambient studio glow behind vehicle */}
      <div
        className="pointer-events-none absolute inset-0 transition-opacity duration-500"
        style={{
          background: isCharging
            ? 'radial-gradient(ellipse 72% 48% at 52% 68%, rgba(16, 185, 129, 0.22), transparent 72%)'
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

      {/* Interactive Visual Effects Layer (Charging Halo, Cable, Headlight Beams, Hazards) */}
      <svg
        viewBox="0 0 380 214"
        className="pointer-events-none absolute inset-0 z-20 h-full w-full"
        aria-hidden="true"
      >
        <defs>
          <radialGradient id="tmFxHeadlightBeam" cx="0%" cy="50%" r="100%">
            <stop offset="0%" stopColor="#ffffff" stopOpacity="0.95" />
            <stop offset="35%" stopColor="#bae6fd" stopOpacity="0.48" />
            <stop offset="100%" stopColor="#bae6fd" stopOpacity="0" />
          </radialGradient>

          <radialGradient id="tmFxHazardGlow" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#fbbf24" stopOpacity="0.92" />
            <stop offset="50%" stopColor="#f59e0b" stopOpacity="0.42" />
            <stop offset="100%" stopColor="#f59e0b" stopOpacity="0" />
          </radialGradient>

          <radialGradient id="tmFxPortGlow" cx="50%" cy="50%" r="50%">
            <stop
              offset="0%"
              stopColor={isCharging ? '#34d399' : '#fbbf24'}
              stopOpacity="0.95"
            />
            <stop
              offset="55%"
              stopColor={isCharging ? '#10b981' : '#f59e0b'}
              stopOpacity="0.35"
            />
            <stop offset="100%" stopColor="#10b981" stopOpacity="0" />
          </radialGradient>

          <linearGradient id="tmFxCableGrad" x1="1" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#6ee7b7" />
            <stop offset="55%" stopColor="#10b981" />
            <stop offset="100%" stopColor="#059669" stopOpacity="0.2" />
          </linearGradient>
        </defs>

        {/* Charging Orbital Energy Rings & Illuminated Energy Cable */}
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
              d={`M ${anchors.rearPortX} ${anchors.rearPortY} C ${anchors.rearPortX + 22} ${
                anchors.rearPortY + 34
              }, ${anchors.rearPortX + 8} 178, 250 194`}
              fill="none"
              stroke="url(#tmFxCableGrad)"
              strokeWidth="2.8"
              strokeLinecap="round"
            />
            <circle cx="250" cy="194" r="3" fill="#6ee7b7" className="animate-pulse" />
          </g>
        )}

        {/* Rear-left Charge Port LED Halo */}
        {(chargePortOpen || isCharging) && (
          <g>
            <circle
              cx={anchors.rearPortX}
              cy={anchors.rearPortY}
              r="14"
              fill="url(#tmFxPortGlow)"
              className="animate-pulse"
            />
            <circle
              cx={anchors.rearPortX}
              cy={anchors.rearPortY}
              r="3"
              fill={isCharging ? '#6ee7b7' : '#fde047'}
            />
          </g>
        )}

        {/* Volumetric Headlight Flash Beams */}
        {lightsFlashing && (
          <g>
            <polygon
              points={`${anchors.frontLampX},${anchors.frontLampY} 0,${
                anchors.frontLampY - 46
              } 0,${anchors.frontLampY + 46}`}
              fill="url(#tmFxHeadlightBeam)"
            />
            <ellipse
              cx={anchors.frontLampX}
              cy={anchors.frontLampY}
              rx="22"
              ry="11"
              fill="#ffffff"
              opacity="0.78"
            />
          </g>
        )}

        {/* Pulsing Hazard Blinker Halos */}
        {hazardsOn && (
          <g className="animate-pulse">
            <circle
              cx={anchors.frontLampX - 6}
              cy={anchors.frontLampY + 2}
              r="22"
              fill="url(#tmFxHazardGlow)"
            />
            <circle
              cx={anchors.rearPortX + 4}
              cy={anchors.rearPortY + 2}
              r="20"
              fill="url(#tmFxHazardGlow)"
            />
          </g>
        )}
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
