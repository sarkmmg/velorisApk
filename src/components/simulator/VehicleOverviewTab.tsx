import React, { useState } from 'react';
import {
  AlertTriangle,
  BatteryCharging,
  Bell,
  CarFront,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  Compass,
  Eye,
  Fan,
  Flashlight,
  Lock,
  MapPin,
  Pencil,
  Power,
  ShieldAlert,
  Snowflake,
  Sun,
  Unlock,
  Wind,
  Zap,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  formatDistanceLabel,
  formatRelativeSeconds,
  haversineDistanceKm,
  isLowBatteryWarning,
  TeslaModelPreset,
  TeslaPaintPreset,
  VehicleTelemetryPayload,
} from '../../lib/teslaProtocol';
import { TeslaHeroVehicleSvg } from '../TeslaHeroVehicleSvg';
import { TeslaSilhouetteSvg } from '../TeslaSilhouetteSvg';
import { CommandConfirmationState, PhoneScreen, SimulatorState } from './types';

interface VehicleOverviewTabProps {
  locale: AppLocale;
  model: TeslaModelPreset;
  paint: TeslaPaintPreset;
  bleConnected: boolean;
  telemetry: VehicleTelemetryPayload;
  simState: SimulatorState;
  nowMs: number;
  confirmation: CommandConfirmationState | null;
  onOpenCustomize: () => void;
  onNavigate: (screen: PhoneScreen) => void;
  onToggleLock: () => void;
  onToggleClimate: () => void;
  onToggleWindows: () => void;
  onToggleHazards: () => void;
  onFlashLights: () => void;
  onToggleFrunk: () => void;
  onToggleTrunk: () => void;
  onToggleChargePort: () => void;
  onWakeVehicle: () => void;
  onHonkHorn: () => void;
  onToggleSentry: () => void;
  onTogglePassiveKey: (enabled: boolean) => void;
}

export const VehicleOverviewTab: React.FC<VehicleOverviewTabProps> = ({
  locale,
  model,
  paint,
  bleConnected,
  telemetry,
  simState,
  nowMs,
  confirmation,
  onOpenCustomize,
  onNavigate,
  onToggleLock,
  onToggleClimate,
  onToggleWindows,
  onToggleHazards,
  onFlashLights,
  onToggleFrunk,
  onToggleTrunk,
  onToggleChargePort,
  onWakeVehicle,
  onHonkHorn,
  onToggleSentry,
  onTogglePassiveKey,
}) => {
  const t = STRINGS[locale];
  const [expanded, setExpanded] = useState(false);

  const isCharging = telemetry.charging.state === 'Charging';
  const locked = telemetry.locked ?? true;
  const frunkOpen = telemetry.frunkOpen ?? false;
  const trunkOpen = telemetry.trunkOpen ?? false;
  const battery = telemetry.battery ?? 0;
  const rangeKm = telemetry.rangeKm ?? 0;
  const lowBattery = isLowBatteryWarning(telemetry.battery);
  const userCarDistKm = haversineDistanceKm(simState.userLocation, simState.vehicleLocation);

  const primaryActions = [
    {
      id: 'doors',
      label: t.doors,
      icon: locked ? <Lock className="w-4 h-4" /> : <Unlock className="w-4 h-4" />,
      active: !locked,
      onClick: onToggleLock,
    },
    {
      id: 'climate',
      label: t.climate,
      icon: <Snowflake className="w-4 h-4" />,
      active: simState.climateOn,
      onClick: onToggleClimate,
    },
    {
      id: 'windows',
      label: t.windows,
      icon: <Wind className="w-4 h-4" />,
      active: simState.windowsVented,
      onClick: onToggleWindows,
    },
    {
      id: 'hazards',
      label: t.hazards,
      icon: <ShieldAlert className="w-4 h-4" />,
      active: simState.hazardsOn,
      onClick: onToggleHazards,
    },
  ];

  const extraActions = [
    {
      id: 'frunk',
      label: t.frunk,
      icon: <CarFront className="w-4 h-4" />,
      active: frunkOpen,
      onClick: onToggleFrunk,
    },
    {
      id: 'trunk',
      label: t.trunk,
      icon: <CarFront className="w-4 h-4" />,
      active: trunkOpen,
      onClick: onToggleTrunk,
    },
    {
      id: 'port',
      label: t.chargePort,
      icon: <Zap className="w-4 h-4" />,
      active: simState.chargePortOpen,
      onClick: onToggleChargePort,
    },
    {
      id: 'wake',
      label: t.wake,
      icon: <Sun className="w-4 h-4" />,
      active: !telemetry.asleep,
      onClick: onWakeVehicle,
    },
    {
      id: 'lights',
      label: t.lights,
      icon: <Flashlight className="w-4 h-4" />,
      active: simState.lightsFlashing,
      onClick: onFlashLights,
    },
    {
      id: 'honk',
      label: t.honk,
      icon: <Bell className="w-4 h-4" />,
      active: false,
      onClick: onHonkHorn,
    },
    {
      id: 'sentry',
      label: t.sentry,
      icon: <Eye className="w-4 h-4" />,
      active: simState.sentryOn,
      onClick: onToggleSentry,
    },
    {
      id: 'ble',
      label: t.navBleKey.split(' ')[0],
      icon: <Power className="w-4 h-4" />,
      active: bleConnected,
      onClick: () => onNavigate('ble_key'),
    },
  ];

  return (
    <div className="space-y-3.5">
      {/* Commander-style Hero Header */}
      <div className="flex items-start justify-between gap-2">
        <div>
          <p className="text-[11px] text-zinc-400">{t.yourModel}</p>
          <h2 className="text-xl font-bold tracking-tight text-zinc-100 leading-tight">
            {model.name}
          </h2>
          <div className="mt-1 flex items-center gap-2 text-xs tabular-nums">
            <span className="inline-flex items-center gap-1 font-semibold text-zinc-100">
              <BatteryCharging
                className={`w-3.5 h-3.5 ${isCharging ? 'text-emerald-400' : 'text-amber-400'}`}
              />
              {battery}%
            </span>
            <span className="text-zinc-400">{rangeKm} km</span>
            {telemetry.asleep && (
              <span className="text-[10px] text-amber-400 font-medium">· {t.asleepLabel}</span>
            )}
          </div>
        </div>

        <button
          type="button"
          onClick={onOpenCustomize}
          aria-label={t.customize}
          className="inline-flex items-center gap-1.5 rounded-xl border border-zinc-800 bg-[#141418] px-2.5 py-2 text-[11px] font-medium text-zinc-200 hover:border-zinc-600 transition-colors"
        >
          <span
            className="w-2.5 h-2.5 rounded-full border border-white/20 shrink-0"
            style={{ backgroundColor: paint.hex }}
          />
          <span>{model.name}</span>
          <Pencil className="w-3 h-3 text-zinc-400" />
        </button>
      </div>

      {/* 3/4 Painted Hero Vehicle Stage */}
      <div className="relative rounded-2xl border border-zinc-800/80 bg-[#09090b] px-1 pt-1 pb-3 overflow-hidden">
        <TeslaHeroVehicleSvg
          model={model}
          paint={paint}
          isCharging={isCharging}
          chargePortOpen={simState.chargePortOpen}
          lightsFlashing={simState.lightsFlashing}
          hazardsOn={simState.hazardsOn}
          asleep={telemetry.asleep}
        />

        {/* Charging / Port Status Banners */}
        <div className="mt-1.5 flex flex-col items-center gap-1.5 px-2">
          {isCharging && (
            <button
              type="button"
              onClick={() => onNavigate('charging')}
              className="inline-flex items-center gap-1.5 rounded-full border border-emerald-500/40 bg-emerald-950/50 px-3 py-1 text-[11px] font-medium text-emerald-300 tabular-nums hover:border-emerald-400/70 transition-colors"
            >
              <Zap className="w-3 h-3 text-emerald-400" />
              <span>
                {battery}% · {telemetry.charging.powerKw ?? 0} kW ·{' '}
                {telemetry.charging.minutesToFull ?? 0}m
              </span>
            </button>
          )}
          {simState.chargePortOpen && (
            <button
              type="button"
              onClick={onToggleChargePort}
              className="inline-flex items-center gap-1.5 rounded-full border border-zinc-700/80 bg-[#141418] px-3 py-1 text-[11px] text-zinc-200 hover:border-zinc-500 transition-colors"
            >
              <span className="w-1.5 h-1.5 rounded-full bg-amber-400" />
              <span>{t.chargePortOpenBanner}</span>
            </button>
          )}
        </div>
      </div>

      {/* Automatic Low Battery (<= 20%) Charger Suggestion Alert */}
      {lowBattery && (
        <div
          role="alert"
          className="rounded-2xl border border-red-500/65 bg-gradient-to-br from-red-950/75 via-[#1a0d10] to-[#121216] p-3 space-y-2.5 shadow-[0_0_20px_rgba(220,38,38,0.2)]"
        >
          <div className="flex items-start gap-2.5">
            <span className="h-8 w-8 rounded-xl bg-red-600/25 border border-red-500/50 flex items-center justify-center shrink-0">
              <AlertTriangle className="w-4 h-4 text-red-400" />
            </span>
            <div className="min-w-0">
              <p className="text-xs font-bold text-red-200">{t.lowBatteryTitle}</p>
              <p className="text-[11px] text-zinc-300 leading-snug mt-0.5">{t.lowBatteryDesc}</p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => onNavigate('chargers')}
            className="w-full min-h-[36px] rounded-xl bg-red-600 hover:bg-red-700 px-3 py-2 text-xs font-semibold text-white flex items-center justify-center gap-1.5 transition-colors"
          >
            <MapPin className="w-3.5 h-3.5" />
            <span>{t.findChargersBtn}</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Live Confirmation & Freshness Bar */}
      <div className="flex items-center justify-between gap-2 px-0.5 text-[11px]">
        <span className="text-zinc-500 tabular-nums">
          {formatRelativeSeconds(telemetry.updatedAt, nowMs, locale)}
        </span>
        {confirmation ? (
          <span
            className={`inline-flex items-center gap-1 font-medium ${
              confirmation.phase === 'confirmed' ? 'text-emerald-400' : 'text-amber-300'
            }`}
          >
            <CheckCircle2 className="w-3 h-3" />
            <span className="truncate max-w-[165px]">
              {confirmation.phase === 'confirmed' ? t.confirmedCmd : t.confirmingCmd}
            </span>
          </span>
        ) : (
          <span className={bleConnected ? 'text-emerald-400 font-medium' : 'text-zinc-500'}>
            {bleConnected ? t.bleConnectedLabel : t.bleDisconnectedLabel}
          </span>
        )}
      </div>

      {/* Expandable 4-Column Quick Controls Grid */}
      <div className="space-y-2">
        <div className="grid grid-cols-4 gap-1.5">
          {primaryActions.map((act) => (
            <button
              key={act.id}
              type="button"
              onClick={act.onClick}
              className={`min-h-[60px] rounded-xl border px-1 py-2 flex flex-col items-center justify-center gap-1.5 transition-colors ${
                act.active
                  ? 'border-red-500/70 bg-red-950/40 text-red-200'
                  : 'border-zinc-800 bg-[#141418] text-zinc-200 hover:border-zinc-600'
              }`}
            >
              {act.icon}
              <span className="text-[10px] font-medium leading-none truncate max-w-full px-0.5">
                {act.label}
              </span>
            </button>
          ))}
        </div>

        {expanded && (
          <div className="grid grid-cols-4 gap-1.5">
            {extraActions.map((act) => (
              <button
                key={act.id}
                type="button"
                onClick={act.onClick}
                className={`min-h-[58px] rounded-xl border px-1 py-2 flex flex-col items-center justify-center gap-1.5 transition-colors ${
                  act.active
                    ? 'border-red-500/60 bg-red-950/35 text-red-200'
                    : 'border-zinc-800 bg-[#121216] text-zinc-300 hover:border-zinc-600'
                }`}
              >
                {act.icon}
                <span className="text-[10px] font-medium leading-none truncate max-w-full px-0.5">
                  {act.label}
                </span>
              </button>
            ))}
          </div>
        )}

        <button
          type="button"
          onClick={() => setExpanded((e) => !e)}
          className="w-full py-1 flex items-center justify-center gap-1 text-[11px] font-medium text-zinc-400 hover:text-zinc-200 transition-colors"
        >
          <span>{expanded ? t.lessControls : t.moreControls}</span>
          {expanded ? <ChevronUp className="w-3.5 h-3.5" /> : <ChevronDown className="w-3.5 h-3.5" />}
        </button>
      </div>

      {/* Quick Climate & Charging Cards */}
      <div className="grid grid-cols-2 gap-2">
        <button
          type="button"
          onClick={() => onNavigate('climate')}
          className="rounded-xl border border-zinc-800 bg-[#121216] p-3 text-left hover:border-zinc-600 transition-colors"
        >
          <div className="flex items-center justify-between text-[11px] text-zinc-400">
            <span>{t.tabClimate}</span>
            <Fan className={`w-3.5 h-3.5 ${simState.climateOn ? 'text-red-400' : 'text-zinc-500'}`} />
          </div>
          <p className="mt-1.5 text-base font-bold text-zinc-100 tabular-nums">
            {telemetry.insideTemp ?? 21}°C
          </p>
          <p className="text-[10px] text-zinc-400 truncate">
            {simState.climateOn
              ? `${t.climateOn} · ${simState.targetTempC.toFixed(1)}°C`
              : t.climateOff}
          </p>
        </button>

        <button
          type="button"
          onClick={() => onNavigate('charging')}
          className="rounded-xl border border-zinc-800 bg-[#121216] p-3 text-left hover:border-zinc-600 transition-colors"
        >
          <div className="flex items-center justify-between text-[11px] text-zinc-400">
            <span>{t.tabCharging}</span>
            <Zap className={`w-3.5 h-3.5 ${isCharging ? 'text-emerald-400' : 'text-zinc-500'}`} />
          </div>
          <p className="mt-1.5 text-base font-bold text-zinc-100 tabular-nums">
            {simState.chargeLimitPct}% / {simState.chargeAmps}A
          </p>
          <p className="text-[10px] text-zinc-400 truncate">
            {isCharging
              ? `${telemetry.charging.powerKw ?? 0} kW · ${telemetry.charging.minutesToFull ?? 0}m`
              : telemetry.charging.state ?? 'Stopped'}
          </p>
        </button>
      </div>

      {/* Quick Location & Georgia EV Chargers Cards */}
      <div className="grid grid-cols-2 gap-2">
        <button
          type="button"
          onClick={() => onNavigate('location')}
          className="rounded-xl border border-zinc-800 bg-[#121216] p-3 text-left hover:border-sky-500/50 transition-all active:scale-[0.99]"
        >
          <div className="flex items-center justify-between text-[11px] text-zinc-400">
            <span>{t.tabLocation}</span>
            <Compass className="w-3.5 h-3.5 text-sky-400" />
          </div>
          <p className="mt-1.5 text-sm font-bold text-zinc-100 tabular-nums">
            {formatDistanceLabel(userCarDistKm, locale)}
          </p>
          <p className="text-[10px] text-zinc-400 truncate">{t.distanceToCar}</p>
        </button>

        <button
          type="button"
          onClick={() => onNavigate('chargers')}
          className="rounded-xl border border-emerald-500/30 bg-gradient-to-br from-emerald-950/30 to-[#121216] p-3 text-left hover:border-emerald-400/60 transition-all active:scale-[0.99]"
        >
          <div className="flex items-center justify-between text-[11px] text-emerald-300">
            <span className="truncate">{t.tabChargersGe}</span>
            <ChevronRight className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
          </div>
          <p className="mt-1.5 text-sm font-bold text-zinc-100 truncate">Google Maps</p>
          <p className="text-[10px] text-zinc-400 truncate">{t.georgiaChargersSub}</p>
        </button>
      </div>

      {/* Interactive Top-Down Body Map & TPMS */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3">
        <div className="flex items-center justify-between mb-1.5">
          <div>
            <p className="text-xs font-semibold text-zinc-100">{t.bodyMapTitle}</p>
            <p className="text-[10px] text-zinc-500">{t.bodyMapHint}</p>
          </div>
          <span className="text-[10px] font-mono text-zinc-400">bar</span>
        </div>

        <TeslaSilhouetteSvg
          locked={locked}
          frunkOpen={frunkOpen}
          trunkOpen={trunkOpen}
          chargePortOpen={simState.chargePortOpen}
          isCharging={isCharging}
          paintHex={paint.hex}
          paintId={paint.id}
          tires={telemetry.tires}
          onToggleLock={onToggleLock}
          onToggleFrunk={onToggleFrunk}
          onToggleTrunk={onToggleTrunk}
          onToggleChargePort={onToggleChargePort}
          labels={{
            frunk: t.frunk,
            trunk: t.trunk,
            port: t.chargePort,
            lock: t.lock,
            unlock: t.unlock,
          }}
        />
      </div>

      {/* Passive Phone-Key Toggle */}
      <div className="rounded-xl border border-zinc-800 bg-[#121216] p-3 flex items-center justify-between gap-3">
        <div>
          <p className="text-xs font-semibold text-zinc-100">{t.passiveMode}</p>
          <p className="text-[10px] text-zinc-400 mt-0.5">{t.passiveDesc}</p>
        </div>
        <button
          type="button"
          role="switch"
          aria-checked={simState.passivePhoneKey}
          aria-label={t.passiveMode}
          onClick={() => onTogglePassiveKey(!simState.passivePhoneKey)}
          className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
            simState.passivePhoneKey ? 'bg-red-600' : 'bg-zinc-700'
          }`}
        >
          <span
            className={`inline-block h-4 w-4 rounded-full bg-white transition-transform ${
              simState.passivePhoneKey ? 'translate-x-6' : 'translate-x-1'
            }`}
          />
        </button>
      </div>
    </div>
  );
};
