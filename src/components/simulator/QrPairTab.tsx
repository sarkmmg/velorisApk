import React, { useState } from 'react';
import { Camera, CheckCircle2, Cloud, LogIn, LogOut, ScanLine, Unplug } from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import { normalizeServerBaseUrl, parsePairingQrUrl } from '../../lib/teslaProtocol';
import { PairStatus, SyncedGoogleAccount } from './types';

interface QrPairTabProps {
  locale: AppLocale;
  serverBaseUrl: string;
  pairStatus: PairStatus;
  pairCode: string | null;
  googleAccount: SyncedGoogleAccount | null;
  authBusy?: boolean;
  onPairSuccess: (code: string, key: string) => void;
  onDisconnectPair: () => void;
  onSignInGoogle: () => void;
  onSignOutGoogle: () => void;
}

const MANUAL_CODE_REGEX = /^[A-Za-z0-9_-]{4,16}$/;

export const QrPairTab: React.FC<QrPairTabProps> = ({
  locale,
  serverBaseUrl,
  pairStatus,
  pairCode,
  googleAccount,
  authBusy = false,
  onPairSuccess,
  onDisconnectPair,
  onSignInGoogle,
  onSignOutGoogle,
}) => {
  const t = STRINGS[locale];
  const baseUrl = normalizeServerBaseUrl(serverBaseUrl);
  const sampleQrUrl = `${baseUrl}/?pair=TM-4821&k=a1b2c3d4e5f60718293a4b5c`;

  const [manualInput, setManualInput] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [joining, setJoining] = useState(false);

  const runJoin = (raw: string) => {
    const trimmed = raw.trim();
    const parsedUrl = parsePairingQrUrl(trimmed);

    let resolvedCode = '';
    let resolvedKey = '';

    if (parsedUrl) {
      resolvedCode = parsedUrl.code;
      resolvedKey = parsedUrl.key;
    } else if (MANUAL_CODE_REGEX.test(trimmed)) {
      resolvedCode = trimmed.toUpperCase();
      resolvedKey = 'a1b2c3d4e5f60718293a4b5c';
    } else {
      setErrorMsg(t.qrInvalidError);
      return;
    }

    setErrorMsg(null);
    setJoining(true);
    setTimeout(() => {
      setJoining(false);
      onPairSuccess(resolvedCode, resolvedKey);
    }, 320);
  };

  return (
    <div className="space-y-3.5" data-testid="qr-scanner-screen">
      <div className="flex items-center justify-between gap-2">
        <div>
          <h3 className="text-sm font-bold text-zinc-100">{t.qrPairTitle}</h3>
          <p className="text-[11px] text-zinc-400 mt-0.5">{t.qrScanHint}</p>
        </div>
        <span
          className={`text-[11px] font-semibold shrink-0 ${
            pairStatus === 'connected'
              ? 'text-emerald-400'
              : pairStatus === 'expired'
              ? 'text-amber-400'
              : 'text-zinc-500'
          }`}
        >
          {pairStatus === 'connected'
            ? t.pairStatusConnected
            : pairStatus === 'expired'
            ? t.pairStatusExpired
            : t.pairStatusDisconnected}
        </span>
      </div>

      {/* Scanner-Only CameraX + ML Kit QR Viewfinder (NO QR Code Generator on Mobile) */}
      <div className="relative rounded-2xl border border-zinc-800 bg-[#0b0b0e] p-4 flex flex-col items-center justify-center gap-3 overflow-hidden">
        <div className="relative w-44 h-44 rounded-2xl border border-zinc-800 bg-gradient-to-b from-[#0e1117] to-[#080a0e] flex items-center justify-center overflow-hidden">
          {/* Crimson / Cyan Corner Reticles */}
          <span className="absolute top-2.5 left-2.5 w-4 h-4 border-t-2 border-l-2 border-[#E82127] rounded-tl-md" />
          <span className="absolute top-2.5 right-2.5 w-4 h-4 border-t-2 border-r-2 border-[#00D1FF] rounded-tr-md" />
          <span className="absolute bottom-2.5 left-2.5 w-4 h-4 border-b-2 border-l-2 border-[#00D1FF] rounded-bl-md" />
          <span className="absolute bottom-2.5 right-2.5 w-4 h-4 border-b-2 border-r-2 border-[#E82127] rounded-br-md" />

          {pairStatus === 'connected' ? (
            <div className="flex flex-col items-center gap-1.5 text-center px-3">
              <CheckCircle2 className="w-8 h-8 text-emerald-400" />
              <p className="text-xs font-mono font-bold text-zinc-100">{pairCode}</p>
              <p className="text-[10px] text-emerald-400">{t.pairStatusConnected}</p>
            </div>
          ) : (
            <div className="flex flex-col items-center gap-2 text-zinc-400">
              <Camera className="w-9 h-9 text-zinc-500" />
              <ScanLine className="w-16 h-5 text-[#00D1FF] animate-pulse" />
              <span className="text-[9.5px] font-mono uppercase tracking-wider text-zinc-500">
                CameraX Scanner
              </span>
            </div>
          )}
        </div>

        <button
          type="button"
          disabled={joining}
          onClick={() => runJoin(sampleQrUrl)}
          className="w-full min-h-[42px] rounded-xl bg-red-600 px-3 py-2 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-60 transition-colors"
        >
          {joining ? t.qrJoining : t.qrSimulateScan}
        </button>

        {pairStatus === 'connected' && (
          <button
            type="button"
            onClick={onDisconnectPair}
            className="w-full min-h-[38px] rounded-xl border border-zinc-700 bg-[#141418] px-3 py-2 text-xs font-medium text-zinc-200 hover:border-red-500 flex items-center justify-center gap-1.5 transition-colors"
          >
            <Unplug className="w-3.5 h-3.5" />
            <span>{t.disconnectPair}</span>
          </button>
        )}
      </div>

      {/* Manual Pairing Code / URL Input */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <label htmlFor="sim-qr-url" className="block text-[11px] font-medium text-zinc-400">
          {t.qrManualLabel}
        </label>
        <input
          id="sim-qr-url"
          type="text"
          value={manualInput}
          placeholder="TM-4821  /  https://teslamedia.onrender.com/?pair=..."
          onChange={(e) => {
            setManualInput(e.target.value);
            if (errorMsg) setErrorMsg(null);
          }}
          className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-[11px] font-mono text-zinc-100 placeholder:text-zinc-600 focus:border-red-500 focus:outline-none"
        />
        {errorMsg && <p className="text-[11px] text-amber-400">{errorMsg}</p>}
        <button
          type="button"
          disabled={joining}
          onClick={() => runJoin(manualInput)}
          className="w-full min-h-[38px] rounded-lg border border-zinc-700 bg-[#18181b] text-xs font-semibold text-zinc-100 hover:border-zinc-500 transition-colors"
        >
          {t.qrJoinBtn} (POST /api/pair/join)
        </button>
      </div>

      {/* Bi-directional Google Account Sync Card */}
      <div className="rounded-2xl border border-cyan-500/30 bg-gradient-to-br from-cyan-950/25 via-[#121216] to-[#111115] p-3.5 space-y-2.5">
        <div className="flex items-start gap-2.5">
          <span className="h-8 w-8 rounded-xl border border-cyan-500/40 bg-cyan-950/50 flex items-center justify-center text-cyan-300 shrink-0">
            <Cloud className="w-4 h-4" />
          </span>
          <div className="min-w-0">
            <p className="text-xs font-bold text-zinc-100">{t.googleSyncTitle}</p>
            <p className="text-[10.5px] text-zinc-400 leading-snug mt-0.5">{t.googleSyncDesc}</p>
          </div>
        </div>

        {googleAccount ? (
          <div className="rounded-xl border border-emerald-500/35 bg-emerald-950/25 p-2.5 flex items-center justify-between gap-2">
            <div className="min-w-0">
              <p className="text-xs font-semibold text-zinc-100 truncate">
                {googleAccount.displayName || googleAccount.email || 'Google Account'}
              </p>
              <p className="text-[10px] font-mono text-emerald-300 truncate">
                {googleAccount.email} · {t.googleSyncedLabel}
              </p>
            </div>
            <button
              type="button"
              onClick={onSignOutGoogle}
              aria-label={t.googleSignOutBtn}
              className="shrink-0 rounded-lg border border-zinc-700 bg-[#141418] px-2.5 py-1.5 text-[10px] font-semibold text-zinc-300 hover:border-red-500 flex items-center gap-1"
            >
              <LogOut className="w-3 h-3" />
              <span>{t.googleSignOutBtn}</span>
            </button>
          </div>
        ) : (
          <button
            type="button"
            disabled={authBusy}
            onClick={onSignInGoogle}
            className="w-full min-h-[38px] rounded-xl border border-cyan-500/50 bg-cyan-950/40 hover:bg-cyan-900/50 text-xs font-semibold text-cyan-100 flex items-center justify-center gap-1.5 transition-colors disabled:opacity-50"
          >
            <LogIn className="w-3.5 h-3.5" />
            <span>{t.googleSignInBtn}</span>
          </button>
        )}
      </div>
    </div>
  );
};
