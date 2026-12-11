import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  ArrowLeft,
  ArrowRight,
  BatteryCharging,
  Bell,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  Cloud,
  CloudFog,
  Compass,
  Eye,
  Fan,
  Flashlight,
  FlipHorizontal2,
  GripVertical,
  Lock,
  MapPin,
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
  formatChargeEta,
  formatDistanceLabel,
  getDriveSafetyWarnings,
  haversineDistanceKm,
  isLowBatteryWarning,
  QuickControlId,
  reorderQuickControls,
  TeslaModelPreset,
  TeslaPaintPreset,
  VehicleTelemetryPayload,
} from '../../lib/teslaProtocol';
import { TeslaHeroVehicleSvg } from '../TeslaHeroVehicleSvg';
import { TeslaFrunkIcon, TeslaTrunkIcon } from '../TeslaQuickIcons';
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
  onReorderQuickControls: (nextOrder: QuickControlId[]) => void;
  onToggleLock: () => void;
  onToggleClimate: () => void;
  onToggleWindows: () => void;
  onToggleHazards: () => void;
  onFlashLights: () => void;
  onToggleFogLights: () => void;
  onToggleMirrors: () => void;
  onToggleFrunk: () => void;
  onToggleTrunk: () => void;
  onToggleChargePort: () => void;
  onWakeVehicle: () => void;
  onHonkHorn: () => void;
  onToggleSentry: () => void;
  onTogglePassiveKey: (enabled: boolean) => void;
}

interface QuickActionDef {
  id: QuickControlId;
  label: string;
  icon: (large: boolean) => React.ReactNode;
  active: boolean;
  activeTone?: 'red' | 'cyan' | 'amber' | 'emerald';
  onClick: () => void;
}

export const VehicleOverviewTab: React.FC<VehicleOverviewTabProps> = ({
  locale,
  model,
  paint,
  bleConnected,
  telemetry,
  simState,
  confirmation,
  onOpenCustomize,
  onNavigate,
  onReorderQuickControls,
  onToggleLock,
  onToggleClimate,
  onToggleWindows,
  onToggleHazards,
  onFlashLights,
  onToggleFogLights,
  onToggleMirrors,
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
  const [reorderMode, setReorderMode] = useState(false);
  const [draggingId, setDraggingId] = useState<QuickControlId | null>(null);
  const [dragOverId, setDragOverId] = useState<QuickControlId | null>(null);
  const longPressTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const longPressTriggeredRef = useRef(false);

  useEffect(() => {
    return () => {
      if (longPressTimerRef.current) clearTimeout(longPressTimerRef.current);
    };
  }, []);

  const isCharging = telemetry.charging.state === 'Charging';
  const locked = telemetry.locked ?? true;
  const frunkOpen = telemetry.frunkOpen ?? false;
  const trunkOpen = telemetry.trunkOpen ?? false;
  const battery = telemetry.battery ?? 0;
  const rangeKm = telemetry.rangeKm ?? 0;
  const lowBattery = isLowBatteryWarning(telemetry.battery);
  const userCarDistKm = haversineDistanceKm(simState.userLocation, simState.vehicleLocation);
  const chargeEtaText = formatChargeEta(telemetry.charging.minutesToFull, locale);
  const driveWarnings = getDriveSafetyWarnings(telemetry);

  const actionMap: Record<QuickControlId, QuickActionDef> = {
    doors: {
      id: 'doors',
      label: t.doors,
      icon: (lg) =>
        locked ? (
          <Lock className={lg ? 'w-5 h-5' : 'w-4 h-4'} />
        ) : (
          <Unlock className={lg ? 'w-5 h-5' : 'w-4 h-4'} />
        ),
      active: !locked,
      activeTone: 'red',
      onClick: onToggleLock,
    },
    climate: {
      id: 'climate',
      label: t.climate,
      icon: (lg) => <Snowflake className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.climateOn,
      activeTone: 'cyan',
      onClick: onToggleClimate,
    },
    frunk: {
      id: 'frunk',
      label: t.frunk,
      icon: (lg) => <TeslaFrunkIcon className={lg ? 'w-[22px] h-[22px]' : 'w-5 h-5'} />,
      active: frunkOpen,
      activeTone: 'red',
      onClick: onToggleFrunk,
    },
    trunk: {
      id: 'trunk',
      label: t.trunk,
      icon: (lg) => <TeslaTrunkIcon className={lg ? 'w-[22px] h-[22px]' : 'w-5 h-5'} />,
      active: trunkOpen,
      activeTone: 'red',
      onClick: onToggleTrunk,
    },
    port: {
      id: 'port',
      label: t.chargePort,
      icon: (lg) => <Zap className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.chargePortOpen,
      activeTone: 'emerald',
      onClick: onToggleChargePort,
    },
    windows: {
      id: 'windows',
      label: t.windows,
      icon: (lg) => <Wind className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.windowPositionPct > 0 || simState.windowsVented,
      activeTone: 'cyan',
      onClick: onToggleWindows,
    },
    hazards: {
      id: 'hazards',
      label: t.hazards,
      icon: (lg) => <ShieldAlert className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.hazardsOn,
      activeTone: 'amber',
      onClick: onToggleHazards,
    },
    lights: {
      id: 'lights',
      label: t.lights,
      icon: (lg) => <Flashlight className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.headlightsOn || simState.lightsFlashing,
      activeTone: 'cyan',
      onClick: onFlashLights,
    },
    fog_lights: {
      id: 'fog_lights',
      label: t.fogLights,
      icon: (lg) => <CloudFog className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.fogLightsOn,
      activeTone: 'amber',
      onClick: onToggleFogLights,
    },
    mirrors: {
      id: 'mirrors',
      label: t.mirrors,
      icon: (lg) => <FlipHorizontal2 className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.mirrorsFolded,
      activeTone: 'amber',
      onClick: onToggleMirrors,
    },
    wake: {
      id: 'wake',
      label: t.wake,
      icon: (lg) => <Sun className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: !telemetry.asleep,
      activeTone: 'emerald',
      onClick: onWakeVehicle,
    },
    honk: {
      id: 'honk',
      label: t.honk,
      icon: (lg) => <Bell className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: false,
      activeTone: 'amber',
      onClick: onHonkHorn,
    },
    sentry: {
      id: 'sentry',
      label: t.sentry,
      icon: (lg) => <Eye className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: simState.sentryOn,
      activeTone: 'red',
      onClick: onToggleSentry,
    },
    ble: {
      id: 'ble',
      label: t.navBleKey.split(' ')[0],
      icon: (lg) => <Power className={lg ? 'w-5 h-5' : 'w-4 h-4'} />,
      active: bleConnected,
      activeTone: 'emerald',
      onClick: () => onNavigate('ble_key'),
    },
  };

  const orderedActions = simState.quickControlsOrder
    .map((id) => actionMap[id])
    .filter((item): item is QuickActionDef => Boolean(item));

  const collapsedFive = orderedActions.slice(0, 5);

  const getActiveClasses = (act: QuickActionDef) => {
    if (!act.active) {
      return 'border-zinc-800 bg-[#141418] text-zinc-200 hover:border-zinc-600';
    }
    switch (act.activeTone) {
      case 'cyan':
        return 'border-cyan-400/60 bg-cyan-950/35 text-cyan-200 shadow-[0_0_12px_rgba(0,209,255,0.16)]';
      case 'emerald':
        return 'border-emerald-500/65 bg-emerald-950/35 text-emerald-200 shadow-[0_0_12px_rgba(16,185,129,0.16)]';
      case 'amber':
        return 'border-amber-500/65 bg-amber-950/35 text-amber-200 shadow-[0_0_12px_rgba(245,158,11,0.16)]';
      default:
        return 'border-red-500/70 bg-red-950/40 text-red-200 shadow-[0_0_12px_rgba(232,33,39,0.18)]';
    }
  };

  const startLongPress = () => {
    longPressTriggeredRef.current = false;
    if (longPressTimerRef.current) clearTimeout(longPressTimerRef.current);
    longPressTimerRef.current = setTimeout(() => {
      longPressTriggeredRef.current = true;
      if (typeof navigator !== 'undefined' && 'vibrate' in navigator) {
        try {
          navigator.vibrate(22);
        } catch {
          // Ignore unsupported vibrate
        }
      }
      setReorderMode(true);
    }, 380);
  };

  const cancelLongPress = () => {
    if (longPressTimerRef.current) {
      clearTimeout(longPressTimerRef.current);
      longPressTimerRef.current = null;
    }
  };

  const handleMoveItem = (fromIndex: number, toIndex: number) => {
    if (fromIndex === toIndex) return;
    const nextOrder = reorderQuickControls(simState.quickControlsOrder, fromIndex, toIndex);
    onReorderQuickControls(nextOrder);
  };

  const formatWarningNames = () =>
    driveWarnings
      .map((w) => (w === 'frunk' ? t.frunk : w === 'trunk' ? t.trunk : t.chargePort))
      .join(' · ');

  return (
    <div className="space-y-3.5">
      {/* Clean Hero Header: Battery/Range + Inline Status on left; Prominent Model Name on top-right (VIN-detected, editable in Settings) */}
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0 space-y-1">
          <div className="flex items-center gap-2 text-sm tabular-nums">
            <span className="inline-flex items-center gap-1.5 font-mono font-bold text-zinc-100">
              <BatteryCharging
                className={`w-4 h-4 ${isCharging ? 'text-emerald-400' : 'text-amber-400'}`}
              />
              {battery}%
            </span>
            <span className="text-zinc-500">·</span>
            <span className="font-mono font-semibold text-zinc-200">{rangeKm} km</span>
          </div>
          <div className="flex items-center gap-1.5 text-[11px] font-medium">
            <span
              className={`font-mono font-extrabold ${
                isCharging
                  ? 'text-zinc-400'
                  : simState.gear === 'D'
                  ? 'text-cyan-400'
                  : simState.gear === 'R'
                  ? 'text-red-500'
                  : simState.gear === 'N'
                  ? 'text-amber-400'
                  : 'text-zinc-400'
              }`}
            >
              {isCharging ? 'P' : simState.gear}
            </span>
            <span className="text-zinc-600">·</span>
            <span className={locked ? 'text-zinc-400' : 'text-red-400'}>
              {locked ? t.lockedLabel : t.unlockedLabel}
            </span>
            <span className="text-zinc-600">·</span>
            <span className={telemetry.asleep ? 'text-amber-400' : 'text-emerald-400'}>
              {telemetry.asleep ? t.asleepLabel : t.awakeLabel}
            </span>
          </div>
        </div>

        <h2
          data-testid="hero-model-title"
          className="text-xl font-bold tracking-tight text-zinc-100 leading-tight whitespace-nowrap shrink-0"
        >
          {model.name}
        </h2>
      </div>

      {/* 3/4 Painted Hero Vehicle Stage with Live Optical & Mechanical Animations */}
      <div className="relative rounded-2xl border border-zinc-800/80 bg-[#09090b] px-1 pt-1 pb-3 overflow-hidden">
        <TeslaHeroVehicleSvg
          model={model}
          paint={paint}
          isCharging={isCharging}
          chargePortOpen={simState.chargePortOpen}
          lightsFlashing={simState.lightsFlashing}
          headlightsOn={simState.headlightsOn}
          fogLightsOn={simState.fogLightsOn}
          taillightsOn={simState.taillightsOn}
          brakePressed={simState.brakePressed}
          hazardsOn={simState.hazardsOn}
          frunkOpen={frunkOpen}
          trunkOpen={trunkOpen}
          windowPositionPct={simState.windowPositionPct}
          mirrorsFolded={simState.mirrorsFolded}
          gear={isCharging ? 'P' : simState.gear}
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
                {battery}% · {telemetry.charging.powerKw ?? 0} kW · {chargeEtaText}
              </span>
            </button>
          )}
          {simState.chargePortOpen && !isCharging && (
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

      {/* 1-Slot Safety / Low-Battery Alert Banner (Drive/Speed Safety has top priority; strictly ignores windowsOpen) */}
      {driveWarnings.length > 0 ? (
        <div
          role="alert"
          data-testid="drive-safety-banner"
          className="rounded-xl border border-red-500/80 bg-red-950/70 px-3 py-2.5 flex items-center gap-2 text-xs text-red-100 shadow-[0_0_16px_rgba(232,33,39,0.3)]"
        >
          <AlertTriangle className="w-4 h-4 text-red-400 shrink-0 animate-pulse" />
          <p className="leading-snug font-medium">
            {t.driveSafetyAlert}: <span className="font-bold text-white">{formatWarningNames()}</span>
            {telemetry.speed >= 3 && (
              <span className="ml-1.5 font-mono text-[10.5px] text-red-200">
                ({telemetry.speed} km/h)
              </span>
            )}
          </p>
        </div>
      ) : lowBattery ? (
        <div
          role="alert"
          data-testid="low-battery-banner"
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
      ) : null}

      {/* Command Confirmation Indicator (only shown while actively confirming/confirmed) */}
      {confirmation && (
        <div className="flex items-center justify-end gap-2 px-0.5 text-[11px]">
          <span
            className={`inline-flex items-center gap-1 font-medium ${
              confirmation.phase === 'confirmed' ? 'text-emerald-400' : 'text-amber-300'
            }`}
          >
            <CheckCircle2 className="w-3 h-3" />
            <span className="truncate max-w-[200px]">
              {confirmation.phase === 'confirmed' ? t.confirmedCmd : t.confirmingCmd}
            </span>
          </span>
        </div>
      )}

      {/* Official Tesla-Style Quick Controls Bar (5 Pure Icons Collapsed + Unclipped Drag & Drop Expanded) */}
      <div className="space-y-2" data-testid="quick-controls-section">
        {!expanded ? (
          /* Collapsed State: 5 Clean Pure Icons in a single horizontal row (Zero Text Labels) */
          <div
            data-testid="quick-controls-collapsed"
            className="grid grid-cols-5 gap-1.5"
          >
            {collapsedFive.map((act) => (
              <button
                key={act.id}
                type="button"
                onClick={act.onClick}
                aria-label={act.label}
                title={act.label}
                className={`min-h-[54px] rounded-2xl border flex items-center justify-center transition-all active:scale-95 ${getActiveClasses(
                  act
                )}`}
              >
                {act.icon(true)}
              </button>
            ))}
          </div>
        ) : (
          /* Expanded State: All commands with icons + full unclipped labels + Long-Press Drag & Drop */
          <div className="space-y-2" data-testid="quick-controls-expanded">
            <div className="flex items-center justify-between gap-2 px-0.5">
              <span className="text-[10px] text-zinc-400 leading-tight">
                {reorderMode ? t.reorderActiveBanner : t.reorderHint}
              </span>
              <div className="flex items-center gap-1.5 shrink-0">
                <span className="inline-flex items-center gap-1 rounded-md border border-zinc-800 bg-[#121216] px-1.5 py-0.5 text-[9px] text-zinc-400">
                  <Cloud
                    className={`w-2.5 h-2.5 ${
                      simState.googleAccount ? 'text-cyan-400' : 'text-zinc-500'
                    }`}
                  />
                  <span>{simState.googleAccount ? t.cloudSyncedBadge : t.localCacheBadge}</span>
                </span>
                <button
                  type="button"
                  onClick={() => setReorderMode((r) => !r)}
                  aria-label={reorderMode ? t.reorderDone : 'Reorder controls'}
                  className={`inline-flex items-center gap-1 rounded-lg border px-2 py-1 text-[10px] font-semibold transition-colors ${
                    reorderMode
                      ? 'border-cyan-400/70 bg-cyan-950/50 text-cyan-200'
                      : 'border-zinc-700 bg-[#141418] text-zinc-300 hover:border-zinc-500'
                  }`}
                >
                  {reorderMode ? (
                    <>
                      <Check className="w-3 h-3" />
                      <span>{t.reorderDone}</span>
                    </>
                  ) : (
                    <GripVertical className="w-3 h-3" />
                  )}
                </button>
              </div>
            </div>

            {/* 3-Column Grid ensures ZERO ellipsis clipping on Georgian labels (ავარიული, საბარგული, გაღვიძება, ნისლის ფარი) */}
            <div className="grid grid-cols-3 gap-1.5">
              {orderedActions.map((act, idx) => {
                const isPinnedTop5 = idx < 5;
                const isDragging = draggingId === act.id;
                const isDragOver = dragOverId === act.id && draggingId !== act.id;

                return (
                  <div
                    key={act.id}
                    draggable={reorderMode}
                    onDragStart={(e) => {
                      if (!reorderMode) return;
                      setDraggingId(act.id);
                      e.dataTransfer.effectAllowed = 'move';
                      e.dataTransfer.setData('text/plain', act.id);
                    }}
                    onDragOver={(e) => {
                      if (!reorderMode) return;
                      e.preventDefault();
                      setDragOverId(act.id);
                    }}
                    onDragLeave={() => {
                      if (dragOverId === act.id) setDragOverId(null);
                    }}
                    onDrop={(e) => {
                      e.preventDefault();
                      if (!reorderMode || !draggingId) return;
                      const fromIndex = simState.quickControlsOrder.indexOf(draggingId);
                      const toIndex = simState.quickControlsOrder.indexOf(act.id);
                      handleMoveItem(fromIndex, toIndex);
                      setDraggingId(null);
                      setDragOverId(null);
                    }}
                    onDragEnd={() => {
                      setDraggingId(null);
                      setDragOverId(null);
                    }}
                    className={`relative rounded-xl border transition-all ${getActiveClasses(act)} ${
                      reorderMode ? 'ring-1 ring-cyan-400/40 cursor-grab active:cursor-grabbing' : ''
                    } ${isDragging ? 'opacity-45 scale-95' : ''} ${
                      isDragOver ? 'ring-2 ring-cyan-400 scale-[1.03]' : ''
                    }`}
                  >
                    {/* Top-5 Slot Indicator Badge */}
                    {isPinnedTop5 && (
                      <span
                        className={`pointer-events-none absolute top-1 left-1.5 text-[8.5px] font-mono font-bold ${
                          reorderMode ? 'text-cyan-300' : 'text-zinc-500'
                        }`}
                      >
                        {idx + 1}
                      </span>
                    )}

                    <button
                      type="button"
                      onPointerDown={startLongPress}
                      onPointerUp={cancelLongPress}
                      onPointerLeave={cancelLongPress}
                      onPointerCancel={cancelLongPress}
                      onClick={() => {
                        if (longPressTriggeredRef.current) {
                          longPressTriggeredRef.current = false;
                          return;
                        }
                        if (!reorderMode) {
                          act.onClick();
                        }
                      }}
                      className="w-full min-h-[60px] px-1.5 py-2 flex flex-col items-center justify-center gap-1.5"
                    >
                      {act.icon(false)}
                      <span className="text-[10.5px] font-medium leading-tight text-center whitespace-nowrap">
                        {act.label}
                      </span>
                    </button>

                    {/* Accessible quick left/right swap controls in Reorder Mode (touch & keyboard friendly) */}
                    {reorderMode && (
                      <div className="flex items-center justify-between border-t border-white/10 px-1 py-0.5 bg-black/40 rounded-b-xl">
                        <button
                          type="button"
                          disabled={idx === 0}
                          aria-label={`Move ${act.label} earlier`}
                          onClick={() => handleMoveItem(idx, idx - 1)}
                          className="h-5 w-6 rounded flex items-center justify-center text-cyan-300 hover:bg-cyan-500/20 disabled:opacity-25"
                        >
                          <ArrowLeft className="w-3 h-3" />
                        </button>
                        <GripVertical className="w-3 h-3 text-zinc-500" />
                        <button
                          type="button"
                          disabled={idx === orderedActions.length - 1}
                          aria-label={`Move ${act.label} later`}
                          onClick={() => handleMoveItem(idx, idx + 1)}
                          className="h-5 w-6 rounded flex items-center justify-center text-cyan-300 hover:bg-cyan-500/20 disabled:opacity-25"
                        >
                          <ArrowRight className="w-3 h-3" />
                        </button>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          </div>
        )}

        <button
          type="button"
          onClick={() => {
            setExpanded((e) => {
              if (e) setReorderMode(false);
              return !e;
            });
          }}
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
              ? `${telemetry.charging.powerKw ?? 0} kW · ${chargeEtaText}`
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
          <span className="text-[10px] font-mono text-zinc-400">
            min {simState.tpmsMinBar.toFixed(1)} bar
          </span>
        </div>

        <TeslaSilhouetteSvg
          locked={locked}
          frunkOpen={frunkOpen}
          trunkOpen={trunkOpen}
          chargePortOpen={simState.chargePortOpen}
          isCharging={isCharging}
          mirrorsFolded={simState.mirrorsFolded}
          windowPositionPct={simState.windowPositionPct}
          steeringAngleDeg={simState.steeringAngleDeg}
          headlightsOn={simState.headlightsOn || simState.lightsFlashing}
          fogLightsOn={simState.fogLightsOn}
          taillightsOn={simState.taillightsOn}
          brakePressed={simState.brakePressed}
          hazardsOn={simState.hazardsOn}
          paintHex={paint.hex}
          paintId={paint.id}
          tires={telemetry.tires}
          tpmsMinBar={simState.tpmsMinBar}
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
