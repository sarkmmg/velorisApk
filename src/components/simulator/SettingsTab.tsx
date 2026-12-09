import React, { useEffect, useState } from 'react';
import {
  Check,
  ChevronRight,
  Cloud,
  Cpu,
  Globe,
  Info,
  LogIn,
  LogOut,
  Palette,
  QrCode,
  Send,
  Shield,
  Trash2,
  Unplug,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  formatRelativeSeconds,
  isValidVin,
  normalizeServerBaseUrl,
  TESLAMEDIA_BASE_URL,
  TeslaModelPreset,
  TeslaPaintPreset,
  vinToBleLocalName,
} from '../../lib/teslaProtocol';
import { S3xyDriveWordmark, TeslaMediaLogo } from '../TeslaMediaLogo';
import { SimulatorState } from './types';

interface SettingsTabProps {
  locale: AppLocale;
  model: TeslaModelPreset;
  paint: TeslaPaintPreset;
  simState: SimulatorState;
  nowMs: number;
  authBusy?: boolean;
  onUpdateState: (patch: Partial<SimulatorState>) => void;
  onSaveServerBaseUrl: (url: string) => void;
  onSignInGoogle: () => void;
  onSignOutGoogle: () => void;
  onOpenQrPair: () => void;
  onOpenCustomize: () => void;
  onSendNow: () => void;
  onDisconnectPair: () => void;
  onSimulateExpired: () => void;
  onWipeReset: () => void;
}

export const SettingsTab: React.FC<SettingsTabProps> = ({
  locale,
  model,
  paint,
  simState,
  nowMs,
  authBusy = false,
  onUpdateState,
  onSaveServerBaseUrl,
  onSignInGoogle,
  onSignOutGoogle,
  onOpenQrPair,
  onOpenCustomize,
  onSendNow,
  onDisconnectPair,
  onSimulateExpired,
  onWipeReset,
}) => {
  const t = STRINGS[locale];
  const expectedBle = isValidVin(simState.vin) ? vinToBleLocalName(simState.vin) : '—';
  const [draftUrl, setDraftUrl] = useState(simState.serverBaseUrl);
  const [urlSavedFlash, setUrlSavedFlash] = useState(false);

  useEffect(() => {
    setDraftUrl(simState.serverBaseUrl);
  }, [simState.serverBaseUrl]);

  const handleSaveUrl = () => {
    const normalized = normalizeServerBaseUrl(draftUrl);
    setDraftUrl(normalized);
    onSaveServerBaseUrl(normalized);
    setUrlSavedFlash(true);
    setTimeout(() => setUrlSavedFlash(false), 1800);
  };

  const statusTone =
    simState.pairStatus === 'connected'
      ? 'border-emerald-500/40 bg-emerald-950/50 text-emerald-300'
      : simState.pairStatus === 'expired'
      ? 'border-amber-500/40 bg-amber-950/50 text-amber-300'
      : 'border-zinc-700 bg-zinc-900 text-zinc-400';

  const statusLabel =
    simState.pairStatus === 'connected'
      ? t.pairStatusConnected
      : simState.pairStatus === 'expired'
      ? t.pairStatusExpired
      : t.pairStatusDisconnected;

  return (
    <div className="space-y-4 pb-4">
      {/* Header Banner */}
      <div className="flex items-center justify-between px-0.5">
        <div>
          <h3 className="text-base font-bold text-zinc-100">{t.navSettings}</h3>
          <p className="text-[10px] font-mono text-zinc-500">
            {model.name} · {simState.vin.slice(-6) || 'NO VIN'}
          </p>
        </div>
        <TeslaMediaLogo className="w-8 h-8 shrink-0" />
      </div>

      {/* Section 1: Configurable Server Base URL & QR Pairing */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-gradient-to-b from-[#15151b] to-[#111115] p-3.5 space-y-3 shadow-lg">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2.5 min-w-0">
            <span className="h-9 w-9 rounded-xl border border-red-500/35 bg-red-600/15 flex items-center justify-center text-red-400 shrink-0">
              <QrCode className="w-4 h-4" />
            </span>
            <div className="min-w-0">
              <p className="text-xs font-bold text-zinc-100 truncate">{t.navQrPair}</p>
              <p className="text-[10px] font-mono text-zinc-500 truncate">
                {simState.serverBaseUrl}
              </p>
            </div>
          </div>
          <span
            className={`shrink-0 rounded-full border px-2 py-0.5 text-[10px] font-semibold ${statusTone}`}
          >
            {statusLabel}
          </span>
        </div>

        {/* Editable Server Base URL Field */}
        <div className="space-y-1.5 rounded-xl border border-zinc-800/80 bg-[#0b0b0f] p-2.5">
          <div className="flex items-center justify-between gap-2">
            <label
              htmlFor="sim-settings-server-url"
              className="flex items-center gap-1.5 text-[10.5px] font-medium text-zinc-300"
            >
              <Globe className="w-3.5 h-3.5 text-cyan-400" />
              <span>{t.serverBaseUrlLabel}</span>
            </label>
            {urlSavedFlash && (
              <span className="inline-flex items-center gap-1 text-[10px] font-semibold text-emerald-400">
                <Check className="w-3 h-3" />
                {t.serverUrlSaved}
              </span>
            )}
          </div>
          <div className="flex items-center gap-1.5">
            <input
              id="sim-settings-server-url"
              type="url"
              value={draftUrl}
              placeholder={TESLAMEDIA_BASE_URL}
              onChange={(e) => setDraftUrl(e.target.value)}
              onBlur={handleSaveUrl}
              className="flex-1 min-w-0 rounded-lg border border-zinc-700 bg-[#07070a] px-2.5 py-1.5 text-[11px] font-mono text-zinc-100 focus:border-cyan-400 focus:outline-none"
            />
            <button
              type="button"
              onClick={handleSaveUrl}
              className="shrink-0 rounded-lg bg-cyan-500/20 border border-cyan-400/50 px-2.5 py-1.5 text-[10.5px] font-semibold text-cyan-200 hover:bg-cyan-500/30 transition-colors"
            >
              {t.reorderDone}
            </button>
          </div>
          <p className="text-[9.5px] text-zinc-500">{t.serverBaseUrlHint}</p>
        </div>

        <div className="grid grid-cols-2 gap-2 text-[11px]">
          <div className="rounded-xl bg-[#0b0b0f] border border-zinc-800/80 p-2.5">
            <p className="text-[9px] uppercase tracking-wider text-zinc-500">{t.pairCodeLabel}</p>
            <p className="font-mono font-bold text-zinc-100 mt-0.5">{simState.pairCode ?? '—'}</p>
          </div>
          <div className="rounded-xl bg-[#0b0b0f] border border-zinc-800/80 p-2.5">
            <p className="text-[9px] uppercase tracking-wider text-zinc-500">{t.lastUploadLabel}</p>
            <p className="text-zinc-200 mt-0.5 truncate tabular-nums">
              {simState.lastUploadAt
                ? formatRelativeSeconds(simState.lastUploadAt, nowMs, locale)
                : '—'}
            </p>
          </div>
        </div>

        {/* Upload Telemetry Switch */}
        <div className="flex items-center justify-between gap-2 rounded-xl border border-zinc-800/70 bg-[#0d0d11] px-3 py-2.5">
          <span className="text-xs font-medium text-zinc-200">{t.uploadTelemetryToggle}</span>
          <button
            type="button"
            role="switch"
            aria-checked={simState.uploadEnabled}
            aria-label={t.uploadTelemetryToggle}
            onClick={() => onUpdateState({ uploadEnabled: !simState.uploadEnabled })}
            className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
              simState.uploadEnabled ? 'bg-red-600' : 'bg-zinc-700'
            }`}
          >
            <span
              className={`inline-block h-4 w-4 rounded-full bg-white transition-transform ${
                simState.uploadEnabled ? 'translate-x-6' : 'translate-x-1'
              }`}
            />
          </button>
        </div>

        <div className="grid grid-cols-2 gap-2">
          <button
            type="button"
            disabled={simState.pairStatus !== 'connected'}
            onClick={onSendNow}
            className="min-h-[40px] rounded-xl bg-red-600 px-3 py-2 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-40 flex items-center justify-center gap-1.5 transition-all active:scale-[0.98]"
          >
            <Send className="w-3.5 h-3.5" />
            <span>{t.sendNow}</span>
          </button>

          {simState.pairStatus === 'connected' ? (
            <button
              type="button"
              onClick={onDisconnectPair}
              className="min-h-[40px] rounded-xl border border-zinc-700 bg-[#18181d] px-3 py-2 text-xs font-semibold text-zinc-200 hover:border-red-500 flex items-center justify-center gap-1.5 transition-all active:scale-[0.98]"
            >
              <Unplug className="w-3.5 h-3.5" />
              <span>{t.disconnectPair}</span>
            </button>
          ) : (
            <button
              type="button"
              onClick={onOpenQrPair}
              className="min-h-[40px] rounded-xl border border-zinc-700 bg-[#18181d] px-3 py-2 text-xs font-semibold text-zinc-100 hover:border-red-500 flex items-center justify-center gap-1.5 transition-all active:scale-[0.98]"
            >
              <QrCode className="w-3.5 h-3.5" />
              <span>{t.scanQrAction}</span>
            </button>
          )}
        </div>

        {simState.pairStatus === 'connected' && (
          <button
            type="button"
            onClick={onSimulateExpired}
            className="w-full text-[10px] text-zinc-500 hover:text-amber-400 transition-colors text-right"
          >
            Test 401 Token Expiry
          </button>
        )}
      </div>

      {/* Section 2: Google Account Cloud Sync (quickControlsOrder + Car Browser Bi-directional Sync) */}
      <div className="rounded-[20px] border border-cyan-500/30 bg-[#121216] p-3.5 space-y-2.5">
        <div className="flex items-center gap-2.5">
          <span className="h-9 w-9 rounded-xl border border-cyan-500/40 bg-cyan-950/40 flex items-center justify-center text-cyan-300 shrink-0">
            <Cloud className="w-4 h-4" />
          </span>
          <div className="min-w-0">
            <p className="text-xs font-bold text-zinc-100 truncate">{t.googleSyncTitle}</p>
            <p className="text-[10px] text-zinc-400 truncate">
              {simState.googleAccount
                ? `${simState.googleAccount.email ?? simState.googleAccount.displayName} · ${
                    t.cloudSyncedBadge
                  }`
                : t.localCacheBadge}
            </p>
          </div>
        </div>

        {simState.googleAccount ? (
          <button
            type="button"
            onClick={onSignOutGoogle}
            className="w-full min-h-[38px] rounded-xl border border-zinc-700 bg-[#18181d] px-3 py-2 text-xs font-semibold text-zinc-200 hover:border-red-500 flex items-center justify-center gap-1.5 transition-colors"
          >
            <LogOut className="w-3.5 h-3.5" />
            <span>{t.googleSignOutBtn}</span>
          </button>
        ) : (
          <button
            type="button"
            disabled={authBusy}
            onClick={onSignInGoogle}
            className="w-full min-h-[38px] rounded-xl border border-cyan-500/50 bg-cyan-950/40 hover:bg-cyan-900/50 px-3 py-2 text-xs font-semibold text-cyan-100 flex items-center justify-center gap-1.5 transition-colors disabled:opacity-50"
          >
            <LogIn className="w-3.5 h-3.5" />
            <span>{t.googleSignInBtn}</span>
          </button>
        )}
      </div>

      {/* Section 3: Vehicle Appearance Customizer */}
      <button
        type="button"
        onClick={onOpenCustomize}
        className="w-full rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 flex items-center justify-between gap-3 hover:border-zinc-600 transition-all active:scale-[0.99]"
      >
        <div className="flex items-center gap-3 min-w-0">
          <span className="h-9 w-9 rounded-xl border border-zinc-700 bg-[#18181d] flex items-center justify-center text-zinc-200 shrink-0">
            <Palette className="w-4 h-4" />
          </span>
          <div className="text-left min-w-0">
            <p className="text-xs font-bold text-zinc-100 truncate">{t.customizeTitle}</p>
            <p className="text-[11px] text-zinc-400 truncate">
              {model.name} · {locale === 'ka' ? paint.nameKa : paint.nameEn}
            </p>
          </div>
        </div>
        <div className="flex items-center gap-2 shrink-0">
          <span
            className="w-4 h-4 rounded-full border border-white/25 shadow"
            style={{ backgroundColor: paint.hex }}
          />
          <ChevronRight className="w-4 h-4 text-zinc-500" />
        </div>
      </button>

      {/* Section 4: VIN, BLE Derivation & Biometrics */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-3">
        <div className="space-y-1.5">
          <div className="flex items-center gap-2 text-[11px] text-zinc-400">
            <Cpu className="w-3.5 h-3.5 text-zinc-500" />
            <label htmlFor="sim-settings-vin" className="font-medium">
              {t.vinLabel}
            </label>
          </div>
          <input
            id="sim-settings-vin"
            type="text"
            maxLength={17}
            value={simState.vin}
            onChange={(e) => onUpdateState({ vin: e.target.value.toUpperCase() })}
            className="w-full rounded-xl border border-zinc-700 bg-[#09090b] px-3 py-2 text-xs font-mono text-zinc-100 focus:border-red-500 focus:outline-none"
          />
          <p className="text-[10px] font-mono text-zinc-500">
            {t.expectedBle}: <span className="text-zinc-300">{expectedBle}</span>
          </p>
        </div>

        <div className="flex items-center justify-between gap-2 pt-2.5 border-t border-zinc-800/80">
          <div className="flex items-center gap-2.5 min-w-0">
            <span className="h-8 w-8 rounded-xl border border-zinc-800 bg-[#18181d] flex items-center justify-center text-zinc-300 shrink-0">
              <Shield className="w-4 h-4" />
            </span>
            <div className="min-w-0">
              <p className="text-xs font-semibold text-zinc-100 truncate">{t.biometricSetting}</p>
              <p className="text-[10px] text-zinc-500 truncate">{t.biometricSettingDesc}</p>
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={simState.requireBiometrics}
            aria-label={t.biometricSetting}
            onClick={() => onUpdateState({ requireBiometrics: !simState.requireBiometrics })}
            className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
              simState.requireBiometrics ? 'bg-red-600' : 'bg-zinc-700'
            }`}
          >
            <span
              className={`inline-block h-4 w-4 rounded-full bg-white transition-transform ${
                simState.requireBiometrics ? 'translate-x-6' : 'translate-x-1'
              }`}
            />
          </button>
        </div>
      </div>

      {/* Section 5: About S3XY Drive */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-2">
        <div className="flex items-center gap-2.5">
          <TeslaMediaLogo className="w-9 h-9 shrink-0" />
          <div>
            <p className="text-xs font-bold text-zinc-100 flex items-center gap-1.5">
              <S3xyDriveWordmark className="text-xs font-extrabold" />
              <Info className="w-3 h-3 text-zinc-500" />
            </p>
            <p className="text-[10px] font-mono text-zinc-500">v3.0.0 · BLE + Cloud Sync</p>
          </div>
        </div>
        <p className="text-[11px] text-zinc-300 leading-relaxed">{t.appDescription}</p>
        <p className="text-[10.5px] text-zinc-400 leading-relaxed">{t.aboutDisclaimer}</p>
        {locale === 'ka' && (
          <p className="text-[10px] text-zinc-500 leading-relaxed">{t.aboutDisclaimerEn}</p>
        )}
      </div>

      {/* Danger Action: Wipe & Reset */}
      <button
        type="button"
        onClick={onWipeReset}
        className="w-full min-h-[42px] rounded-2xl border border-red-900/60 bg-red-950/20 px-3 py-2 text-xs font-semibold text-red-400 hover:border-red-500/70 hover:bg-red-950/35 flex items-center justify-center gap-1.5 transition-all"
      >
        <Trash2 className="w-3.5 h-3.5" />
        <span>{t.wipeReset}</span>
      </button>
    </div>
  );
};
