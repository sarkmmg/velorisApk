import React, { useEffect, useState } from 'react';
import {
  Check,
  ChevronRight,
  Cloud,
  Cpu,
  Gauge,
  Globe,
  Info,
  Laptop,
  LogIn,
  LogOut,
  Palette,
  QrCode,
  Send,
  Shield,
  ShieldCheck,
  Smartphone,
  Sparkles,
  Trash2,
  Unplug,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  AppThemeMode,
  formatRelativeSeconds,
  isAdminUserKey,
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
  effectiveTheme: AppThemeMode;
  nowMs: number;
  authBusy?: boolean;
  onUpdateState: (patch: Partial<SimulatorState>) => void;
  onUpdateVehicleTpmsMinBar: (tpmsMinBar: number) => void;
  onSetPersonalTheme: (theme: AppThemeMode) => void;
  onSetGlobalDefaultTheme: (theme: AppThemeMode) => void;
  onSaveServerBaseUrl: (url: string) => void;
  onSignInGoogle: () => void;
  onQuickSignInAccount: (email: string, displayName: string) => void;
  onSignOutGoogle: () => void;
  onDisconnectTrustedDevice: (deviceId: string) => void;
  onOpenQrPair: () => void;
  onOpenCustomize: () => void;
  onSendNow: () => void;
  onWipeReset: () => void;
}

export const SettingsTab: React.FC<SettingsTabProps> = ({
  locale,
  model,
  paint,
  simState,
  effectiveTheme,
  nowMs,
  authBusy = false,
  onUpdateState,
  onUpdateVehicleTpmsMinBar,
  onSetPersonalTheme,
  onSetGlobalDefaultTheme,
  onSaveServerBaseUrl,
  onSignInGoogle,
  onQuickSignInAccount,
  onSignOutGoogle,
  onDisconnectTrustedDevice,
  onOpenQrPair,
  onOpenCustomize,
  onSendNow,
  onWipeReset,
}) => {
  const t = STRINGS[locale];
  const expectedBle = isValidVin(simState.vin) ? vinToBleLocalName(simState.vin) : '—';
  const [draftUrl, setDraftUrl] = useState(simState.serverBaseUrl);
  const [urlSavedFlash, setUrlSavedFlash] = useState(false);
  const [adminOpen, setAdminOpen] = useState(false);

  const isAdmin = isAdminUserKey(simState.userKey);
  const isCurrentTrusted = simState.trustedDevices.some(
    (d) => d.deviceId === simState.deviceId && d.trusted
  );

  useEffect(() => {
    setDraftUrl(simState.serverBaseUrl);
  }, [simState.serverBaseUrl]);

  useEffect(() => {
    if (!isAdmin && adminOpen) {
      setAdminOpen(false);
    }
  }, [isAdmin, adminOpen]);

  const handleSaveUrl = () => {
    const normalized = normalizeServerBaseUrl(draftUrl);
    setDraftUrl(normalized);
    onSaveServerBaseUrl(normalized);
    setUrlSavedFlash(true);
    setTimeout(() => setUrlSavedFlash(false), 1800);
  };

  return (
    <div className="space-y-4 pb-4" data-testid="settings-screen">
      {/* Header Banner */}
      <div className="flex items-center justify-between px-0.5">
        <div>
          <h3 className="text-base font-bold text-zinc-100">{t.navSettings}</h3>
          <p className="text-[10px] font-mono text-zinc-500">
            /teslamedia/{simState.userKey} · {simState.vin.slice(-6) || 'NO VIN'}
          </p>
        </div>
        <TeslaMediaLogo className="w-8 h-8 shrink-0" />
      </div>

      {/* Section 1: Permanent Account & RTDB Sync */}
      <div className="rounded-[20px] border border-cyan-500/30 bg-gradient-to-b from-[#151720] to-[#111115] p-3.5 space-y-3 shadow-lg">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2.5 min-w-0">
            <span className="h-9 w-9 rounded-xl border border-cyan-500/40 bg-cyan-950/40 flex items-center justify-center text-cyan-300 shrink-0">
              <Cloud className="w-4 h-4" />
            </span>
            <div className="min-w-0">
              <p className="text-xs font-bold text-zinc-100 truncate">{t.googleSyncTitle}</p>
              <p
                data-testid="settings-user-namespace"
                className="text-[10px] font-mono text-cyan-300 truncate"
              >
                /teslamedia/{simState.userKey}
              </p>
            </div>
          </div>
          <span
            className={`shrink-0 rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
              isCurrentTrusted
                ? 'border-emerald-500/40 bg-emerald-950/50 text-emerald-300'
                : 'border-zinc-700 bg-zinc-900 text-zinc-400'
            }`}
          >
            {isCurrentTrusted ? t.pairStatusConnected : t.pairStatusDisconnected}
          </span>
        </div>

        {simState.googleAccount ? (
          <div className="rounded-xl border border-emerald-500/30 bg-emerald-950/20 px-3 py-2 flex items-center justify-between gap-2">
            <div className="min-w-0">
              <p className="text-xs font-semibold text-zinc-100 truncate">
                {simState.googleAccount.email ?? simState.googleAccount.displayName}
              </p>
              <p className="text-[10px] font-mono text-emerald-300 truncate">
                userKey: {simState.userKey}
              </p>
            </div>
            <button
              type="button"
              onClick={onSignOutGoogle}
              className="shrink-0 rounded-lg border border-zinc-700 bg-[#18181d] px-2.5 py-1.5 text-[10.5px] font-semibold text-zinc-200 hover:border-red-500 flex items-center gap-1"
            >
              <LogOut className="w-3 h-3" />
              <span>{t.googleSignOutBtn}</span>
            </button>
          </div>
        ) : (
          <div className="space-y-1.5">
            <button
              type="button"
              disabled={authBusy}
              onClick={onSignInGoogle}
              className="w-full min-h-[38px] rounded-xl border border-cyan-500/50 bg-cyan-950/40 hover:bg-cyan-900/50 px-3 py-2 text-xs font-semibold text-cyan-100 flex items-center justify-center gap-1.5 transition-colors disabled:opacity-50"
            >
              <LogIn className="w-3.5 h-3.5" />
              <span>{t.googleSignInBtn}</span>
            </button>
            <button
              type="button"
              onClick={() => onQuickSignInAccount('sarkmmg@gmail.com', 'sarkmmg')}
              className="w-full min-h-[34px] rounded-xl border border-zinc-800 bg-[#0c0c10] hover:border-zinc-600 px-3 py-1.5 text-[10.5px] font-mono text-zinc-300 flex items-center justify-center gap-1.5 transition-colors"
            >
              <Sparkles className="w-3 h-3 text-cyan-400" />
              <span>Sign in as sarkmmg@gmail.com</span>
            </button>
          </div>
        )}

        {/* Sync Status + Auto-Sync Toggle */}
        <div className="grid grid-cols-2 gap-2 text-[11px]">
          <div className="rounded-xl bg-[#0b0b0f] border border-zinc-800/80 p-2.5">
            <p className="text-[9px] uppercase tracking-wider text-zinc-500">Device ID</p>
            <p className="font-mono font-bold text-zinc-100 mt-0.5 truncate">{simState.deviceId}</p>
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
            onClick={onSendNow}
            className="min-h-[40px] rounded-xl bg-red-600 px-3 py-2 text-xs font-semibold text-white hover:bg-red-700 flex items-center justify-center gap-1.5 transition-all active:scale-[0.98]"
          >
            <Send className="w-3.5 h-3.5" />
            <span>{t.sendNow}</span>
          </button>
          <button
            type="button"
            onClick={onOpenQrPair}
            className="min-h-[40px] rounded-xl border border-zinc-700 bg-[#18181d] px-3 py-2 text-xs font-semibold text-zinc-100 hover:border-cyan-400 flex items-center justify-center gap-1.5 transition-all active:scale-[0.98]"
          >
            <QrCode className="w-3.5 h-3.5" />
            <span>{t.scanQrAction}</span>
          </button>
        </div>
      </div>

      {/* Section 2: Personal App Theme (s3xy / classic) */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-2.5">
        <div className="flex items-center justify-between gap-2">
          <p className="text-xs font-bold text-zinc-100">{t.themeSectionTitle}</p>
          <span className="text-[10px] font-mono text-zinc-500">
            {simState.personalTheme ? 'personal' : `global (${simState.globalDefaultTheme})`}
          </span>
        </div>
        <div className="grid grid-cols-2 gap-2">
          {(['s3xy', 'classic'] as AppThemeMode[]).map((mode) => {
            const active = effectiveTheme === mode;
            return (
              <button
                key={mode}
                type="button"
                onClick={() => onSetPersonalTheme(mode)}
                className={`min-h-[38px] rounded-xl border px-2.5 py-2 text-[11px] font-semibold transition-colors ${
                  active
                    ? mode === 's3xy'
                      ? 'border-red-500/80 bg-red-600/20 text-white'
                      : 'border-zinc-400 bg-zinc-800 text-white'
                    : 'border-zinc-800 bg-[#0b0b0f] text-zinc-400 hover:border-zinc-600'
                }`}
              >
                {mode === 's3xy' ? t.themeS3xy : t.themeClassic}
              </button>
            );
          })}
        </div>
      </div>

      {/* Section 3: Per-VIN Vehicle Settings (Model, Paint & Per-VIN TPMS Min Bar) */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-3">
        <button
          type="button"
          onClick={onOpenCustomize}
          className="w-full rounded-xl border border-zinc-800 bg-[#0d0d11] p-2.5 flex items-center justify-between gap-3 hover:border-zinc-600 transition-all"
        >
          <div className="flex items-center gap-2.5 min-w-0">
            <span className="h-8 w-8 rounded-lg border border-zinc-700 bg-[#18181d] flex items-center justify-center text-zinc-200 shrink-0">
              <Palette className="w-4 h-4" />
            </span>
            <div className="text-left min-w-0">
              <p className="text-xs font-bold text-zinc-100 truncate">{t.customizeTitle}</p>
              <p className="text-[10.5px] text-zinc-400 truncate">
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

        {/* Per-VIN TPMS Minimum Threshold (saved strictly under /vehicles/{VIN}/settings) */}
        <div
          data-testid="per-vin-tpms-setting"
          className="rounded-xl border border-zinc-800/80 bg-[#0b0b0f] p-3 space-y-2"
        >
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5 min-w-0">
              <Gauge className="w-3.5 h-3.5 text-amber-400 shrink-0" />
              <label
                htmlFor="sim-vin-tpms-min"
                className="text-[11px] font-semibold text-zinc-200 truncate"
              >
                {t.tpmsMinLabel}
              </label>
            </div>
            <span
              data-testid="per-vin-tpms-value"
              className="text-xs font-mono font-bold text-amber-300 tabular-nums shrink-0"
            >
              {simState.tpmsMinBar.toFixed(1)} bar
            </span>
          </div>
          <input
            id="sim-vin-tpms-min"
            type="range"
            min={2.0}
            max={3.4}
            step={0.1}
            value={simState.tpmsMinBar}
            onChange={(e) => onUpdateVehicleTpmsMinBar(Number(e.target.value))}
            className="w-full accent-amber-400 cursor-pointer"
          />
          <p className="text-[9.5px] font-mono text-zinc-500 truncate">
            /vehicles/{simState.vin || 'UNASSIGNED_VIN'}/settings · {t.tpmsMinDesc}
          </p>
        </div>

        {/* Active VIN & BLE Derivation */}
        <div className="space-y-1.5 pt-1">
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

        {/* Biometrics */}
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

      {/* Section 4: Trusted Devices (/teslamedia/{userKey}/devices/{deviceId}) */}
      <div
        data-testid="trusted-devices-section"
        className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-2.5"
      >
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            <ShieldCheck className="w-4 h-4 text-emerald-400 shrink-0" />
            <p className="text-xs font-bold text-zinc-100 truncate">{t.trustedDevicesTitle}</p>
          </div>
          <span className="text-[10px] font-mono text-zinc-500 shrink-0">
            {simState.trustedDevices.length}
          </span>
        </div>
        <p className="text-[10px] text-zinc-400 leading-snug">{t.trustedDevicesDesc}</p>

        {simState.trustedDevices.length === 0 ? (
          <p className="text-[11px] text-zinc-500 py-2 text-center">{t.noTrustedDevices}</p>
        ) : (
          <div className="space-y-1.5">
            {simState.trustedDevices.map((dev) => {
              const isSelf = dev.deviceId === simState.deviceId;
              const isCarBrowser = dev.label.toLowerCase().includes('tesla') || dev.label.toLowerCase().includes('browser');
              return (
                <div
                  key={dev.deviceId}
                  className="rounded-xl border border-zinc-800 bg-[#0b0b0f] px-2.5 py-2 flex items-center justify-between gap-2"
                >
                  <div className="flex items-center gap-2 min-w-0">
                    {isCarBrowser ? (
                      <Laptop className="w-3.5 h-3.5 text-cyan-400 shrink-0" />
                    ) : (
                      <Smartphone className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                    )}
                    <div className="min-w-0">
                      <p className="text-[11px] font-semibold text-zinc-100 truncate">
                        {dev.label} {isSelf ? '(This)' : ''}
                      </p>
                      <p className="text-[9.5px] font-mono text-zinc-500 truncate">
                        {dev.deviceId} · {formatRelativeSeconds(dev.lastSeen, nowMs, locale)}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    aria-label={`Disconnect ${dev.label}`}
                    onClick={() => onDisconnectTrustedDevice(dev.deviceId)}
                    className="shrink-0 rounded-lg border border-zinc-700 bg-[#18181d] px-2 py-1 text-[10px] font-semibold text-zinc-300 hover:border-red-500 hover:text-red-300 flex items-center gap-1 transition-colors"
                  >
                    <Unplug className="w-3 h-3" />
                    <span>{t.disconnectPair}</span>
                  </button>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Section 5: Car Browser Base URL for QR Direct Links */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-1.5">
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

      {/* Section 6: Admin Button & Panel — STRICTLY visible ONLY when userKey === "sarkmmg" */}
      {isAdmin && (
        <div
          data-testid="admin-only-section"
          className="rounded-[20px] border border-amber-500/50 bg-gradient-to-br from-amber-950/35 via-[#141216] to-[#111115] p-3.5 space-y-3"
        >
          <button
            type="button"
            onClick={() => setAdminOpen((v) => !v)}
            className="w-full flex items-center justify-between gap-2 text-left"
          >
            <div className="flex items-center gap-2">
              <span className="h-8 w-8 rounded-xl border border-amber-400/50 bg-amber-500/15 flex items-center justify-center text-amber-300 shrink-0">
                <Shield className="w-4 h-4" />
              </span>
              <div>
                <p className="text-xs font-bold text-amber-200">{t.adminBtnLabel}</p>
                <p className="text-[10px] font-mono text-amber-300/80">
                  _globalConfig/defaultTheme = {simState.globalDefaultTheme}
                </p>
              </div>
            </div>
            <ChevronRight
              className={`w-4 h-4 text-amber-300 transition-transform ${adminOpen ? 'rotate-90' : ''}`}
            />
          </button>

          {adminOpen && (
            <div className="pt-2 border-t border-amber-500/25 space-y-2">
              <p className="text-[10.5px] text-zinc-300 font-medium">{t.adminGlobalThemeLabel}</p>
              <div className="grid grid-cols-2 gap-2">
                {(['s3xy', 'classic'] as AppThemeMode[]).map((mode) => (
                  <button
                    key={mode}
                    type="button"
                    onClick={() => onSetGlobalDefaultTheme(mode)}
                    className={`min-h-[38px] rounded-xl border px-2.5 py-2 text-[11px] font-semibold transition-colors ${
                      simState.globalDefaultTheme === mode
                        ? 'border-amber-400 bg-amber-500/25 text-amber-100'
                        : 'border-zinc-800 bg-[#0b0b0f] text-zinc-400 hover:border-amber-500/40'
                    }`}
                  >
                    Global: {mode}
                  </button>
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      {/* Section 7: About S3XY Drive */}
      <div className="rounded-[20px] border border-zinc-800/90 bg-[#121216] p-3.5 space-y-2">
        <div className="flex items-center gap-2.5">
          <TeslaMediaLogo className="w-9 h-9 shrink-0" />
          <div>
            <p className="text-xs font-bold text-zinc-100 flex items-center gap-1.5">
              <S3xyDriveWordmark className="text-xs font-extrabold" />
              <Info className="w-3 h-3 text-zinc-500" />
            </p>
            <p className="text-[10px] font-mono text-zinc-500">v3.1.0 · Permanent RTDB + BLE</p>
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
