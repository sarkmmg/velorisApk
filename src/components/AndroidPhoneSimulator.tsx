import React, { useEffect, useRef, useState } from 'react';
import {
  Activity,
  Bluetooth,
  BluetoothOff,
  CarFront,
  Check,
  ChevronDown,
  Compass,
  Fan,
  Fingerprint,
  Globe,
  KeyRound,
  MapPin,
  Menu,
  Plus,
  Power,
  QrCode,
  RefreshCw,
  Settings,
  ShieldAlert,
  X,
  Zap,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../lib/i18n';
import {
  AppThemeMode,
  isLowBatteryWarning,
  isValidVin,
  LatLngPoint,
  QuickControlId,
  TESLA_MODELS,
  TESLA_PAINTS,
  TeslaModelId,
  VehicleTelemetryPayload,
} from '../lib/teslaProtocol';
import { S3xyDriveWordmark, TeslaMediaLogo } from './TeslaMediaLogo';
import { VehicleOverviewTab } from './simulator/VehicleOverviewTab';
import { ClimateTab } from './simulator/ClimateTab';
import { ChargingTab } from './simulator/ChargingTab';
import { LocationAndChargersTab } from './simulator/LocationAndChargersTab';
import { QrPairTab } from './simulator/QrPairTab';
import { SettingsTab } from './simulator/SettingsTab';
import {
  AppearanceSheet,
  BleKeyTab,
  MediaTab,
  OnboardingOverlay,
  StatusTab,
} from './simulator/BleKeyAndStatusTabs';
import {
  CabinOverheatMode,
  ClimateKeeperMode,
  CommandConfirmationState,
  PhoneScreen,
  SeatPosition,
  SimulatorState,
} from './simulator/types';

export interface AndroidPhoneSimulatorProps {
  locale: AppLocale;
  activeScreen: PhoneScreen;
  onSelectScreen: (screen: PhoneScreen) => void;
  simState: SimulatorState;
  effectiveTheme: AppThemeMode;
  onUpdateState: (patch: Partial<SimulatorState>) => void;
  onSwitchVehicle: (vin: string) => void;
  onAddVehicle: (vin: string, nickname: string, modelId: TeslaModelId) => { ok: boolean; error?: string };
  onUpdateVehicleTpmsMinBar: (tpmsMinBar: number) => void;
  onSetPersonalTheme: (theme: AppThemeMode) => void;
  onSetGlobalDefaultTheme: (theme: AppThemeMode) => void;
  onAddMediaHistory: (title: string, url: string) => void;
  bluetoothEnabled: boolean;
  bleAppEnabled: boolean;
  permissionsGranted: boolean;
  showOnboarding: boolean;
  onCloseOnboarding: () => void;
  onToggleBluetooth: (enabled: boolean) => void;
  onToggleBleAppEnabled: (enabled: boolean) => void;
  onGrantPermissions: () => void;
  bleConnected: boolean;
  bleScanning: boolean;
  discoveredDevices: { localName: string; address: string; rssi: number; isVinMatch?: boolean }[];
  enrollmentStep: 'idle' | 'tap_card' | 'enrolled';
  telemetry: VehicleTelemetryPayload;
  nowMs: number;
  confirmation: CommandConfirmationState | null;
  onRefreshTelemetry: () => void;
  onStartScan: (useVinFilter: boolean) => void;
  onConnectDevice: (localName: string) => void;
  onDisconnectDevice: () => void;
  onStartEnroll: () => void;
  onConfirmCardTap: () => void;
  onLock: () => void;
  onExecuteBiometricCommand: (cmd: 'unlock' | 'trunk' | 'frunk') => void;
  onToggleClimate: () => void;
  onCommitTargetTemp: (tempC: number) => void;
  onCycleSeatHeater: (seat: SeatPosition) => void;
  onToggleSteeringWheel: () => void;
  onToggleDefrost: () => void;
  onToggleBioweapon: () => void;
  onSetKeeperMode: (mode: ClimateKeeperMode) => void;
  onSetCabinOverheat: (mode: CabinOverheatMode) => void;
  onStartCharging: () => void;
  onStopCharging: () => void;
  onToggleChargePort: () => void;
  onToggleChargePortHeater: () => void;
  onCommitChargeLimit: (limitPct: number) => void;
  onCommitChargeAmps: (amps: number) => void;
  onUpdateSchedule: (enabled: boolean, time: string) => void;
  onToggleWindows: () => void;
  onToggleHazards: () => void;
  onFlashLights: () => void;
  onToggleFogLights: () => void;
  onToggleMirrors: () => void;
  onReorderQuickControls: (nextOrder: QuickControlId[]) => void;
  onSaveServerBaseUrl: (url: string) => void;
  onSignInGoogle: () => void;
  onQuickSignInAccount: (email: string, displayName: string) => void;
  onSignOutGoogle: () => void;
  authBusy?: boolean;
  onWakeVehicle: () => void;
  onHonkHorn: () => void;
  onToggleSentry: () => void;
  onToggleSleep: () => void;
  onUpdateUserLocation: (point: LatLngPoint) => void;
  onLinkByQrOrCode: (rawInput: string) => Promise<{ ok: boolean; error?: string }>;
  onDisconnectTrustedDevice: (deviceId: string) => void;
  onSendNow: () => void;
  onWipeReset: () => void;
}

export const AndroidPhoneSimulator: React.FC<AndroidPhoneSimulatorProps> = ({
  locale,
  activeScreen,
  onSelectScreen,
  simState,
  effectiveTheme,
  onUpdateState,
  onSwitchVehicle,
  onAddVehicle,
  onUpdateVehicleTpmsMinBar,
  onSetPersonalTheme,
  onSetGlobalDefaultTheme,
  onAddMediaHistory,
  bluetoothEnabled,
  bleAppEnabled,
  permissionsGranted,
  showOnboarding,
  onCloseOnboarding,
  onToggleBluetooth,
  onToggleBleAppEnabled,
  onGrantPermissions,
  bleConnected,
  bleScanning,
  discoveredDevices,
  enrollmentStep,
  telemetry,
  nowMs,
  confirmation,
  onRefreshTelemetry,
  onStartScan,
  onConnectDevice,
  onDisconnectDevice,
  onStartEnroll,
  onConfirmCardTap,
  onLock,
  onExecuteBiometricCommand,
  onToggleClimate,
  onCommitTargetTemp,
  onCycleSeatHeater,
  onToggleSteeringWheel,
  onToggleDefrost,
  onToggleBioweapon,
  onSetKeeperMode,
  onSetCabinOverheat,
  onStartCharging,
  onStopCharging,
  onToggleChargePort,
  onToggleChargePortHeater,
  onCommitChargeLimit,
  onCommitChargeAmps,
  onUpdateSchedule,
  onToggleWindows,
  onToggleHazards,
  onFlashLights,
  onToggleFogLights,
  onToggleMirrors,
  onReorderQuickControls,
  onSaveServerBaseUrl,
  onSignInGoogle,
  onQuickSignInAccount,
  onSignOutGoogle,
  authBusy = false,
  onWakeVehicle,
  onHonkHorn,
  onToggleSentry,
  onToggleSleep,
  onUpdateUserLocation,
  onLinkByQrOrCode,
  onDisconnectTrustedDevice,
  onSendNow,
  onWipeReset,
}) => {
  const t = STRINGS[locale];
  const scrollBodyRef = useRef<HTMLDivElement | null>(null);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [appearanceOpen, setAppearanceOpen] = useState(false);
  const [garageOpen, setGarageOpen] = useState(false);

  useEffect(() => {
    if (scrollBodyRef.current) {
      scrollBodyRef.current.scrollTop = 0;
    }
  }, [activeScreen]);
  const [newVin, setNewVin] = useState('');
  const [newNickname, setNewNickname] = useState('');
  const [newModelId, setNewModelId] = useState<TeslaModelId>('model_3');
  const [vinError, setVinError] = useState<string | null>(null);
  const [pendingBiometric, setPendingBiometric] = useState<'unlock' | 'trunk' | 'frunk' | null>(
    null
  );

  const model = TESLA_MODELS.find((m) => m.id === simState.modelId) ?? TESLA_MODELS[0];
  const paint = TESLA_PAINTS.find((p) => p.id === simState.paintId) ?? TESLA_PAINTS[0];
  const lowBattery = isLowBatteryWarning(telemetry.battery);
  const isLinked =
    Boolean(simState.googleAccount || simState.linkedUserKey) &&
    !simState.userKey.startsWith('guest_');
  const isClassic = effectiveTheme === 'classic';

  const handleProtectedAction = (cmd: 'unlock' | 'trunk' | 'frunk') => {
    if (simState.requireBiometrics) {
      setPendingBiometric(cmd);
    } else {
      onExecuteBiometricCommand(cmd);
    }
  };

  const handleToggleLock = () => {
    if (telemetry.locked) {
      handleProtectedAction('unlock');
    } else {
      onLock();
    }
  };

  const handleCreateVehicle = () => {
    const cleanVin = newVin.trim().toUpperCase();
    if (!isValidVin(cleanVin)) {
      setVinError(
        locale === 'ka'
          ? 'VIN უნდა შედგებოდეს 17 სიმბოლოსგან (I, O, Q გარეშე)'
          : 'VIN must be 17 valid characters (excluding I, O, Q)'
      );
      return;
    }
    const res = onAddVehicle(
      cleanVin,
      newNickname.trim() || (TESLA_MODELS.find((m) => m.id === newModelId)?.name ?? 'Tesla'),
      newModelId
    );
    if (!res.ok) {
      setVinError(res.error || 'Could not add vehicle');
      return;
    }
    setNewVin('');
    setNewNickname('');
    setVinError(null);
    setGarageOpen(false);
  };

  const drawerSections: {
    title: string;
    items: { id: PhoneScreen; label: string; icon: React.ReactNode; badge?: string }[];
  }[] = [
    {
      title: t.drawerSecVehicle,
      items: [
        { id: 'vehicle', label: t.tabVehicle, icon: <CarFront className="w-4 h-4" /> },
        {
          id: 'climate',
          label: t.tabClimate,
          icon: <Fan className="w-4 h-4" />,
          badge: `${telemetry.insideTemp ?? 21}°C`,
        },
        {
          id: 'charging',
          label: t.tabCharging,
          icon: <Zap className="w-4 h-4" />,
          badge: `${telemetry.battery ?? 0}%`,
        },
        { id: 'status', label: t.navStatus, icon: <Activity className="w-4 h-4" /> },
      ],
    },
    {
      title: t.drawerSecMap,
      items: [
        { id: 'location', label: t.tabLocation, icon: <Compass className="w-4 h-4" /> },
        {
          id: 'chargers',
          label: t.tabChargersGe,
          icon: <MapPin className="w-4 h-4" />,
          badge: lowBattery ? '≤20%' : 'GE',
        },
      ],
    },
    {
      title: t.drawerSecServices,
      items: [
        {
          id: 'qr_pair',
          label: t.navQrPair,
          icon: <QrCode className="w-4 h-4" />,
          badge: isLinked ? 'QR' : undefined,
        },
        { id: 'media', label: t.tabMedia, icon: <Globe className="w-4 h-4" /> },
      ],
    },
    {
      title: t.drawerSecSystem,
      items: [
        { id: 'ble_key', label: t.navBleKey, icon: <KeyRound className="w-4 h-4" /> },
        { id: 'settings', label: t.navSettings, icon: <Settings className="w-4 h-4" /> },
      ],
    },
  ];

  const bottomTabs: { id: PhoneScreen; label: string; icon: React.ReactNode }[] = [
    { id: 'vehicle', label: t.tabVehicle, icon: <CarFront className="w-4 h-4" /> },
    { id: 'climate', label: t.tabClimate, icon: <Fan className="w-4 h-4" /> },
    { id: 'charging', label: t.tabCharging, icon: <Zap className="w-4 h-4" /> },
    { id: 'location', label: t.tabLocation, icon: <MapPin className="w-4 h-4" /> },
    { id: 'media', label: t.tabMedia, icon: <Globe className="w-4 h-4" /> },
  ];

  const showHardwareBlocker =
    (activeScreen === 'vehicle' || activeScreen === 'ble_key') &&
    (!bluetoothEnabled || !permissionsGranted);

  return (
    <div
      data-theme={effectiveTheme}
      className={`mx-auto w-full max-w-[396px] rounded-[2.4rem] border-[6px] shadow-2xl overflow-hidden flex flex-col relative h-[780px] transition-colors ${
        isClassic ? 'border-zinc-700 bg-[#0A0A0C]' : 'border-zinc-800 bg-[#09090B]'
      }`}
    >
      {/* Android Status Bar */}
      <div className="px-6 pt-3 pb-1.5 flex items-center justify-between text-[11px] font-mono text-zinc-400 bg-[#09090B] shrink-0">
        <span>18:42</span>
        <div className="w-16 h-4 rounded-full bg-zinc-900 border border-zinc-800" />
        <div className="flex items-center gap-1.5">
          {bluetoothEnabled ? (
            <Bluetooth
              className={`w-3 h-3 ${
                bleConnected
                  ? 'text-emerald-400'
                  : bleScanning
                  ? 'text-amber-400'
                  : 'text-red-500'
              }`}
            />
          ) : (
            <BluetoothOff className="w-3 h-3 text-red-500" />
          )}
          <span className={`tabular-nums ${lowBattery ? 'text-red-400 font-bold' : ''}`}>
            {telemetry.battery ?? 78}%
          </span>
        </div>
      </div>

      {/* S3XY Drive Top App Bar with Multi-Vehicle VIN Switcher */}
      <div className="px-3 py-2 border-b border-zinc-800/80 bg-[#09090B] flex items-center justify-between gap-1.5 shrink-0">
        <div className="flex items-center gap-1.5 min-w-0">
          <button
            type="button"
            onClick={() => setDrawerOpen(true)}
            aria-label="Open navigation menu"
            className="h-9 w-9 rounded-xl border border-zinc-800 bg-[#121216] flex items-center justify-center text-zinc-200 hover:border-zinc-600 shrink-0 transition-colors"
          >
            <Menu className="w-4 h-4" />
          </button>

          <TeslaMediaLogo className="w-7 h-7 shrink-0" />

          {/* Top-Header Multi-Vehicle VIN Switcher Button */}
          <button
            type="button"
            onClick={() => setGarageOpen(true)}
            aria-label={t.switchVehicleTitle}
            data-testid="header-vehicle-switcher"
            className="min-w-0 text-left rounded-xl px-1.5 py-1 hover:bg-zinc-900/90 transition-colors"
          >
            <div className="flex items-center gap-1">
              {isClassic ? (
                <span className="text-[12.5px] font-extrabold tracking-tight leading-tight text-zinc-100 truncate">
                  S3XY Drive
                </span>
              ) : (
                <S3xyDriveWordmark className="text-[12.5px] font-extrabold tracking-tight leading-tight" />
              )}
              <ChevronDown className="w-3 h-3 text-zinc-400 shrink-0" />
            </div>
            <p className="text-[9.5px] text-zinc-400 truncate tabular-nums font-mono">
              {model.name} · {simState.vin ? simState.vin.slice(-4) : 'VIN'} · {telemetry.battery ?? 0}%
            </p>
          </button>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={() => onSelectScreen('qr_pair')}
            aria-label={t.navQrPair}
            className={`h-8 w-8 rounded-xl border flex items-center justify-center transition-colors ${
              isLinked
                ? 'border-cyan-500/40 bg-cyan-950/30 text-cyan-300'
                : 'border-zinc-800 bg-[#121216] text-cyan-300 hover:border-zinc-600'
            }`}
          >
            <QrCode className="w-3.5 h-3.5" />
          </button>

          <button
            type="button"
            onClick={() => onSelectScreen('ble_key')}
            aria-label={t.navBleKey}
            data-testid="topbar-bluetooth-btn"
            data-bt-status={
              !bleAppEnabled
                ? 'app_off'
                : !bluetoothEnabled
                ? 'off'
                : bleConnected
                ? 'connected'
                : bleScanning
                ? 'connecting'
                : 'disconnected'
            }
            className={`h-8 w-8 rounded-xl border flex items-center justify-center transition-colors ${
              !bleAppEnabled
                ? 'border-zinc-800 bg-[#121216] text-zinc-500'
                : bluetoothEnabled && bleConnected
                ? 'border-emerald-500/50 bg-emerald-950/35 text-emerald-400'
                : bluetoothEnabled && bleScanning
                ? 'border-amber-500/50 bg-amber-950/35 text-amber-400'
                : 'border-red-500/60 bg-red-950/40 text-red-500'
            }`}
          >
            {bleAppEnabled && bluetoothEnabled ? (
              <Bluetooth className="w-3.5 h-3.5" />
            ) : (
              <BluetoothOff className="w-3.5 h-3.5" />
            )}
          </button>

          <button
            type="button"
            onClick={onRefreshTelemetry}
            disabled={!bleAppEnabled}
            aria-label="Refresh telemetry"
            className={`h-8 w-8 rounded-xl border flex items-center justify-center transition-colors ${
              bleAppEnabled
                ? 'border-zinc-800 bg-[#121216] text-zinc-300 hover:border-zinc-600'
                : 'border-zinc-800/70 bg-[#121216] text-zinc-600 cursor-not-allowed'
            }`}
          >
            <RefreshCw className="w-3.5 h-3.5" />
          </button>

          <button
            type="button"
            onClick={() => onToggleBleAppEnabled(!bleAppEnabled)}
            aria-label={bleAppEnabled ? t.blePowerTurnOff : t.blePowerTurnOn}
            title={bleAppEnabled ? t.blePowerTurnOff : t.blePowerTurnOn}
            data-testid="topbar-ble-power-btn"
            data-ble-enabled={bleAppEnabled ? 'true' : 'false'}
            className={`h-8 w-8 rounded-xl border flex items-center justify-center transition-colors ${
              bleAppEnabled
                ? bleConnected
                  ? 'border-zinc-800 bg-[#121216] text-emerald-400 hover:border-zinc-600'
                  : 'border-zinc-800 bg-[#121216] text-zinc-200 hover:border-zinc-600'
                : 'border-red-500/80 bg-red-950/50 text-red-400 hover:bg-red-950/70'
            }`}
          >
            <Power className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      {!bleAppEnabled && (
        <button
          type="button"
          onClick={() => onToggleBleAppEnabled(true)}
          data-testid="ble-disabled-banner"
          className="w-full px-3.5 py-2 bg-red-950/50 border-b border-red-500/40 flex items-center gap-2 text-left text-[11px] text-zinc-100 hover:bg-red-950/70 transition-colors shrink-0"
        >
          <Power className="w-3.5 h-3.5 text-red-400 shrink-0" />
          <span className="leading-snug">{t.bleDisabledBanner}</span>
        </button>
      )}

      {/* Main Scrollable Screen Body */}
      <div ref={scrollBodyRef} className="flex-1 overflow-y-auto px-3.5 py-3.5 space-y-3.5">
        {showHardwareBlocker ? (
          !bluetoothEnabled ? (
            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-5 text-center space-y-3 mt-8">
              <BluetoothOff className="w-8 h-8 text-amber-400 mx-auto" />
              <p className="text-sm font-semibold text-zinc-100">{t.bluetoothOffTitle}</p>
              <p className="text-xs text-zinc-400 leading-relaxed">{t.bluetoothOffDesc}</p>
              <button
                type="button"
                onClick={() => onToggleBluetooth(true)}
                className="w-full min-h-[42px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
              >
                {t.enableBluetooth}
              </button>
            </div>
          ) : (
            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-5 text-center space-y-3 mt-8">
              <ShieldAlert className="w-8 h-8 text-amber-400 mx-auto" />
              <p className="text-sm font-semibold text-zinc-100">{t.permDeniedTitle}</p>
              <p className="text-xs text-zinc-400 leading-relaxed">{t.permDeniedDesc}</p>
              <button
                type="button"
                onClick={onGrantPermissions}
                className="w-full min-h-[42px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
              >
                {t.grantPerms}
              </button>
            </div>
          )
        ) : (
          <>
            {activeScreen === 'vehicle' && (
              <VehicleOverviewTab
                locale={locale}
                model={model}
                paint={paint}
                bleConnected={bleConnected}
                telemetry={telemetry}
                simState={simState}
                nowMs={nowMs}
                confirmation={confirmation}
                onOpenCustomize={() => setAppearanceOpen(true)}
                onNavigate={onSelectScreen}
                onReorderQuickControls={onReorderQuickControls}
                onToggleLock={handleToggleLock}
                onToggleClimate={onToggleClimate}
                onToggleWindows={onToggleWindows}
                onToggleHazards={onToggleHazards}
                onFlashLights={onFlashLights}
                onToggleFogLights={onToggleFogLights}
                onToggleMirrors={onToggleMirrors}
                onToggleFrunk={() => handleProtectedAction('frunk')}
                onToggleTrunk={() => handleProtectedAction('trunk')}
                onToggleChargePort={onToggleChargePort}
                onWakeVehicle={onWakeVehicle}
                onHonkHorn={onHonkHorn}
                onToggleSentry={onToggleSentry}
                onTogglePassiveKey={(enabled) => onUpdateState({ passivePhoneKey: enabled })}
              />
            )}

            {activeScreen === 'climate' && (
              <ClimateTab
                locale={locale}
                paint={paint}
                telemetry={telemetry}
                simState={simState}
                onToggleClimate={onToggleClimate}
                onCommitTargetTemp={onCommitTargetTemp}
                onCycleSeatHeater={onCycleSeatHeater}
                onToggleSteeringWheel={onToggleSteeringWheel}
                onToggleDefrost={onToggleDefrost}
                onToggleBioweapon={onToggleBioweapon}
                onToggleWindows={onToggleWindows}
                onSetKeeperMode={onSetKeeperMode}
                onSetCabinOverheat={onSetCabinOverheat}
              />
            )}

            {activeScreen === 'charging' && (
              <ChargingTab
                locale={locale}
                model={model}
                paint={paint}
                telemetry={telemetry}
                simState={simState}
                onStartCharging={onStartCharging}
                onStopCharging={onStopCharging}
                onToggleChargePort={onToggleChargePort}
                onToggleChargePortHeater={onToggleChargePortHeater}
                onCommitChargeLimit={onCommitChargeLimit}
                onCommitChargeAmps={onCommitChargeAmps}
                onUpdateSchedule={onUpdateSchedule}
                onOpenGeorgiaChargers={() => onSelectScreen('chargers')}
              />
            )}

            {(activeScreen === 'location' || activeScreen === 'chargers') && (
              <LocationAndChargersTab
                locale={locale}
                initialMode={activeScreen === 'chargers' ? 'chargers' : 'location'}
                telemetry={telemetry}
                simState={simState}
                onUpdateUserLocation={onUpdateUserLocation}
                onToggleChargePortHeater={onToggleChargePortHeater}
              />
            )}

            {activeScreen === 'qr_pair' && (
              <QrPairTab
                locale={locale}
                isLinked={isLinked}
                userKey={simState.userKey}
                googleAccount={simState.googleAccount}
                authBusy={authBusy}
                onLinkByQrOrCode={onLinkByQrOrCode}
                onSignInGoogle={onSignInGoogle}
                onSignOutGoogle={onSignOutGoogle}
              />
            )}

            {activeScreen === 'ble_key' && (
              <BleKeyTab
                locale={locale}
                vin={simState.vin}
                bleConnected={bleConnected}
                bleScanning={bleScanning}
                discoveredDevices={discoveredDevices}
                enrollmentStep={enrollmentStep}
                locked={telemetry.locked ?? true}
                onChangeVin={(vin) => onUpdateState({ vin })}
                onStartScan={onStartScan}
                onConnectDevice={onConnectDevice}
                onDisconnectDevice={onDisconnectDevice}
                onStartEnroll={onStartEnroll}
                onConfirmCardTap={onConfirmCardTap}
                onLock={onLock}
                onUnlock={() => handleProtectedAction('unlock')}
              />
            )}

            {activeScreen === 'status' && (
              <StatusTab
                locale={locale}
                paintId={paint.id}
                paintHex={paint.hex}
                tpmsMinBar={simState.tpmsMinBar}
                telemetry={telemetry}
                onToggleSleep={onToggleSleep}
              />
            )}

            {activeScreen === 'media' && (
              <MediaTab
                locale={locale}
                serverBaseUrl={simState.serverBaseUrl}
                userKey={simState.userKey}
                history={simState.mediaHistory}
                onAddHistory={onAddMediaHistory}
              />
            )}

            {activeScreen === 'settings' && (
              <SettingsTab
                locale={locale}
                model={model}
                paint={paint}
                simState={simState}
                effectiveTheme={effectiveTheme}
                nowMs={nowMs}
                authBusy={authBusy}
                onUpdateState={onUpdateState}
                onUpdateVehicleTpmsMinBar={onUpdateVehicleTpmsMinBar}
                onSetPersonalTheme={onSetPersonalTheme}
                onSetGlobalDefaultTheme={onSetGlobalDefaultTheme}
                onSaveServerBaseUrl={onSaveServerBaseUrl}
                onSignInGoogle={onSignInGoogle}
                onQuickSignInAccount={onQuickSignInAccount}
                onSignOutGoogle={onSignOutGoogle}
                onDisconnectTrustedDevice={onDisconnectTrustedDevice}
                onOpenQrPair={() => onSelectScreen('qr_pair')}
                onOpenCustomize={() => setAppearanceOpen(true)}
                onSendNow={onSendNow}
                onWipeReset={onWipeReset}
              />
            )}
          </>
        )}
      </div>

      {/* Material 3 Bottom Navigation Bar (5 Flagship Tabs) */}
      <nav
        aria-label="S3XY Drive mobile navigation"
        className="grid grid-cols-5 border-t border-zinc-800/90 bg-[#0d0d10] px-1 py-2 shrink-0"
      >
        {bottomTabs.map((item) => {
          const isActive =
            activeScreen === item.id ||
            (item.id === 'location' && activeScreen === 'chargers');
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectScreen(item.id)}
              className={`min-h-[44px] flex flex-col items-center justify-center gap-1 rounded-xl text-[9.5px] font-medium transition-colors ${
                isActive
                  ? isClassic
                    ? 'text-zinc-100 bg-zinc-800/70'
                    : 'text-red-500 bg-red-950/25'
                  : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              {item.icon}
              <span className="truncate max-w-[64px]">{item.label}</span>
            </button>
          );
        })}
      </nav>

      {/* Multi-Vehicle VIN Garage Switcher Modal */}
      {garageOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={t.switchVehicleTitle}
          className="absolute inset-0 z-30 bg-black/80 backdrop-blur-sm flex items-end"
        >
          <div className="w-full max-h-[82%] overflow-y-auto rounded-t-3xl border-t border-zinc-700 bg-[#141418] p-4 space-y-4">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="text-sm font-bold text-zinc-100">{t.switchVehicleTitle}</h3>
                <p className="text-[10px] font-mono text-cyan-300">
                  /teslamedia/{simState.userKey}/vehicles/&#123;VIN&#125;
                </p>
              </div>
              <button
                type="button"
                onClick={() => setGarageOpen(false)}
                aria-label={t.done}
                className="h-8 w-8 rounded-full bg-zinc-800 flex items-center justify-center text-zinc-300 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Existing Vehicles List */}
            <div className="space-y-2">
              {simState.vehicles.map((v) => {
                const isSelected = v.vin === simState.vin;
                const vModel = TESLA_MODELS.find((m) => m.id === v.modelId) ?? TESLA_MODELS[0];
                const vPaint = TESLA_PAINTS.find((p) => p.id === v.paintId) ?? TESLA_PAINTS[0];
                return (
                  <button
                    key={v.vin}
                    type="button"
                    onClick={() => {
                      onSwitchVehicle(v.vin);
                      setGarageOpen(false);
                    }}
                    className={`w-full rounded-xl border p-3 flex items-center justify-between gap-2 text-left transition-colors ${
                      isSelected
                        ? 'border-cyan-400/70 bg-cyan-950/25'
                        : 'border-zinc-800 bg-[#0d0d11] hover:border-zinc-600'
                    }`}
                  >
                    <div className="flex items-center gap-2.5 min-w-0">
                      <span
                        className="w-3.5 h-3.5 rounded-full border border-white/25 shrink-0"
                        style={{ backgroundColor: vPaint.hex }}
                      />
                      <div className="min-w-0">
                        <p className="text-xs font-bold text-zinc-100 truncate">
                          {v.nickname || vModel.name}
                        </p>
                        <p className="text-[10px] font-mono text-zinc-400 truncate">
                          {v.vin} · min {v.tpmsMinBar.toFixed(1)} bar
                        </p>
                      </div>
                    </div>
                    {isSelected && <Check className="w-4 h-4 text-cyan-300 shrink-0" />}
                  </button>
                );
              })}
            </div>

            {/* Add New Vehicle VIN Form */}
            <div className="rounded-2xl border border-zinc-800 bg-[#0d0d11] p-3 space-y-2.5">
              <p className="text-xs font-semibold text-zinc-200 flex items-center gap-1.5">
                <Plus className="w-3.5 h-3.5 text-red-400" />
                <span>{t.addVehicleBtn}</span>
              </p>
              <input
                type="text"
                maxLength={17}
                value={newVin}
                onChange={(e) => {
                  setNewVin(e.target.value.toUpperCase());
                  if (vinError) setVinError(null);
                }}
                placeholder={t.addVehicleVinPlaceholder}
                aria-label="New Vehicle VIN"
                className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-xs font-mono text-zinc-100 placeholder:text-zinc-600 focus:border-cyan-400 focus:outline-none"
              />
              <input
                type="text"
                value={newNickname}
                onChange={(e) => setNewNickname(e.target.value)}
                placeholder={t.addVehicleNamePlaceholder}
                aria-label="New Vehicle Nickname"
                className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-xs text-zinc-100 placeholder:text-zinc-600 focus:border-cyan-400 focus:outline-none"
              />
              <div className="grid grid-cols-3 gap-1.5">
                {TESLA_MODELS.slice(0, 6).map((m) => (
                  <button
                    key={m.id}
                    type="button"
                    onClick={() => setNewModelId(m.id)}
                    className={`rounded-lg border px-2 py-1.5 text-[10.5px] font-medium transition-colors ${
                      newModelId === m.id
                        ? 'border-red-500 bg-red-600 text-white'
                        : 'border-zinc-800 bg-[#09090b] text-zinc-400'
                    }`}
                  >
                    {m.name}
                  </button>
                ))}
              </div>
              {vinError && <p className="text-[11px] text-amber-400">{vinError}</p>}
              <button
                type="button"
                onClick={handleCreateVehicle}
                className="w-full min-h-[38px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700 transition-colors"
              >
                {t.addVehicleBtn}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Categorized Slide-Over Navigation Drawer */}
      {drawerOpen && (
        <div className="absolute inset-0 z-30 flex bg-black/75 backdrop-blur-sm">
          <aside className="w-[278px] h-full bg-[#111115] border-r border-zinc-800 flex flex-col">
            <div className="p-4 border-b border-zinc-800 flex items-center justify-between">
              <div className="flex items-center gap-2.5 min-w-0">
                <TeslaMediaLogo className="w-8 h-8 shrink-0" />
                <div className="min-w-0">
                  <S3xyDriveWordmark className="text-sm font-extrabold" />
                  <p className="text-[10px] font-mono text-cyan-300 truncate">
                    /teslamedia/{simState.userKey}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setDrawerOpen(false)}
                aria-label="Close drawer"
                className="h-8 w-8 rounded-lg bg-zinc-800/80 flex items-center justify-center text-zinc-300 shrink-0"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex-1 overflow-y-auto p-3 space-y-3.5">
              {drawerSections.map((section) => (
                <div key={section.title} className="space-y-1">
                  <p className="px-2.5 text-[10px] font-semibold uppercase tracking-wider text-zinc-500">
                    {section.title}
                  </p>
                  {section.items.map((item) => {
                    const active = activeScreen === item.id;
                    return (
                      <button
                        key={item.id}
                        type="button"
                        onClick={() => {
                          onSelectScreen(item.id);
                          setDrawerOpen(false);
                        }}
                        className={`w-full min-h-[40px] rounded-xl px-3 py-2 flex items-center justify-between gap-2 text-xs font-medium transition-colors ${
                          active
                            ? 'bg-red-600/20 border border-red-500/40 text-red-200'
                            : 'text-zinc-300 hover:bg-zinc-800/70'
                        }`}
                      >
                        <span className="flex items-center gap-2.5 min-w-0">
                          {item.icon}
                          <span className="truncate">{item.label}</span>
                        </span>
                        {item.badge && (
                          <span className="shrink-0 rounded-md bg-zinc-900 border border-zinc-700/80 px-1.5 py-0.5 text-[10px] font-mono text-zinc-300">
                            {item.badge}
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              ))}
            </div>
          </aside>
          <button
            type="button"
            aria-label="Close navigation overlay"
            className="flex-1"
            onClick={() => setDrawerOpen(false)}
          />
        </div>
      )}

      {/* Vehicle Appearance Customizer Bottom Sheet */}
      {appearanceOpen && (
        <AppearanceSheet
          locale={locale}
          selectedModelId={simState.modelId}
          selectedPaintId={simState.paintId}
          onSelectModel={(modelId) => onUpdateState({ modelId })}
          onSelectPaint={(paintId) => onUpdateState({ paintId })}
          onClose={() => setAppearanceOpen(false)}
        />
      )}

      {/* BiometricPrompt Confirmation Dialog */}
      {pendingBiometric && (
        <div
          role="dialog"
          aria-modal="true"
          className="absolute inset-0 z-30 bg-black/75 backdrop-blur-sm flex items-center justify-center p-5"
        >
          <div className="w-full rounded-2xl border border-zinc-700 bg-[#141418] p-5 space-y-4 text-center">
            <Fingerprint className="w-10 h-10 text-red-500 mx-auto" />
            <div className="space-y-1">
              <p className="text-sm font-semibold text-zinc-100">{t.biometricTitle}</p>
              <p className="text-xs text-zinc-400">{t.biometricSubtitle}</p>
            </div>
            <div className="flex flex-col gap-2">
              <button
                type="button"
                onClick={() => {
                  const cmd = pendingBiometric;
                  setPendingBiometric(null);
                  onExecuteBiometricCommand(cmd);
                }}
                className="w-full min-h-[42px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
              >
                {t.biometricConfirm}
              </button>
              <button
                type="button"
                onClick={() => setPendingBiometric(null)}
                className="w-full min-h-[38px] rounded-xl border border-zinc-700 text-xs font-medium text-zinc-300 hover:bg-zinc-800"
              >
                {t.cancel}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Sequential Permissions Onboarding Preview */}
      {showOnboarding && <OnboardingOverlay locale={locale} onFinish={onCloseOnboarding} />}
    </div>
  );
};
