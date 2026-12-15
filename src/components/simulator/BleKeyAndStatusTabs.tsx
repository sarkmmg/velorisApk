import React, { useState } from 'react';
import {
  Battery,
  BatteryCharging,
  Bell,
  Bluetooth,
  Camera,
  CheckCircle2,
  Cpu,
  Gauge,
  KeyRound,
  Lock,
  Moon,
  Radio,
  Share2,
  ShieldCheck,
  Thermometer,
  Unlock,
  X,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  buildShareIntentUrl,
  isValidVin,
  TESLA_MODELS,
  TESLA_PAINTS,
  TeslaModelId,
  VehicleTelemetryPayload,
  vinToBleLocalName,
} from '../../lib/teslaProtocol';
import { S3xyDriveWordmark, TeslaMediaLogo } from '../TeslaMediaLogo';
import { TeslaSilhouetteSvg } from '../TeslaSilhouetteSvg';

/* ========================= BLE KEY TAB ========================= */

interface BleKeyTabProps {
  locale: AppLocale;
  vin: string;
  bleConnected: boolean;
  bleScanning: boolean;
  discoveredDevices: { localName: string; address: string; rssi: number; isVinMatch?: boolean }[];
  enrollmentStep: 'idle' | 'tap_card' | 'enrolled';
  locked: boolean;
  onChangeVin: (vin: string) => void;
  onStartScan: (useVinFilter: boolean) => void;
  onConnectDevice: (localName: string) => void;
  onDisconnectDevice: () => void;
  onStartEnroll: () => void;
  onConfirmCardTap: () => void;
  onLock: () => void;
  onUnlock: () => void;
}

export const BleKeyTab: React.FC<BleKeyTabProps> = ({
  locale,
  vin,
  bleConnected,
  bleScanning,
  discoveredDevices,
  enrollmentStep,
  locked,
  onChangeVin,
  onStartScan,
  onConnectDevice,
  onDisconnectDevice,
  onStartEnroll,
  onConfirmCardTap,
  onLock,
  onUnlock,
}) => {
  const t = STRINGS[locale];
  const [connectMode, setConnectMode] = useState<'scan' | 'vin'>('scan');
  const expectedBle = isValidVin(vin) ? vinToBleLocalName(vin) : '—';

  return (
    <div className="space-y-3.5">
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-3">
        {/* 2-Mode Selector: BLE Scan (default, no VIN required) vs By VIN (optional) */}
        <div
          role="tablist"
          aria-label="BLE connection mode"
          className="grid grid-cols-2 gap-1.5 rounded-xl bg-[#09090b] p-1 border border-zinc-800/90"
        >
          <button
            type="button"
            role="tab"
            aria-selected={connectMode === 'scan'}
            data-testid="ble-mode-scan-btn"
            onClick={() => setConnectMode('scan')}
            className={`min-h-[36px] rounded-lg px-2.5 text-xs font-semibold transition-colors ${
              connectMode === 'scan'
                ? 'bg-red-600 text-white'
                : 'text-zinc-400 hover:text-zinc-200'
            }`}
          >
            {t.bleModeScan}
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={connectMode === 'vin'}
            data-testid="ble-mode-vin-btn"
            onClick={() => setConnectMode('vin')}
            className={`min-h-[36px] rounded-lg px-2.5 text-xs font-semibold transition-colors ${
              connectMode === 'vin'
                ? 'bg-red-600 text-white'
                : 'text-zinc-400 hover:text-zinc-200'
            }`}
          >
            {t.bleModeVin}
          </button>
        </div>

        <p className="text-[11px] leading-relaxed text-zinc-400">
          {connectMode === 'scan' ? t.bleScanModeDesc : t.bleVinModeDesc}
        </p>

        {connectMode === 'vin' && (
          <div className="space-y-2">
            <label htmlFor="sim-ble-vin" className="block text-[11px] text-zinc-400">
              {t.vinLabel}
            </label>
            <input
              id="sim-ble-vin"
              type="text"
              maxLength={17}
              value={vin}
              onChange={(e) => onChangeVin(e.target.value.toUpperCase())}
              className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-xs font-mono text-zinc-100 focus:border-red-500 focus:outline-none"
            />
            <div className="flex items-center justify-between text-[11px]">
              <span className="text-zinc-500">{t.expectedBle}</span>
              <span className="font-mono text-zinc-200">{expectedBle}</span>
            </div>
          </div>
        )}

        {!bleConnected ? (
          <button
            type="button"
            data-testid="ble-scan-btn"
            onClick={() => onStartScan(connectMode === 'vin')}
            className="w-full min-h-[40px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700 flex items-center justify-center gap-2 transition-colors"
          >
            <Radio className="w-3.5 h-3.5" />
            <span>{bleScanning ? `${t.scanBle}...` : t.scanBle}</span>
          </button>
        ) : (
          <button
            type="button"
            data-testid="ble-disconnect-btn"
            onClick={onDisconnectDevice}
            className="w-full min-h-[40px] rounded-xl border border-zinc-700 bg-[#18181b] text-xs font-semibold text-zinc-200 hover:border-red-500 transition-colors"
          >
            {t.disconnect}
          </button>
        )}
      </div>

      {!bleConnected && discoveredDevices.length > 0 && (
        <div className="space-y-2" data-testid="ble-discovered-list">
          {discoveredDevices.map((dev) => (
            <div
              key={dev.address}
              className="rounded-xl border border-zinc-800 bg-[#121216] p-3 flex items-center justify-between gap-2"
            >
              <div className="min-w-0">
                <div className="flex items-center gap-1.5">
                  <p className="text-xs font-mono font-semibold text-zinc-100 truncate">
                    {dev.localName}
                  </p>
                  <span className="shrink-0 rounded bg-emerald-950/60 border border-emerald-500/30 px-1.5 py-0.5 text-[9.5px] font-medium text-emerald-300">
                    {dev.isVinMatch ? 'VIN' : t.bleTeslaBadge}
                  </span>
                </div>
                <p className="text-[10px] font-mono text-zinc-500">
                  {dev.address} · {dev.rssi} dBm
                </p>
              </div>
              <button
                type="button"
                onClick={() => onConnectDevice(dev.localName)}
                className="shrink-0 rounded-lg bg-red-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-red-700"
              >
                {t.connect}
              </button>
            </div>
          ))}
        </div>
      )}

      {bleConnected && (
        <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
          {enrollmentStep === 'idle' && (
            <button
              type="button"
              onClick={onStartEnroll}
              className="w-full min-h-[40px] rounded-xl border border-red-600/60 bg-red-950/30 text-xs font-semibold text-red-200 hover:bg-red-950/60 flex items-center justify-center gap-2 transition-colors"
            >
              <KeyRound className="w-3.5 h-3.5" />
              <span>{t.enrollKey}</span>
            </button>
          )}
          {enrollmentStep === 'tap_card' && (
            <div className="space-y-2.5">
              <p className="text-xs text-zinc-200 leading-relaxed">{t.enrollCardTap}</p>
              <button
                type="button"
                onClick={onConfirmCardTap}
                className="w-full min-h-[40px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
              >
                {t.confirmEnrolled}
              </button>
            </div>
          )}
          {enrollmentStep === 'enrolled' && (
            <div className="flex items-center gap-2 text-xs text-emerald-400 font-medium">
              <CheckCircle2 className="w-4 h-4" />
              <span>StrongBox EC P-256 Whitelisted</span>
            </div>
          )}

          <p className="rounded-lg border border-zinc-800 bg-[#0d0d10] px-2.5 py-2 text-[11px] leading-relaxed text-zinc-400">
            {t.bleKeyRenameTip}
          </p>

          <div className="grid grid-cols-2 gap-2 pt-1">
            <button
              type="button"
              onClick={onLock}
              className={`min-h-[42px] rounded-xl border text-xs font-semibold flex items-center justify-center gap-1.5 ${
                locked
                  ? 'border-zinc-700 bg-[#18181b] text-zinc-100'
                  : 'border-zinc-800 bg-[#0d0d10] text-zinc-300'
              }`}
            >
              <Lock className="w-3.5 h-3.5" />
              <span>{t.lock}</span>
            </button>
            <button
              type="button"
              onClick={onUnlock}
              className={`min-h-[42px] rounded-xl border text-xs font-semibold flex items-center justify-center gap-1.5 ${
                !locked
                  ? 'border-red-500 bg-red-600 text-white'
                  : 'border-zinc-800 bg-[#0d0d10] text-zinc-300'
              }`}
            >
              <Unlock className="w-3.5 h-3.5" />
              <span>{t.unlock}</span>
            </button>
          </div>
        </div>
      )}
    </div>
  );
};

/* ========================= STATUS TAB ========================= */

interface StatusTabProps {
  locale: AppLocale;
  paintId?: string;
  paintHex?: string;
  tpmsMinBar?: number;
  telemetry: VehicleTelemetryPayload;
  onToggleSleep: () => void;
}

export const StatusTab: React.FC<StatusTabProps> = ({
  locale,
  paintId = 'quicksilver',
  paintHex = '#A7B0BA',
  tpmsMinBar = 2.6,
  telemetry,
  onToggleSleep,
}) => {
  const t = STRINGS[locale];
  const isCharging = telemetry.charging.state === 'Charging';
  const locked = telemetry.locked ?? true;

  const closureRows = [
    { label: t.doors, value: locked ? t.lockedLabel : t.unlockedLabel, alert: !locked },
    { label: t.frunk, value: telemetry.frunkOpen ? t.openLabel : t.closedLabel, alert: Boolean(telemetry.frunkOpen) },
    { label: t.trunk, value: telemetry.trunkOpen ? t.openLabel : t.closedLabel, alert: Boolean(telemetry.trunkOpen) },
    { label: t.chargePort, value: telemetry.chargePortOpen ? t.openLabel : t.closedLabel, alert: Boolean(telemetry.chargePortOpen) },
    { label: t.windows, value: telemetry.windowsOpen ? t.openLabel : t.closedLabel, alert: Boolean(telemetry.windowsOpen) },
    { label: t.sentry, value: telemetry.sentry ? t.overheatOn : t.overheatOff, alert: false },
  ];

  return (
    <div className="space-y-3.5">
      {/* Header + Sleep Simulator Toggle */}
      <div className="flex items-center justify-between">
        <div>
          <h3 className="text-sm font-bold text-zinc-100">{t.navStatus}</h3>
          <p className="text-[10px] font-mono text-zinc-500">
            {telemetry.gear} · {telemetry.software ?? '2025.8.4'} · {(telemetry.odometerKm ?? 0).toLocaleString()} km
          </p>
        </div>
        <button
          type="button"
          onClick={onToggleSleep}
          className={`inline-flex items-center gap-1.5 rounded-xl border px-2.5 py-1.5 text-[11px] font-semibold transition-colors ${
            telemetry.asleep
              ? 'border-amber-500/60 bg-amber-950/40 text-amber-300'
              : 'border-zinc-700 bg-[#141418] text-zinc-300 hover:border-zinc-500'
          }`}
        >
          <Moon className="w-3 h-3" />
          <span>{t.simulateSleep}</span>
        </button>
      </div>

      {telemetry.asleep && (
        <div className="rounded-xl border border-amber-500/40 bg-amber-950/30 p-3 text-xs text-amber-200">
          {t.wakeNotice}
        </div>
      )}

      {/* 4 Visual Telemetry Summary Cards */}
      <div className="grid grid-cols-2 gap-2">
        <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-1">
          <div className="flex items-center justify-between text-[10px] text-zinc-400">
            <span>{t.battery}</span>
            <BatteryCharging className={`w-3.5 h-3.5 ${isCharging ? 'text-emerald-400' : 'text-red-400'}`} />
          </div>
          <p className="text-xl font-mono font-bold text-zinc-100 tabular-nums">
            {telemetry.battery ?? '—'}%
          </p>
          <p className="text-[10px] font-mono text-zinc-500 tabular-nums">{telemetry.rangeKm ?? '—'} km</p>
        </div>

        <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-1">
          <div className="flex items-center justify-between text-[10px] text-zinc-400">
            <span>{t.insideTemp} / {t.outsideTemp}</span>
            <Thermometer className="w-3.5 h-3.5 text-sky-400" />
          </div>
          <p className="text-xl font-mono font-bold text-zinc-100 tabular-nums">
            {telemetry.insideTemp ?? '—'}°C
          </p>
          <p className="text-[10px] font-mono text-zinc-500 tabular-nums">
            {t.outsideTemp}: {telemetry.outsideTemp ?? '—'}°C
          </p>
        </div>

        <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-1">
          <div className="flex items-center justify-between text-[10px] text-zinc-400">
            <span>{t.odometer}</span>
            <Gauge className="w-3.5 h-3.5 text-zinc-400" />
          </div>
          <p className="text-base font-mono font-bold text-zinc-100 tabular-nums">
            {(telemetry.odometerKm ?? 0).toLocaleString()}
          </p>
          <p className="text-[10px] font-mono text-zinc-500">km</p>
        </div>

        <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-1">
          <div className="flex items-center justify-between text-[10px] text-zinc-400">
            <span>{t.software}</span>
            <Cpu className="w-3.5 h-3.5 text-emerald-400" />
          </div>
          <p className="text-base font-mono font-bold text-zinc-100 tabular-nums truncate">
            {telemetry.software ?? '—'}
          </p>
          <p className="text-[10px] text-emerald-400/80">BLE + OTA OK</p>
        </div>
      </div>

      {/* Photorealistic Top-Down Exterior & Live TPMS Map */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-2">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold text-zinc-100">{t.tires}</p>
          <span className="text-[10px] font-mono text-zinc-400">bar</span>
        </div>
        <TeslaSilhouetteSvg
          locked={locked}
          frunkOpen={Boolean(telemetry.frunkOpen)}
          trunkOpen={Boolean(telemetry.trunkOpen)}
          chargePortOpen={Boolean(telemetry.chargePortOpen)}
          isCharging={isCharging}
          paintId={paintId}
          paintHex={paintHex}
          tires={telemetry.tires}
          tpmsMinBar={tpmsMinBar}
        />
      </div>

      {/* Closures & Security Matrix */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <div className="flex items-center gap-2">
          <ShieldCheck className="w-4 h-4 text-red-400" />
          <p className="text-xs font-semibold text-zinc-100">
            {locale === 'ka' ? 'უსაფრთხოება და კარები' : 'Security & Closures'}
          </p>
        </div>
        <div className="grid grid-cols-2 gap-2">
          {closureRows.map((item) => (
            <div
              key={item.label}
              className={`rounded-xl border px-2.5 py-2 flex items-center justify-between text-[11px] ${
                item.alert
                  ? 'border-red-500/50 bg-red-950/30 text-red-200'
                  : 'border-zinc-800/90 bg-[#0c0c10] text-zinc-300'
              }`}
            >
              <span className="text-zinc-400 truncate pr-1">{item.label}</span>
              <span className="font-mono font-semibold shrink-0">{item.value}</span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};

/* ========================= MEDIA TAB ========================= */

interface MediaTabProps {
  locale: AppLocale;
  serverBaseUrl?: string;
  userKey?: string;
  history?: { id: string; title: string; url: string; playedAt: number }[];
  onAddHistory?: (title: string, url: string) => void;
}

export const MediaTab: React.FC<MediaTabProps> = ({
  locale,
  serverBaseUrl = 'https://teslamedia.onrender.com',
  userKey = 'guest',
  history = [],
  onAddHistory,
}) => {
  const t = STRINGS[locale];
  const [shareTitle, setShareTitle] = useState('YouTube Live Session');
  const [shareUrl, setShareUrl] = useState('https://www.youtube.com/watch?v=dQw4w9WgXcQ');
  const [lastShared, setLastShared] = useState<string | null>(null);

  return (
    <div className="space-y-3.5">
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <div className="flex items-center gap-2.5">
          <TeslaMediaLogo className="w-8 h-8 shrink-0" />
          <div className="min-w-0">
            <div className="flex items-center gap-1.5">
              <S3xyDriveWordmark className="text-xs font-extrabold" />
              <span className="text-[10px] font-mono text-zinc-400">WebShell</span>
            </div>
            <p className="text-[10px] font-mono text-cyan-300 truncate">
              /teslamedia/{userKey}/history
            </p>
          </div>
        </div>
        <p className="text-[11px] text-zinc-400 leading-relaxed">
          {locale === 'ka'
            ? 'გაგზავნეთ YouTube, რუკის ან ვებ ბმული პირდაპირ ავტომობილის ეკრანზე — ისტორია ინახება /teslamedia/{userKey}/history-ში.'
            : 'Send YouTube, maps, or web URLs straight to the Tesla browser — history syncs permanently to /teslamedia/{userKey}/history.'}
        </p>
      </div>

      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <label htmlFor="sim-media-url" className="block text-[11px] font-medium text-zinc-400">
          {t.shareTester}
        </label>
        <input
          type="text"
          value={shareTitle}
          onChange={(e) => setShareTitle(e.target.value)}
          placeholder="Title"
          aria-label="Media title"
          className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-xs text-zinc-100 focus:border-red-500 focus:outline-none"
        />
        <input
          id="sim-media-url"
          type="text"
          value={shareUrl}
          onChange={(e) => setShareUrl(e.target.value)}
          className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-xs font-mono text-zinc-100 focus:border-red-500 focus:outline-none"
        />
        <button
          type="button"
          onClick={() => {
            const built = buildShareIntentUrl(
              { title: shareTitle.trim() || 'S3XY Drive', url: shareUrl },
              serverBaseUrl
            );
            setLastShared(built);
            onAddHistory?.(shareTitle.trim() || 'Media Link', shareUrl.trim());
          }}
          className="w-full min-h-[40px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700 flex items-center justify-center gap-1.5 transition-colors"
        >
          <Share2 className="w-3.5 h-3.5" />
          <span>{t.sendShare}</span>
        </button>

        {lastShared && (
          <div className="rounded-lg bg-[#09090b] border border-zinc-800 p-2.5">
            <p className="text-[10px] font-mono text-emerald-400 break-all">{lastShared}</p>
          </div>
        )}
      </div>

      {history.length > 0 && (
        <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2">
          <p className="text-[11px] font-semibold text-zinc-200">
            {locale === 'ka' ? 'მედია ისტორია (RTDB)' : 'Media History (RTDB)'}
          </p>
          <div className="space-y-1.5">
            {history.slice(0, 6).map((item) => (
              <div
                key={item.id}
                className="rounded-lg border border-zinc-800/80 bg-[#09090b] px-2.5 py-1.5"
              >
                <p className="text-[11px] font-medium text-zinc-200 truncate">{item.title}</p>
                <p className="text-[9.5px] font-mono text-zinc-500 truncate">{item.url}</p>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
};

/* ========================= APPEARANCE SHEET ========================= */

interface AppearanceSheetProps {
  locale: AppLocale;
  selectedModelId: TeslaModelId;
  selectedPaintId: string;
  onSelectModel: (id: TeslaModelId) => void;
  onSelectPaint: (id: string) => void;
  onClose: () => void;
}

export const AppearanceSheet: React.FC<AppearanceSheetProps> = ({
  locale,
  selectedModelId,
  selectedPaintId,
  onSelectModel,
  onSelectPaint,
  onClose,
}) => {
  const t = STRINGS[locale];
  return (
    <div className="absolute inset-0 z-30 bg-black/75 backdrop-blur-sm flex items-end">
      <div className="w-full rounded-t-3xl border-t border-zinc-700 bg-[#141418] p-4 space-y-4">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-bold text-zinc-100">{t.customizeTitle}</h3>
          <button
            type="button"
            onClick={onClose}
            aria-label={t.done}
            className="h-8 w-8 rounded-full bg-zinc-800 flex items-center justify-center text-zinc-300 hover:text-white"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="space-y-2">
          <p className="text-[11px] font-medium text-zinc-400">{t.selectModel}</p>
          <div className="grid grid-cols-3 gap-1.5">
            {TESLA_MODELS.map((m) => (
              <button
                key={m.id}
                type="button"
                onClick={() => onSelectModel(m.id)}
                className={`min-h-[38px] rounded-xl border px-2 text-xs font-medium transition-colors ${
                  selectedModelId === m.id
                    ? 'border-red-500 bg-red-600 text-white'
                    : 'border-zinc-800 bg-[#0d0d10] text-zinc-300 hover:border-zinc-600'
                }`}
              >
                {m.name}
              </button>
            ))}
          </div>
        </div>

        <div className="space-y-2">
          <p className="text-[11px] font-medium text-zinc-400">{t.selectPaint}</p>
          <div className="grid grid-cols-3 gap-2">
            {TESLA_PAINTS.map((p) => (
              <button
                key={p.id}
                type="button"
                onClick={() => onSelectPaint(p.id)}
                className={`rounded-xl border p-2 flex items-center gap-2 text-left transition-colors ${
                  selectedPaintId === p.id
                    ? 'border-red-500 bg-red-950/35 text-white'
                    : 'border-zinc-800 bg-[#0d0d10] text-zinc-300 hover:border-zinc-600'
                }`}
              >
                <span
                  className="w-4 h-4 rounded-full border border-white/25 shrink-0"
                  style={{ backgroundColor: p.hex }}
                />
                <span className="text-[10px] font-medium truncate">
                  {locale === 'ka' ? p.nameKa : p.nameEn}
                </span>
              </button>
            ))}
          </div>
        </div>

        <button
          type="button"
          onClick={onClose}
          className="w-full min-h-[42px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
        >
          {t.done}
        </button>
      </div>
    </div>
  );
};

/* ========================= SEQUENTIAL ONBOARDING OVERLAY ========================= */

interface OnboardingOverlayProps {
  locale: AppLocale;
  onFinish: () => void;
}

export const OnboardingOverlay: React.FC<OnboardingOverlayProps> = ({ locale, onFinish }) => {
  const t = STRINGS[locale];
  const [step, setStep] = useState(0);

  const steps = [
    {
      icon: <Bluetooth className="w-7 h-7 text-red-500" />,
      title: t.onboardBtTitle,
      desc: t.onboardBtDesc,
    },
    {
      icon: <Camera className="w-7 h-7 text-red-500" />,
      title: t.onboardCamTitle,
      desc: t.onboardCamDesc,
    },
    {
      icon: <Bell className="w-7 h-7 text-red-500" />,
      title: t.onboardNotifTitle,
      desc: t.onboardNotifDesc,
    },
    {
      icon: <Battery className="w-7 h-7 text-red-500" />,
      title: t.onboardBatteryTitle,
      desc: t.onboardBatteryDesc,
    },
    {
      icon: <CheckCircle2 className="w-8 h-8 text-emerald-400" />,
      title: t.onboardAllSetTitle,
      desc: t.onboardAllSetDesc,
    },
  ];

  const current = steps[step];
  const isFinal = step === steps.length - 1;

  return (
    <div className="absolute inset-0 z-40 bg-[#09090b] p-5 flex flex-col justify-between">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-2">
          <TeslaMediaLogo className="w-7 h-7" />
          <S3xyDriveWordmark className="text-sm font-extrabold" />
        </div>
        <span className="text-[11px] font-mono text-zinc-500 tabular-nums">
          {step + 1} / {steps.length}
        </span>
      </div>

      {/* Progress dots */}
      <div className="flex items-center gap-1.5 my-3">
        {steps.map((_, idx) => (
          <div
            key={idx}
            className={`h-1 flex-1 rounded-full transition-colors ${
              idx <= step ? 'bg-red-600' : 'bg-zinc-800'
            }`}
          />
        ))}
      </div>

      <div className="flex-1 flex flex-col items-center justify-center text-center space-y-4 px-2">
        <div className="w-16 h-16 rounded-2xl border border-zinc-800 bg-[#121216] flex items-center justify-center">
          {current.icon}
        </div>
        <div className="space-y-1.5">
          <h3 className="text-lg font-bold text-zinc-100">{current.title}</h3>
          <p className="text-xs text-zinc-400 leading-relaxed">{current.desc}</p>
        </div>
      </div>

      <div className="space-y-2">
        {isFinal ? (
          <button
            type="button"
            onClick={onFinish}
            className="w-full min-h-[44px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
          >
            {t.onboardFinish}
          </button>
        ) : (
          <>
            <button
              type="button"
              onClick={() => setStep((s) => Math.min(steps.length - 1, s + 1))}
              className="w-full min-h-[44px] rounded-xl bg-red-600 text-xs font-semibold text-white hover:bg-red-700"
            >
              {t.onboardAllow}
            </button>
            <button
              type="button"
              onClick={() => setStep((s) => Math.min(steps.length - 1, s + 1))}
              className="w-full min-h-[38px] rounded-xl text-xs font-medium text-zinc-400 hover:text-zinc-200"
            >
              {t.onboardSkip}
            </button>
          </>
        )}
      </div>
    </div>
  );
};
