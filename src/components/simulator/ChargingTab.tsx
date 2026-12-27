import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  ChevronRight,
  Clock,
  Flame,
  MapPin,
  Minus,
  Play,
  Plus,
  Square,
  Zap,
} from 'lucide-react';
import chargingModelSImg from '../../assets/images/tesla_charging_model_s_1796848369842.jpg';
import chargingModel3Img from '../../assets/images/tesla_charging_model_3_1796848371147.jpg';
import chargingModelXImg from '../../assets/images/tesla_charging_model_x_1796848372439.jpg';
import chargingModelYImg from '../../assets/images/tesla_charging_stage_hero_1796845955770.jpg';
import chargingCybertruckImg from '../../assets/images/tesla_charging_cybertruck_1796848372561.jpg';
import chargingRoadsterImg from '../../assets/images/tesla_charging_roadster_1796848373054.jpg';
import { PaintedVehicleCanvas } from '../PaintedVehicleCanvas';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  formatChargeEta,
  isLowBatteryWarning,
  TeslaModelId,
  TeslaModelPreset,
  TeslaPaintPreset,
  VehicleTelemetryPayload,
} from '../../lib/teslaProtocol';
import { SimulatorState } from './types';

interface ChargingTabProps {
  locale: AppLocale;
  model: TeslaModelPreset;
  paint: TeslaPaintPreset;
  telemetry: VehicleTelemetryPayload;
  simState: SimulatorState;
  onStartCharging: () => void;
  onStopCharging: () => void;
  onToggleChargePort: () => void;
  onToggleChargePortHeater: () => void;
  onCommitChargeLimit: (limitPct: number) => void;
  onCommitChargeAmps: (amps: number) => void;
  onUpdateSchedule: (enabled: boolean, time: string) => void;
  onOpenGeorgiaChargers: () => void;
}

const MODEL_CHARGING_HERO_IMAGES: Record<TeslaModelId, string> = {
  model_s: chargingModelSImg,
  model_3: chargingModel3Img,
  model_x: chargingModelXImg,
  model_y: chargingModelYImg,
  cybertruck: chargingCybertruckImg,
  roadster: chargingRoadsterImg,
};

export const ChargingTab: React.FC<ChargingTabProps> = ({
  locale,
  model,
  paint,
  telemetry,
  simState,
  onStartCharging,
  onStopCharging,
  onToggleChargePort,
  onToggleChargePortHeater,
  onCommitChargeLimit,
  onCommitChargeAmps,
  onUpdateSchedule,
  onOpenGeorgiaChargers,
}) => {
  const t = STRINGS[locale];
  const [draftLimit, setDraftLimit] = useState(simState.chargeLimitPct);
  const [draggingLimit, setDraggingLimit] = useState(false);
  const [draftAmps, setDraftAmps] = useState(simState.chargeAmps);

  const trackRef = useRef<HTMLDivElement | null>(null);
  const draftLimitRef = useRef(draftLimit);
  const limitTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const ampsTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    draftLimitRef.current = draftLimit;
  }, [draftLimit]);

  useEffect(() => {
    if (!draggingLimit) {
      setDraftLimit(simState.chargeLimitPct);
    }
  }, [simState.chargeLimitPct, draggingLimit]);

  useEffect(() => {
    setDraftAmps(simState.chargeAmps);
  }, [simState.chargeAmps]);

  useEffect(() => {
    return () => {
      if (limitTimer.current) clearTimeout(limitTimer.current);
      if (ampsTimer.current) clearTimeout(ampsTimer.current);
    };
  }, []);

  const computeLimitFromClientX = (clientX: number): number => {
    const el = trackRef.current;
    if (!el) return draftLimitRef.current;
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0) return draftLimitRef.current;
    const pct = ((clientX - rect.left) / rect.width) * 100;
    return Math.min(100, Math.max(50, Math.round(pct)));
  };

  const handleTrackPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    e.currentTarget.setPointerCapture(e.pointerId);
    setDraggingLimit(true);
    const next = computeLimitFromClientX(e.clientX);
    setDraftLimit(next);
    draftLimitRef.current = next;
  };

  const handleTrackPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingLimit) return;
    const next = computeLimitFromClientX(e.clientX);
    setDraftLimit(next);
    draftLimitRef.current = next;
  };

  const handleTrackPointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingLimit) return;
    if (e.currentTarget.hasPointerCapture(e.pointerId)) {
      e.currentTarget.releasePointerCapture(e.pointerId);
    }
    setDraggingLimit(false);
    const finalLimit = computeLimitFromClientX(e.clientX);
    setDraftLimit(finalLimit);
    draftLimitRef.current = finalLimit;
    onCommitChargeLimit(finalLimit);
  };

  const handleLimitKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    let delta = 0;
    if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') delta = -1;
    else if (e.key === 'ArrowRight' || e.key === 'ArrowUp') delta = 1;
    else if (e.key === 'PageDown') delta = -5;
    else if (e.key === 'PageUp') delta = 5;
    else return;
    e.preventDefault();
    const next = Math.min(100, Math.max(50, draftLimit + delta));
    setDraftLimit(next);
    if (limitTimer.current) clearTimeout(limitTimer.current);
    limitTimer.current = setTimeout(() => onCommitChargeLimit(next), 350);
  };

  const scheduleAmps = (next: number) => {
    const clamped = Math.min(48, Math.max(5, Math.round(next)));
    setDraftAmps(clamped);
    if (ampsTimer.current) clearTimeout(ampsTimer.current);
    ampsTimer.current = setTimeout(() => onCommitChargeAmps(clamped), 600);
  };

  const battery = telemetry.battery ?? 0;
  const rangeKm = telemetry.rangeKm ?? 0;
  const isCharging = telemetry.charging.state === 'Charging';
  const lowBattery = isLowBatteryWarning(telemetry.battery);
  const heroImage = MODEL_CHARGING_HERO_IMAGES[model.id] ?? chargingModelYImg;

  return (
    <div className="space-y-3.5">
      {/* Automatic Low Battery (<= 20%) Georgia Chargers Recommendation Banner */}
      {lowBattery && (
        <div
          role="alert"
          className="rounded-2xl border border-red-500/65 bg-gradient-to-br from-red-950/70 via-[#1a0d10] to-[#121216] p-3.5 space-y-2.5 shadow-[0_0_24px_rgba(220,38,38,0.22)]"
        >
          <div className="flex items-start gap-2.5">
            <div className="h-8 w-8 rounded-xl bg-red-600/25 border border-red-500/50 flex items-center justify-center shrink-0">
              <AlertTriangle className="w-4 h-4 text-red-400" />
            </div>
            <div className="min-w-0">
              <p className="text-xs font-bold text-red-200">{t.lowBatteryTitle}</p>
              <p className="text-[11px] text-zinc-300 leading-snug mt-0.5">{t.lowBatteryDesc}</p>
            </div>
          </div>
          <button
            type="button"
            onClick={onOpenGeorgiaChargers}
            className="w-full min-h-[38px] rounded-xl bg-red-600 hover:bg-red-700 text-xs font-semibold text-white flex items-center justify-center gap-1.5 transition-all active:scale-[0.98]"
          >
            <MapPin className="w-3.5 h-3.5" />
            <span>{t.findChargersBtn}</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Photorealistic Model-Matched Studio Charging Hero + Interactive Draggable Limit Bar */}
      <div className="overflow-hidden rounded-[22px] border border-zinc-800/90 bg-[#0d0d11] shadow-xl">
        <div className="relative h-[176px] w-full bg-black overflow-hidden">
          <PaintedVehicleCanvas
            src={heroImage}
            alt={`Tesla ${model.name} plugged into EV charger`}
            paintId={paint.id}
            modelId={model.id}
            profile="charging_rear34"
            className={`h-full w-full object-cover object-center transition-all duration-300 ${
              isCharging ? 'opacity-100' : 'opacity-78'
            }`}
          />

          {/* Animated emerald power halo when actively charging */}
          {isCharging && (
            <div
              className="pointer-events-none absolute inset-0 animate-pulse"
              style={{
                background:
                  'radial-gradient(ellipse at 68% 58%, rgba(16,185,129,0.28) 0%, transparent 60%)',
              }}
            />
          )}

          {/* Warm amber/crimson glow over charge port when Charge Port Heater is ON */}
          {simState.chargePortHeaterOn && (
            <div
              className="pointer-events-none absolute inset-0 animate-pulse"
              style={{
                background:
                  'radial-gradient(circle at 52% 46%, rgba(249,115,22,0.34) 0%, rgba(220,38,38,0.14) 24%, transparent 52%)',
              }}
            />
          )}

          {/* Bottom obsidian gradient fade */}
          <div
            className="pointer-events-none absolute inset-x-0 bottom-0 h-20"
            style={{
              background:
                'linear-gradient(to top, rgba(13,13,17,1) 15%, rgba(13,13,17,0) 100%)',
            }}
          />

          {/* Top status badges: Selected Model + Charging Power / Port Heater */}
          <div className="absolute top-2.5 left-3 right-3 flex items-center justify-between gap-2">
            <span className="rounded-full border border-zinc-700/80 bg-black/75 px-2.5 py-1 text-[10px] font-semibold text-zinc-200 backdrop-blur-md truncate">
              {model.name}
            </span>
            <div className="flex items-center gap-1.5 shrink-0">
              {simState.chargePortHeaterOn && (
                <span className="inline-flex items-center gap-1 rounded-full border border-orange-500/65 bg-orange-950/80 px-2 py-1 text-[10px] font-semibold text-orange-300 backdrop-blur-md">
                  <Flame className="w-3 h-3" />
                  <span>{t.portHeaterActiveBadge}</span>
                </span>
              )}
              <span
                className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-1 text-[10px] font-mono font-semibold backdrop-blur-md tabular-nums ${
                  isCharging
                    ? 'border-emerald-500/60 bg-emerald-950/75 text-emerald-300'
                    : lowBattery
                    ? 'border-red-500/60 bg-red-950/75 text-red-300'
                    : 'border-zinc-700 bg-black/75 text-zinc-300'
                }`}
              >
                <Zap className="w-3 h-3" />
                <span>
                  {isCharging
                    ? `${telemetry.charging.powerKw ?? 0} kW`
                    : telemetry.charging.state ?? 'Stopped'}
                </span>
              </span>
            </div>
          </div>

          {/* Bottom-left big SoC readout sitting seamlessly on fade */}
          <div className="absolute bottom-2 left-3.5 right-3.5 flex items-baseline justify-between gap-2">
            <div className="flex items-baseline gap-2 tabular-nums">
              <span
                className={`text-3xl font-bold tracking-tight ${
                  lowBattery ? 'text-red-400' : 'text-white'
                }`}
              >
                {battery}%
              </span>
              <span className="text-xs font-mono text-zinc-400">{rangeKm} km</span>
            </div>
            <span
              className={`text-[11px] font-mono tabular-nums transition-colors ${
                draggingLimit ? 'text-white font-bold' : 'text-zinc-300'
              }`}
            >
              {t.chargeLimit}: <span className="text-white font-semibold">{draftLimit}%</span>
            </span>
          </div>
        </div>

        <div className="px-3.5 pb-3.5 pt-2 space-y-3">
          {/* Directly Draggable Illuminated Battery Track with White Limit Handle (50%..100%) */}
          <div className="space-y-1.5">
            <div
              ref={trackRef}
              role="slider"
              tabIndex={0}
              aria-label={t.chargeLimit}
              aria-valuemin={50}
              aria-valuemax={100}
              aria-valuenow={draftLimit}
              onPointerDown={handleTrackPointerDown}
              onPointerMove={handleTrackPointerMove}
              onPointerUp={handleTrackPointerUp}
              onPointerCancel={handleTrackPointerUp}
              onKeyDown={handleLimitKeyDown}
              className="relative py-2.5 cursor-ew-resize touch-none select-none focus:outline-none group"
            >
              {/* Track rail */}
              <div className="relative h-3.5 rounded-full bg-zinc-800/95 overflow-hidden border border-zinc-700/70">
                {/* Soft limit target band (50%..draftLimit%) */}
                <div
                  className="absolute inset-y-0 left-0 bg-white/[0.06] transition-[width] duration-75"
                  style={{ width: `${draftLimit}%` }}
                />
                {/* Live battery fill */}
                <div
                  className={`relative h-full rounded-full transition-all duration-500 ${
                    isCharging
                      ? 'bg-gradient-to-r from-emerald-600 via-emerald-400 to-teal-300 shadow-[0_0_14px_rgba(16,185,129,0.65)]'
                      : 'bg-gradient-to-r from-red-700 to-red-500'
                  }`}
                  style={{ width: `${Math.min(100, Math.max(0, battery))}%` }}
                />
                {/* Subtle 50% minimum tick */}
                <div className="pointer-events-none absolute top-0 bottom-0 left-1/2 w-px bg-zinc-600/70" />
              </div>

              {/* Draggable Glowing White Vertical Limit Handle */}
              <div
                style={{ left: `${draftLimit}%` }}
                className="pointer-events-none absolute top-1/2 -translate-x-1/2 -translate-y-1/2 flex flex-col items-center"
              >
                {draggingLimit && (
                  <span className="absolute -top-7 rounded-md bg-white px-1.5 py-0.5 text-[10px] font-mono font-bold text-zinc-950 shadow-lg tabular-nums whitespace-nowrap">
                    {draftLimit}%
                  </span>
                )}
                <span
                  className={`block rounded-full bg-white transition-all ${
                    draggingLimit
                      ? 'h-7 w-2 shadow-[0_0_16px_rgba(255,255,255,0.95)] ring-4 ring-white/25'
                      : 'h-6 w-1.5 shadow-[0_0_10px_rgba(255,255,255,0.85)] group-hover:scale-y-110 group-hover:w-2'
                  }`}
                />
              </div>
            </div>

            <div className="flex items-center justify-between text-[10px] text-zinc-500">
              <span>{t.dragLimitHint}</span>
              <span className="font-mono tabular-nums text-zinc-400">50% – 100%</span>
            </div>
          </div>

          {/* 4 Electrical Telemetry Tiles */}
          <div className="grid grid-cols-4 gap-1.5">
            <div className="rounded-xl bg-[#141419] border border-zinc-800/90 p-2 text-center">
              <p className="text-[9px] text-zinc-500 truncate">{t.voltage}</p>
              <p className="text-xs font-mono font-bold text-zinc-100 tabular-nums mt-0.5">
                {telemetry.charging.voltage ?? 0}V
              </p>
            </div>
            <div className="rounded-xl bg-[#141419] border border-zinc-800/90 p-2 text-center">
              <p className="text-[9px] text-zinc-500 truncate">{t.current}</p>
              <p className="text-xs font-mono font-bold text-emerald-300 tabular-nums mt-0.5">
                {telemetry.charging.currentA ?? 0}A
              </p>
            </div>
            <div className="rounded-xl bg-[#141419] border border-zinc-800/90 p-2 text-center">
              <p className="text-[9px] text-zinc-500 truncate">{t.added}</p>
              <p className="text-xs font-mono font-bold text-zinc-100 tabular-nums mt-0.5">
                {telemetry.charging.addedKwh ?? 0}kWh
              </p>
            </div>
            <div className="rounded-xl bg-[#141419] border border-zinc-800/90 p-2 text-center">
              <p className="text-[9px] text-zinc-500 truncate">{t.remaining}</p>
              <p className="text-[11px] font-mono font-bold text-zinc-100 tabular-nums mt-0.5 whitespace-nowrap">
                {formatChargeEta(telemetry.charging.minutesToFull, locale)}
              </p>
            </div>
          </div>

          {/* 4 Tactile Charging Action Buttons (Start, Stop, Port, Port Heater) */}
          <div className="grid grid-cols-4 gap-1.5 pt-0.5">
            <button
              type="button"
              onClick={onStartCharging}
              className={`min-h-[56px] rounded-2xl border px-1 py-2 flex flex-col items-center justify-center gap-1 transition-all active:scale-95 ${
                isCharging
                  ? 'border-emerald-500/80 bg-emerald-500/20 text-emerald-200 shadow-[0_0_16px_rgba(16,185,129,0.22)]'
                  : 'border-zinc-800 bg-[#15151b] text-zinc-200 hover:border-emerald-500/60'
              }`}
            >
              <Play className="w-4 h-4" />
              <span className="text-[9.5px] font-semibold truncate max-w-full">{t.startCharge}</span>
            </button>

            <button
              type="button"
              onClick={onStopCharging}
              className={`min-h-[56px] rounded-2xl border px-1 py-2 flex flex-col items-center justify-center gap-1 transition-all active:scale-95 ${
                !isCharging
                  ? 'border-red-500/70 bg-red-600/20 text-red-200'
                  : 'border-zinc-800 bg-[#15151b] text-zinc-200 hover:border-red-500/60'
              }`}
            >
              <Square className="w-4 h-4" />
              <span className="text-[9.5px] font-semibold truncate max-w-full">{t.stopCharge}</span>
            </button>

            <button
              type="button"
              onClick={onToggleChargePort}
              className={`min-h-[56px] rounded-2xl border px-1 py-2 flex flex-col items-center justify-center gap-1 transition-all active:scale-95 ${
                simState.chargePortOpen
                  ? 'border-amber-500/75 bg-amber-500/20 text-amber-200 shadow-[0_0_14px_rgba(245,158,11,0.18)]'
                  : 'border-zinc-800 bg-[#15151b] text-zinc-200 hover:border-zinc-600'
              }`}
            >
              <Zap className="w-4 h-4" />
              <span className="text-[9.5px] font-semibold truncate max-w-full">{t.openPort}</span>
            </button>

            <button
              type="button"
              onClick={onToggleChargePortHeater}
              aria-pressed={simState.chargePortHeaterOn}
              className={`min-h-[56px] rounded-2xl border px-1 py-2 flex flex-col items-center justify-center gap-1 transition-all active:scale-95 ${
                simState.chargePortHeaterOn
                  ? 'border-orange-500/85 bg-orange-500/20 text-orange-200 shadow-[0_0_16px_rgba(249,115,22,0.28)]'
                  : 'border-zinc-800 bg-[#15151b] text-zinc-200 hover:border-orange-500/60'
              }`}
            >
              <Flame className="w-4 h-4" />
              <span className="text-[9.5px] font-semibold truncate max-w-full">{t.portHeater}</span>
            </button>
          </div>
        </div>
      </div>

      {/* Dedicated Georgia EV Chargers Quick-Access Card */}
      <button
        type="button"
        onClick={onOpenGeorgiaChargers}
        className="w-full rounded-2xl border border-emerald-500/35 bg-gradient-to-r from-emerald-950/40 via-[#121619] to-[#121216] p-3.5 flex items-center justify-between gap-3 hover:border-emerald-400/65 transition-all active:scale-[0.99]"
      >
        <div className="flex items-center gap-3 min-w-0">
          <span className="h-10 w-10 rounded-xl border border-emerald-500/45 bg-emerald-500/15 flex items-center justify-center shrink-0 text-emerald-400">
            <MapPin className="w-4 h-4" />
          </span>
          <div className="text-left min-w-0">
            <p className="text-xs font-bold text-zinc-100 truncate">{t.georgiaChargersTitle}</p>
            <p className="text-[10px] text-emerald-300/80 truncate">{t.georgiaChargersSub}</p>
          </div>
        </div>
        <ChevronRight className="w-4 h-4 text-emerald-400 shrink-0" />
      </button>

      {/* Auto-Send Charge Current (Amps) Slider & Steppers */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <div className="flex items-center justify-between">
          <div>
            <p className="text-xs font-semibold text-zinc-100">{t.chargeAmps}</p>
            <p className="text-[10px] text-zinc-500">{t.autoSendHint}</p>
          </div>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              aria-label="Decrease charge amps"
              onClick={() => scheduleAmps(draftAmps - 1)}
              className="h-8 w-8 rounded-xl border border-zinc-700 bg-[#18181d] flex items-center justify-center text-zinc-200 hover:border-emerald-500 active:scale-90 transition-all"
            >
              <Minus className="w-3.5 h-3.5" />
            </button>
            <span className="min-w-[44px] text-center text-sm font-mono font-bold text-emerald-400 tabular-nums">
              {draftAmps}A
            </span>
            <button
              type="button"
              aria-label="Increase charge amps"
              onClick={() => scheduleAmps(draftAmps + 1)}
              className="h-8 w-8 rounded-xl border border-zinc-700 bg-[#18181d] flex items-center justify-center text-zinc-200 hover:border-emerald-500 active:scale-90 transition-all"
            >
              <Plus className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>
        <input
          type="range"
          min={5}
          max={48}
          step={1}
          value={draftAmps}
          aria-label={t.chargeAmps}
          onChange={(e) => {
            if (ampsTimer.current) {
              clearTimeout(ampsTimer.current);
              ampsTimer.current = null;
            }
            setDraftAmps(Number(e.target.value));
          }}
          onPointerUp={(e) => {
            if (ampsTimer.current) {
              clearTimeout(ampsTimer.current);
              ampsTimer.current = null;
            }
            onCommitChargeAmps(Number((e.target as HTMLInputElement).value));
          }}
          onKeyUp={(e) => {
            if (ampsTimer.current) {
              clearTimeout(ampsTimer.current);
              ampsTimer.current = null;
            }
            onCommitChargeAmps(Number((e.target as HTMLInputElement).value));
          }}
          className="w-full accent-emerald-500 cursor-pointer"
        />
      </div>

      {/* Scheduled Charging Card */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <div className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <span className="h-8 w-8 rounded-xl border border-zinc-800 bg-[#18181d] flex items-center justify-center text-zinc-300">
              <Clock className="w-4 h-4" />
            </span>
            <span className="text-xs font-semibold text-zinc-100">{t.scheduledCharge}</span>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={simState.scheduledChargeEnabled}
            aria-label={t.scheduledCharge}
            onClick={() =>
              onUpdateSchedule(!simState.scheduledChargeEnabled, simState.scheduledChargeTime)
            }
            className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
              simState.scheduledChargeEnabled ? 'bg-red-600' : 'bg-zinc-700'
            }`}
          >
            <span
              className={`inline-block h-4 w-4 rounded-full bg-white transition-transform ${
                simState.scheduledChargeEnabled ? 'translate-x-6' : 'translate-x-1'
              }`}
            />
          </button>
        </div>

        {simState.scheduledChargeEnabled && (
          <div className="flex items-center justify-between pt-1">
            <label htmlFor="sim-schedule-time" className="text-[11px] text-zinc-400">
              {t.scheduledAt}
            </label>
            <input
              id="sim-schedule-time"
              type="time"
              value={simState.scheduledChargeTime}
              onChange={(e) => onUpdateSchedule(true, e.target.value)}
              className="rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-1 text-xs font-mono text-zinc-100 tabular-nums"
            />
          </div>
        )}
      </div>
    </div>
  );
};
