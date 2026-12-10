import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import {
  CheckCircle2,
  Clock,
  Cloud,
  ExternalLink,
  KeyRound,
  LogIn,
  LogOut,
  QrCode,
  ShieldCheck,
  Sparkles,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import { parsePairPinInput } from '../../lib/teslaProtocol';
import { ActivePairingPin, SyncedGoogleAccount } from './types';

interface QrPairTabProps {
  locale: AppLocale;
  userKey: string;
  deviceId: string;
  isCurrentDeviceTrusted: boolean;
  activePin: ActivePairingPin | null;
  nowMs: number;
  googleAccount: SyncedGoogleAccount | null;
  authBusy?: boolean;
  onGeneratePin: () => Promise<void>;
  onRedeemPin: (pin: string) => Promise<{ ok: boolean; error?: string }>;
  onSignInGoogle: () => void;
  onQuickSignInAccount: (email: string, displayName: string) => void;
  onSignOutGoogle: () => void;
}

export const QrPairTab: React.FC<QrPairTabProps> = ({
  locale,
  userKey,
  deviceId,
  isCurrentDeviceTrusted,
  activePin,
  nowMs,
  googleAccount,
  authBusy = false,
  onGeneratePin,
  onRedeemPin,
  onSignInGoogle,
  onQuickSignInAccount,
  onSignOutGoogle,
}) => {
  const t = STRINGS[locale];
  const [qrDataUrl, setQrDataUrl] = useState<string | null>(null);
  const [pinInput, setPinInput] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const remainingSec = activePin
    ? Math.max(0, Math.floor((activePin.expiresAt - nowMs) / 1000))
    : 0;
  const remainingMin = Math.floor(remainingSec / 60);
  const remainingRemSec = remainingSec % 60;
  const pinStillValid = Boolean(activePin && remainingSec > 0);

  useEffect(() => {
    let cancelled = false;
    if (!activePin || !pinStillValid) {
      setQrDataUrl(null);
      return;
    }
    QRCode.toDataURL(activePin.directUrl, {
      width: 220,
      margin: 2,
      color: {
        dark: '#09090B',
        light: '#F4F6FA',
      },
    })
      .then((url) => {
        if (!cancelled) setQrDataUrl(url);
      })
      .catch(() => {
        if (!cancelled) setQrDataUrl(null);
      });
    return () => {
      cancelled = true;
    };
  }, [activePin?.directUrl, pinStillValid]);

  const handleGenerate = async () => {
    setErrorMsg(null);
    setSuccessMsg(null);
    setBusy(true);
    try {
      await onGeneratePin();
    } finally {
      setBusy(false);
    }
  };

  const handleRedeem = async (raw: string) => {
    const parsedPin = parsePairPinInput(raw);
    if (!parsedPin) {
      setErrorMsg(t.qrInvalidError);
      setSuccessMsg(null);
      return;
    }
    setErrorMsg(null);
    setSuccessMsg(null);
    setBusy(true);
    try {
      const res = await onRedeemPin(parsedPin);
      if (res.ok) {
        setPinInput('');
        setSuccessMsg(
          locale === 'ka'
            ? `მოწყობილობა მუდმივად დაემატა სანდო სიაში (PIN ${parsedPin})`
            : `Device permanently trusted via PIN ${parsedPin}`
        );
      } else {
        setErrorMsg(res.error || t.qrInvalidError);
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-3.5" data-testid="qr-scanner-screen">
      {/* Header & Namespace Indicator */}
      <div className="flex items-center justify-between gap-2">
        <div className="min-w-0">
          <h3 className="text-sm font-bold text-zinc-100">{t.qrPairTitle}</h3>
          <p className="text-[10.5px] font-mono text-cyan-300 truncate">
            /teslamedia/{userKey}
          </p>
        </div>
        <span
          className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold shrink-0 ${
            isCurrentDeviceTrusted
              ? 'border-emerald-500/45 bg-emerald-950/40 text-emerald-300'
              : 'border-zinc-700 bg-zinc-900 text-zinc-400'
          }`}
        >
          <ShieldCheck className="w-3 h-3" />
          <span>{isCurrentDeviceTrusted ? t.pairStatusConnected : t.pairStatusDisconnected}</span>
        </span>
      </div>

      {/* Section 1: Generate One-Time 4-Digit PIN + Real Scannable QR (?pairPin=XXXX) */}
      <div className="rounded-2xl border border-zinc-800 bg-[#0d0d11] p-3.5 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            <QrCode className="w-4 h-4 text-red-400 shrink-0" />
            <p className="text-xs font-bold text-zinc-100 truncate">
              {locale === 'ka' ? '4-ნიშნა PIN + პირდაპირი QR' : 'One-Time 4-Digit PIN + QR'}
            </p>
          </div>
          {pinStillValid && (
            <span className="inline-flex items-center gap-1 text-[10px] font-mono text-amber-300 tabular-nums shrink-0">
              <Clock className="w-3 h-3" />
              {remainingMin}:{String(remainingRemSec).padStart(2, '0')}
            </span>
          )}
        </div>

        {activePin && pinStillValid ? (
          <div className="flex flex-col items-center gap-2.5">
            {qrDataUrl && (
              <div className="rounded-2xl bg-[#F4F6FA] p-2.5 shadow-lg border border-white/10">
                <img
                  src={qrDataUrl}
                  alt={`QR direct link for PIN ${activePin.pin}`}
                  data-testid="pair-pin-qr-image"
                  className="w-40 h-40 block"
                />
              </div>
            )}

            <div
              data-testid="generated-pairing-pin"
              className="flex items-center gap-2 rounded-xl border border-cyan-500/40 bg-cyan-950/25 px-4 py-2"
            >
              <KeyRound className="w-4 h-4 text-cyan-300" />
              <span className="font-mono text-xl font-black tracking-[0.28em] text-zinc-50 tabular-nums">
                {activePin.pin}
              </span>
            </div>

            <p className="text-[10px] font-mono text-zinc-400 break-all text-center px-1">
              {activePin.directUrl}
            </p>

            <button
              type="button"
              disabled={busy}
              onClick={() => handleRedeem(activePin.directUrl)}
              className="w-full min-h-[38px] rounded-xl border border-emerald-500/50 bg-emerald-950/35 hover:bg-emerald-950/55 px-3 py-2 text-xs font-semibold text-emerald-200 flex items-center justify-center gap-1.5 transition-colors"
            >
              <ExternalLink className="w-3.5 h-3.5" />
              <span>{t.qrOpenDirectLink}</span>
            </button>
          </div>
        ) : (
          <div className="rounded-xl border border-dashed border-zinc-800 bg-[#09090b] py-5 px-3 text-center space-y-1.5">
            <QrCode className="w-8 h-8 text-zinc-600 mx-auto" />
            <p className="text-[11px] text-zinc-400 leading-snug">{t.qrScanHint}</p>
            <p className="text-[10px] font-mono text-zinc-500">
              /teslamedia/_pairingPins/&#123;pin&#125; · {t.qrPinValidFor}
            </p>
          </div>
        )}

        <button
          type="button"
          disabled={busy}
          onClick={handleGenerate}
          className="w-full min-h-[42px] rounded-xl bg-red-600 px-3 py-2 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-60 transition-colors"
        >
          {t.qrSimulateScan}
        </button>
      </div>

      {/* Section 2: Manual 4-Digit PIN Entry (No long URLs for Tesla in-car browser!) */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <label htmlFor="sim-pair-pin-input" className="block text-[11px] font-medium text-zinc-300">
          {t.qrManualLabel}
        </label>
        <input
          id="sim-pair-pin-input"
          type="text"
          inputMode="numeric"
          value={pinInput}
          placeholder="4829"
          onChange={(e) => {
            setPinInput(e.target.value);
            if (errorMsg) setErrorMsg(null);
            if (successMsg) setSuccessMsg(null);
          }}
          className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-3 py-2.5 text-sm font-mono tracking-widest text-zinc-100 placeholder:text-zinc-600 focus:border-cyan-400 focus:outline-none"
        />
        {errorMsg && (
          <p role="alert" className="text-[11px] text-amber-400">
            {errorMsg}
          </p>
        )}
        {successMsg && (
          <p className="text-[11px] text-emerald-400 flex items-center gap-1.5">
            <CheckCircle2 className="w-3.5 h-3.5 shrink-0" />
            <span>{successMsg}</span>
          </p>
        )}
        <button
          type="button"
          disabled={busy}
          onClick={() => handleRedeem(pinInput)}
          className="w-full min-h-[40px] rounded-xl border border-zinc-700 bg-[#18181d] text-xs font-semibold text-zinc-100 hover:border-cyan-400/70 transition-colors disabled:opacity-50"
        >
          {busy ? t.qrJoining : t.qrJoinBtn}
        </button>
      </div>

      {/* Section 3: Permanent Google Account Namespace (/teslamedia/{userKey}) */}
      <div className="rounded-2xl border border-cyan-500/30 bg-gradient-to-br from-cyan-950/20 via-[#121216] to-[#111115] p-3.5 space-y-2.5">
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
                {googleAccount.displayName || googleAccount.email}
              </p>
              <p className="text-[10px] font-mono text-emerald-300 truncate">
                /teslamedia/{userKey} · {deviceId}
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
          <div className="space-y-2">
            <button
              type="button"
              disabled={authBusy}
              onClick={onSignInGoogle}
              className="w-full min-h-[38px] rounded-xl border border-cyan-500/50 bg-cyan-950/40 hover:bg-cyan-900/50 text-xs font-semibold text-cyan-100 flex items-center justify-center gap-1.5 transition-colors disabled:opacity-50"
            >
              <LogIn className="w-3.5 h-3.5" />
              <span>{t.googleSignInBtn}</span>
            </button>

            <button
              type="button"
              onClick={() => onQuickSignInAccount('sarkmmg@gmail.com', 'sarkmmg')}
              className="w-full min-h-[34px] rounded-lg border border-zinc-800 bg-[#0c0c10] hover:border-zinc-600 px-2.5 py-1.5 text-[10.5px] font-mono text-zinc-300 flex items-center justify-center gap-1.5 transition-colors"
            >
              <Sparkles className="w-3 h-3 text-cyan-400" />
              <span>Sign in as sarkmmg@gmail.com</span>
            </button>
          </div>
        )}
      </div>
    </div>
  );
};
