import React, { useEffect, useRef, useState } from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Dog,
  Fan,
  Flame,
  Power,
  ShieldCheck,
  Snowflake,
  Tent,
  Thermometer,
  Wind,
} from 'lucide-react';
import cabinCutawayImg from '../../assets/images/tesla_climate_cabin_topdown_1796845953971.jpg';
import { AppLocale, STRINGS } from '../../lib/i18n';
import { TeslaPaintPreset, VehicleTelemetryPayload } from '../../lib/teslaProtocol';
import {
  CabinOverheatMode,
  ClimateKeeperMode,
  SeatPosition,
  SimulatorState,
} from './types';

interface ClimateTabProps {
  locale: AppLocale;
  paint: TeslaPaintPreset;
  telemetry: VehicleTelemetryPayload;
  simState: SimulatorState;
  onToggleClimate: () => void;
  onCommitTargetTemp: (tempC: number) => void;
  onCycleSeatHeater: (seat: SeatPosition) => void;
  onToggleSteeringWheel: () => void;
  onToggleDefrost: () => void;
  onToggleBioweapon: () => void;
  onToggleWindows: () => void;
  onSetKeeperMode: (mode: ClimateKeeperMode) => void;
  onSetCabinOverheat: (mode: CabinOverheatMode) => void;
}

const HeatWavesIcon: React.FC<{ active: boolean; level?: number }> = ({
  active,
  level = 0,
}) => {
  const strokeColor =
    level >= 3 ? '#fca5a5' : level === 2 ? '#fdba74' : level === 1 || active ? '#fde68a' : '#e4e4e7';

  return (
    <svg viewBox="0 0 24 20" className="w-3.5 h-3" fill="none" aria-hidden="true">
      <path
        d="M6.5 16C5.2 13.5 7.8 10.5 6.5 8C5.2 5.5 7 4 7 4"
        stroke={strokeColor}
        strokeWidth="2"
        strokeLinecap="round"
      />
      <path
        d="M12 16C10.7 13.5 13.3 10.5 12 8C10.7 5.5 12.5 4 12.5 4"
        stroke={strokeColor}
        strokeWidth="2"
        strokeLinecap="round"
      />
      <path
        d="M17.5 16C16.2 13.5 18.8 10.5 17.5 8C16.2 5.5 18 4 18 4"
        stroke={strokeColor}
        strokeWidth="2"
        strokeLinecap="round"
      />
    </svg>
  );
};

const SteeringHeatIcon: React.FC<{ active: boolean; angleDeg?: number }> = ({
  active,
  angleDeg = 0,
}) => {
  const strokeColor = active ? '#fca5a5' : '#e4e4e7';
  return (
    <svg
      viewBox="0 0 24 24"
      className="w-3.5 h-3.5 transition-transform duration-300 ease-out"
      style={{ transform: `rotate(${angleDeg}deg)` }}
      fill="none"
      aria-hidden="true"
    >
      <circle cx="12" cy="12" r="7.5" stroke={strokeColor} strokeWidth="2" />
      <circle cx="12" cy="12" r="2" fill={strokeColor} />
      <path d="M5 12h5M14 12h5M12 14v5" stroke={strokeColor} strokeWidth="1.9" strokeLinecap="round" />
    </svg>
  );
};

export const ClimateTab: React.FC<ClimateTabProps> = ({
  locale,
  paint,
  telemetry,
  simState,
  onToggleClimate,
  onCommitTargetTemp,
  onCycleSeatHeater,
  onToggleSteeringWheel,
  onToggleDefrost,
  onToggleBioweapon,
  onToggleWindows,
  onSetKeeperMode,
  onSetCabinOverheat,
}) => {
  const t = STRINGS[locale];
  const [draftTemp, setDraftTemp] = useState(simState.targetTempC);
  const debounceRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    setDraftTemp(simState.targetTempC);
  }, [simState.targetTempC]);

  useEffect(() => {
    return () => {
      if (debounceRef.current) clearTimeout(debounceRef.current);
    };
  }, []);

  const scheduleTempSend = (nextTemp: number) => {
    const clamped = Math.min(28, Math.max(16, Math.round(nextTemp * 2) / 2));
    setDraftTemp(clamped);
    if (debounceRef.current) clearTimeout(debounceRef.current);
    debounceRef.current = setTimeout(() => {
      onCommitTargetTemp(clamped);
    }, 600);
  };

  const insideTempValue = telemetry.insideTemp;
  const isAirflowActive = simState.climateOn || simState.defrostOn;
  const isHeating =
    simState.defrostOn ||
    (insideTempValue !== undefined && insideTempValue !== null
      ? draftTemp > insideTempValue + 0.5
      : draftTemp >= 21.5);
  const isCooling = isAirflowActive && !isHeating;
  const airflowPrimary = isHeating ? '#ff6b35' : '#38bdf8';
  const airflowCore = isHeating ? '#fde047' : '#bae6fd';
  const airflowAura = isHeating ? '#e82127' : '#0ea5e9';

  // Exact pixel-verified coordinates locked to the 3:4 cabin cutaway render
  const seatButtons: {
    id: SeatPosition;
    label: string;
    left: string;
    top: string;
  }[] = [
    { id: 'fl', label: 'FL', left: '38%', top: '53.5%' },
    { id: 'fr', label: 'FR', left: '62%', top: '53.5%' },
    { id: 'rl', label: 'RL', left: '36.5%', top: '70.5%' },
    { id: 'rc', label: 'RC', left: '50%', top: '70.5%' },
    { id: 'rr', label: 'RR', left: '63.5%', top: '70.5%' },
  ];

  const overheatModes: { id: CabinOverheatMode; label: string }[] = [
    { id: 'off', label: t.overheatOff },
    { id: 'no_ac', label: t.overheatNoAc },
    { id: 'on', label: t.overheatOn },
  ];

  const paintGlowHex = paint.id === 'quicksilver' ? '#94a3b8' : paint.hex;

  return (
    <div className="space-y-3 pb-6">
      {/* Photorealistic Top-Down Cabin Cutaway Stage */}
      <div className="relative overflow-hidden rounded-[26px] border border-zinc-800/90 bg-black shadow-2xl">
        {/* Top live Interior / Exterior floating telemetry pills */}
        <div className="pointer-events-none absolute top-2.5 left-2.5 right-2.5 z-20 flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5 rounded-full border border-zinc-700/70 bg-black/80 px-2.5 py-1 backdrop-blur-md">
            <Thermometer className="w-3 h-3 text-red-400" />
            <span className="text-[10px] text-zinc-400">{t.insideTemp}</span>
            <span className="text-xs font-mono font-bold text-zinc-100 tabular-nums">
              {telemetry.insideTemp ?? 21}°C
            </span>
          </div>
          <div className="flex items-center gap-1.5 rounded-full border border-zinc-700/70 bg-black/80 px-2.5 py-1 backdrop-blur-md">
            <Snowflake className="w-3 h-3 text-sky-400" />
            <span className="text-[10px] text-zinc-400">{t.outsideTemp}</span>
            <span className="text-xs font-mono font-bold text-zinc-100 tabular-nums">
              {telemetry.outsideTemp ?? 11}°C
            </span>
          </div>
        </div>

        {/* Aspect-locked 3:4 Cabin Cutaway Wrapper — guarantees pixel-exact seat alignment on every viewport */}
        <div className="relative flex w-full items-center justify-center bg-black pt-7 pb-3 select-none">
          {/* Subtle paint-matched studio ambient aura */}
          <div
            className="pointer-events-none absolute inset-0 opacity-20"
            style={{
              background: `radial-gradient(circle at 50% 44%, ${paintGlowHex} 0%, transparent 66%)`,
            }}
          />

          <div className="relative mx-auto w-[238px] aspect-[3/4] shrink-0">
            <img
              src={cabinCutawayImg}
              alt="Tesla cabin top-down climate control visualization"
              draggable={false}
              className="h-full w-full object-cover object-center"
            />

            {/* Continuously Animated Cabin HVAC Airflow Streams when Climate or Defrost is ON */}
            {isAirflowActive && (
              <svg
                viewBox="0 0 240 320"
                data-testid="cabin-airflow-svg"
                data-flow-mode={isHeating ? 'heating' : 'cooling'}
                className="pointer-events-none absolute inset-0 h-full w-full z-10"
                aria-hidden="true"
              >
                <defs>
                  <radialGradient id="cabinThermalAura" cx="50%" cy="48%" r="54%">
                    <stop offset="0%" stopColor={airflowAura} stopOpacity="0.26" />
                    <stop offset="55%" stopColor={airflowPrimary} stopOpacity="0.09" />
                    <stop offset="100%" stopColor={airflowPrimary} stopOpacity="0" />
                  </radialGradient>
                  <radialGradient id="ventEmitterGlow" cx="50%" cy="50%" r="50%">
                    <stop offset="0%" stopColor={airflowPrimary} stopOpacity="0.52" />
                    <stop offset="100%" stopColor={airflowPrimary} stopOpacity="0" />
                  </radialGradient>
                  <linearGradient id="airflowRibbonGrad" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stopColor={airflowPrimary} stopOpacity="0.18" />
                    <stop offset="35%" stopColor={airflowPrimary} stopOpacity="0.82" />
                    <stop offset="72%" stopColor={airflowCore} stopOpacity="0.92" />
                    <stop offset="100%" stopColor={airflowPrimary} stopOpacity="0.12" />
                  </linearGradient>
                  <filter id="airflowSoftGlow" x="-25%" y="-25%" width="150%" height="150%">
                    <feGaussianBlur stdDeviation="2.2" result="blur" />
                    <feMerge>
                      <feMergeNode in="blur" />
                      <feMergeNode in="SourceGraphic" />
                    </feMerge>
                  </filter>
                </defs>

                {/* Atmospheric cabin thermal aura */}
                <rect x="0" y="0" width="240" height="320" fill="url(#cabinThermalAura)" />

                {/* Dashboard vent emitter glow */}
                <ellipse cx="120" cy="108" rx="60" ry="16" fill="url(#ventEmitterGlow)" />

                {/* 6 Symmetric curved HVAC airflow ribbons flowing from front dash vents across cabin */}
                {[
                  { d: 'M 86 108 C 68 148 72 192 86 238', begin: '0s', opacity: 0.92 },
                  { d: 'M 103 108 C 91 154 96 198 103 244', begin: '-0.65s', opacity: 1 },
                  { d: 'M 115 108 C 113 158 113 200 116 246', begin: '-1.3s', opacity: 0.78 },
                  { d: 'M 125 108 C 127 158 127 200 124 246', begin: '-0.35s', opacity: 0.78 },
                  { d: 'M 137 108 C 149 154 144 198 137 244', begin: '-1.0s', opacity: 1 },
                  { d: 'M 154 108 C 172 148 168 192 154 238', begin: '-1.65s', opacity: 0.92 },
                ].map((stream, idx) => (
                  <g key={idx} opacity={stream.opacity} filter="url(#airflowSoftGlow)">
                    <path
                      d={stream.d}
                      fill="none"
                      stroke="url(#airflowRibbonGrad)"
                      strokeWidth="5.2"
                      strokeLinecap="round"
                      strokeDasharray="28 22"
                    >
                      <animate
                        attributeName="stroke-dashoffset"
                        from="50"
                        to="0"
                        dur="2.1s"
                        begin={stream.begin}
                        repeatCount="indefinite"
                      />
                    </path>
                    <path
                      d={stream.d}
                      fill="none"
                      stroke={airflowCore}
                      strokeOpacity="0.82"
                      strokeWidth="1.8"
                      strokeLinecap="round"
                      strokeDasharray="28 22"
                    >
                      <animate
                        attributeName="stroke-dashoffset"
                        from="50"
                        to="0"
                        dur="2.1s"
                        begin={stream.begin}
                        repeatCount="indefinite"
                      />
                    </path>
                  </g>
                ))}

                {/* Front Windshield Max Defrost upward warm waves */}
                {simState.defrostOn && (
                  <g>
                    <ellipse cx="120" cy="86" rx="56" ry="18" fill="#ff7a2f" fillOpacity="0.28" />
                    {[92, 110, 130, 148].map((x, idx) => (
                      <path
                        key={x}
                        d={`M ${x} 105 Q ${x + 4} 89 ${x} 70`}
                        fill="none"
                        stroke="#fed7aa"
                        strokeOpacity="0.88"
                        strokeWidth="2.4"
                        strokeLinecap="round"
                        strokeDasharray="13 11"
                      >
                        <animate
                          attributeName="stroke-dashoffset"
                          from="24"
                          to="0"
                          dur="1.4s"
                          begin={`${-idx * 0.25}s`}
                          repeatCount="indefinite"
                        />
                      </path>
                    ))}
                  </g>
                )}
              </svg>
            )}

            {/* Sleek Steering Wheel Heat Ring positioned cleanly over the steering wheel */}
            <button
              type="button"
              onClick={onToggleSteeringWheel}
              aria-label={t.steeringWheel}
              style={{ left: '38.5%', top: '38.5%' }}
              className="absolute z-30 -translate-x-1/2 -translate-y-1/2 h-9 w-9 flex items-center justify-center cursor-pointer touch-manipulation active:scale-90 transition-transform"
            >
              <span
                className={`h-7 w-7 rounded-full border backdrop-blur-md flex items-center justify-center transition-all ${
                  simState.steeringWheelHeat
                    ? 'border-red-400/90 bg-red-600/50 shadow-[0_0_16px_rgba(239,68,68,0.72)]'
                    : 'border-white/25 bg-black/60 hover:border-white/55'
                }`}
              >
                <SteeringHeatIcon
                  active={simState.steeringWheelHeat}
                  angleDeg={simState.steeringAngleDeg}
                />
              </span>
            </button>

            {/* 5 Refined Translucent Seat Heater Rings aligned dead-center on every seat cushion with 36px touch hit-box */}
            {seatButtons.map((seat) => {
              const lvl = simState.seatHeaters[seat.id];
              const active = lvl > 0;
              return (
                <button
                  key={seat.id}
                  type="button"
                  onClick={() => onCycleSeatHeater(seat.id)}
                  aria-label={`${seat.label} seat heater level ${lvl}`}
                  style={{ left: seat.left, top: seat.top }}
                  className="absolute z-30 -translate-x-1/2 -translate-y-1/2 h-9 w-9 flex items-center justify-center cursor-pointer touch-manipulation active:scale-90 transition-transform"
                >
                  <span
                    className={`h-7 w-7 rounded-full border backdrop-blur-md flex flex-col items-center justify-center transition-all ${
                      active
                        ? 'border-red-400/90 bg-red-600/50 shadow-[0_0_16px_rgba(239,68,68,0.68)]'
                        : 'border-white/25 bg-black/60 hover:border-white/55'
                    }`}
                  >
                    <HeatWavesIcon active={active} level={lvl} />
                    {active && (
                      <div className="flex items-center gap-[2px] -mt-0.5">
                        {[1, 2, 3].map((dot) => (
                          <span
                            key={dot}
                            className={`h-[3px] w-[3px] rounded-full ${
                              lvl >= dot ? 'bg-red-300' : 'bg-white/25'
                            }`}
                          />
                        ))}
                      </div>
                    )}
                  </span>
                </button>
              );
            })}
          </div>

          {/* Bottom gradient fade into the dock */}
          <div
            className="pointer-events-none absolute inset-x-0 bottom-0 h-14"
            style={{
              background:
                'linear-gradient(to top, rgba(18,18,22,0.96) 10%, rgba(18,18,22,0) 100%)',
            }}
          />
        </div>

        {/* Sleek Glass Control Dock directly attached below cabin cutaway */}
        <div className="relative z-20 -mt-2 rounded-t-[24px] border-t border-zinc-800/90 bg-[#121216]/95 px-3 pt-2.5 pb-7 space-y-3.5">
          {/* Drag handle pill */}
          <div className="mx-auto h-1 w-10 rounded-full bg-zinc-700/80" />

          <p className="text-center text-xs font-medium text-zinc-400">
            {t.climateParamTitle}{' '}
            <span className="font-mono text-zinc-200 tabular-nums">{draftTemp.toFixed(0)}°C</span>
          </p>

          {/* Responsive Main Dock Row: Power | < 23.0° > | Vent (zero clipping on narrow mobile) */}
          <div className="grid grid-cols-[54px_minmax(0,1fr)_54px] items-center gap-1">
            <button
              type="button"
              onClick={onToggleClimate}
              className={`flex flex-col items-center gap-1 rounded-2xl py-1 transition-all active:scale-95 ${
                simState.climateOn ? 'text-red-400' : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              <span
                className={`h-9 w-9 rounded-full border flex items-center justify-center transition-colors ${
                  simState.climateOn
                    ? 'border-red-500/80 bg-red-600/20 text-red-400 shadow-[0_0_14px_rgba(220,38,38,0.3)]'
                    : 'border-zinc-700 bg-[#18181d] text-zinc-300'
                }`}
              >
                <Power className="w-4 h-4" />
              </span>
              <span className="text-[10px] font-medium truncate max-w-[52px]">
                {simState.climateOn ? t.overheatOn : t.overheatOff}
              </span>
            </button>

            <div className="flex items-center justify-center gap-1.5 min-w-0">
              <button
                type="button"
                aria-label="Decrease target temperature"
                onClick={() => scheduleTempSend(draftTemp - 0.5)}
                className="h-8 w-8 shrink-0 rounded-full border border-zinc-800 bg-[#18181d] flex items-center justify-center text-zinc-200 hover:border-red-500 transition-colors active:scale-90"
              >
                <ChevronLeft className="w-4 h-4" />
              </button>

              <p className="min-w-[74px] text-center text-[27px] font-light tracking-tight text-white tabular-nums leading-none">
                {draftTemp.toFixed(1)}°
              </p>

              <button
                type="button"
                aria-label="Increase target temperature"
                onClick={() => scheduleTempSend(draftTemp + 0.5)}
                className="h-8 w-8 shrink-0 rounded-full border border-zinc-800 bg-[#18181d] flex items-center justify-center text-zinc-200 hover:border-red-500 transition-colors active:scale-90"
              >
                <ChevronRight className="w-4 h-4" />
              </button>
            </div>

            <button
              type="button"
              onClick={onToggleWindows}
              className={`flex flex-col items-center gap-1 rounded-2xl py-1 transition-all active:scale-95 ${
                simState.windowsVented ? 'text-sky-400' : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              <span
                className={`h-9 w-9 rounded-full border flex items-center justify-center transition-colors ${
                  simState.windowsVented
                    ? 'border-sky-500/80 bg-sky-500/20 text-sky-300 shadow-[0_0_14px_rgba(56,189,248,0.3)]'
                    : 'border-zinc-700 bg-[#18181d] text-zinc-300'
                }`}
              >
                <Wind className="w-4 h-4" />
              </span>
              <span className="text-[10px] font-medium truncate max-w-[52px]">
                {t.ventWindowsShort}
              </span>
            </button>
          </div>

          {/* Smooth Auto-Send Slider */}
          <div className="space-y-1">
            <input
              type="range"
              min={16}
              max={28}
              step={0.5}
              value={draftTemp}
              aria-label={t.targetTemp}
              onChange={(e) => {
                if (debounceRef.current) {
                  clearTimeout(debounceRef.current);
                  debounceRef.current = null;
                }
                setDraftTemp(Number(e.target.value));
              }}
              onPointerUp={(e) => {
                if (debounceRef.current) {
                  clearTimeout(debounceRef.current);
                  debounceRef.current = null;
                }
                onCommitTargetTemp(Number((e.target as HTMLInputElement).value));
              }}
              onKeyUp={(e) => {
                if (debounceRef.current) {
                  clearTimeout(debounceRef.current);
                  debounceRef.current = null;
                }
                onCommitTargetTemp(Number((e.target as HTMLInputElement).value));
              }}
              className="w-full accent-red-600 cursor-pointer"
            />
            <div className="flex justify-between text-[10px] font-mono text-zinc-500 tabular-nums">
              <span>16.0°</span>
              <span>{t.autoSendHint}</span>
              <span>28.0°</span>
            </div>
          </div>

          {/* Full-width Obsidian Action Rows matching user screenshots */}
          <div className="space-y-2 pt-0.5">
            <button
              type="button"
              onClick={onToggleDefrost}
              className={`w-full min-h-[44px] rounded-xl border px-3.5 py-2.5 flex items-center justify-between transition-all active:scale-[0.99] ${
                simState.defrostOn
                  ? 'border-red-500/80 bg-red-600/20 text-red-100 shadow-[0_0_16px_rgba(220,38,38,0.2)]'
                  : 'border-zinc-800 bg-[#18181d] text-zinc-200 hover:border-zinc-600'
              }`}
            >
              <span className="flex items-center gap-3 text-xs font-semibold">
                <Flame
                  className={`w-4 h-4 ${simState.defrostOn ? 'text-red-400' : 'text-zinc-400'}`}
                />
                <span>{t.defrost}</span>
              </span>
              <span
                className={`text-[10px] font-mono font-semibold ${
                  simState.defrostOn ? 'text-red-300' : 'text-zinc-500'
                }`}
              >
                {simState.defrostOn ? t.overheatOn : t.overheatOff}
              </span>
            </button>

            <button
              type="button"
              onClick={onToggleBioweapon}
              className={`w-full min-h-[44px] rounded-xl border px-3.5 py-2.5 flex items-center justify-between transition-all active:scale-[0.99] ${
                simState.bioweaponOn
                  ? 'border-emerald-500/80 bg-emerald-600/20 text-emerald-100 shadow-[0_0_16px_rgba(16,185,129,0.2)]'
                  : 'border-zinc-800 bg-[#18181d] text-zinc-200 hover:border-zinc-600'
              }`}
            >
              <span className="flex items-center gap-3 text-xs font-semibold">
                <ShieldCheck
                  className={`w-4 h-4 ${
                    simState.bioweaponOn ? 'text-emerald-400' : 'text-zinc-400'
                  }`}
                />
                <span>{t.bioweapon}</span>
              </span>
              <span
                className={`text-[10px] font-mono font-semibold ${
                  simState.bioweaponOn ? 'text-emerald-300' : 'text-zinc-500'
                }`}
              >
                {simState.bioweaponOn ? t.overheatOn : t.overheatOff}
              </span>
            </button>

            {/* Camp Mode + Dog Mode stacked card */}
            <div className="overflow-hidden rounded-xl border border-zinc-800 bg-[#18181d] divide-y divide-zinc-800/80">
              <button
                type="button"
                onClick={() =>
                  onSetKeeperMode(simState.climateKeeper === 'camp' ? 'off' : 'camp')
                }
                className={`w-full min-h-[44px] px-3.5 py-2.5 flex items-center justify-between transition-colors ${
                  simState.climateKeeper === 'camp'
                    ? 'bg-emerald-600/20 text-emerald-100'
                    : 'text-zinc-200 hover:bg-zinc-800/60'
                }`}
              >
                <span className="flex items-center gap-3 text-xs font-semibold">
                  <Tent
                    className={`w-4 h-4 ${
                      simState.climateKeeper === 'camp' ? 'text-emerald-400' : 'text-zinc-400'
                    }`}
                  />
                  <span>{t.keeperCamp}</span>
                </span>
                <span
                  className={`h-2 w-2 rounded-full ${
                    simState.climateKeeper === 'camp' ? 'bg-emerald-400' : 'bg-zinc-700'
                  }`}
                />
              </button>

              <button
                type="button"
                onClick={() => onSetKeeperMode(simState.climateKeeper === 'dog' ? 'off' : 'dog')}
                className={`w-full min-h-[44px] px-3.5 py-2.5 flex items-center justify-between transition-colors ${
                  simState.climateKeeper === 'dog'
                    ? 'bg-sky-600/20 text-sky-100'
                    : 'text-zinc-200 hover:bg-zinc-800/60'
                }`}
              >
                <span className="flex items-center gap-3 text-xs font-semibold">
                  <Dog
                    className={`w-4 h-4 ${
                      simState.climateKeeper === 'dog' ? 'text-sky-400' : 'text-zinc-400'
                    }`}
                  />
                  <span>{t.keeperDog}</span>
                </span>
                <span
                  className={`h-2 w-2 rounded-full ${
                    simState.climateKeeper === 'dog' ? 'bg-sky-400' : 'bg-zinc-700'
                  }`}
                />
              </button>
            </div>
          </div>

          {/* Cabin Overheat Protection Segmented Control */}
          <div className="space-y-2 pt-1">
            <p className="text-xs font-semibold text-zinc-200">{t.overheatTitle}</p>
            <div className="grid grid-cols-3 gap-1 rounded-xl border border-zinc-800 bg-[#0b0b0e] p-1">
              {overheatModes.map((mode) => {
                const selected = simState.cabinOverheat === mode.id;
                return (
                  <button
                    key={mode.id}
                    type="button"
                    onClick={() => onSetCabinOverheat(mode.id)}
                    className={`min-h-[34px] rounded-lg text-[11px] font-semibold transition-all ${
                      selected
                        ? 'bg-zinc-700 text-white shadow'
                        : 'text-zinc-400 hover:text-zinc-200'
                    }`}
                  >
                    {mode.label}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Keep Climate On Toggle Row */}
          <div className="rounded-xl border border-zinc-800 bg-[#18181d] px-3.5 py-2.5 flex items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              <Fan
                className={`w-4 h-4 ${
                  simState.climateKeeper === 'keep' ? 'text-red-400 animate-spin' : 'text-zinc-400'
                }`}
              />
              <div>
                <p className="text-xs font-semibold text-zinc-100">{t.keeperKeep}</p>
                <p className="text-[10px] text-zinc-500">{t.keeperKeepSub}</p>
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={simState.climateKeeper === 'keep'}
              aria-label={t.keeperKeep}
              onClick={() =>
                onSetKeeperMode(simState.climateKeeper === 'keep' ? 'off' : 'keep')
              }
              className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
                simState.climateKeeper === 'keep' ? 'bg-red-600' : 'bg-zinc-700'
              }`}
            >
              <span
                className={`inline-block h-4 w-4 rounded-full bg-white transition-transform ${
                  simState.climateKeeper === 'keep' ? 'translate-x-6' : 'translate-x-1'
                }`}
              />
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
