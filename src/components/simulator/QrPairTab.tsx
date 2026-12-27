import React, { useEffect, useRef, useState } from 'react';
import QRCode from 'qrcode';
import {
  Check,
  CheckCircle2,
  Copy,
  KeyRound,
  LogIn,
  LogOut,
  QrCode,
  ScanLine,
  ShieldCheck,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  buildPermanentPairQrUrl,
  computePairCode,
  parsePairingInput,
} from '../../lib/teslaProtocol';
import { SyncedGoogleAccount } from './types';

interface QrPairTabProps {
  locale: AppLocale;
  isLinked: boolean;
  userKey: string;
  serverBaseUrl?: string;
  googleAccount: SyncedGoogleAccount | null;
  authBusy?: boolean;
  onLinkByQrOrCode: (rawInput: string) => Promise<{ ok: boolean; error?: string }>;
  onSignInGoogle: () => void;
  onSignOutGoogle: () => void;
}

/**
 * Strict Host vs. Guest Pairing Screen:
 *
 * State A (`isLinked == true`):
 * - Automatically displays the permanent QR code (`{serverBaseUrl}/?pairKey={userKey}`),
 *   the deterministic FNV-1a 6-digit code (`computePairCode(userKey)`), and Logout.
 * - Strictly hides any code input, link button, QR scanner, or generate button.
 *
 * State B (`isLinked == false`, Guest):
 * - Strictly hides QR code and 6-digit code (Guests never get a QR code).
 * - Displays ONLY: (1) Scan/Paste QR Link, (2) Enter 6-Digit Code + Link button, (3) Sign in with Google.
 */
export const QrPairTab: React.FC<QrPairTabProps> = ({
  locale,
  isLinked,
  userKey,
  serverBaseUrl,
  googleAccount,
  authBusy = false,
  onLinkByQrOrCode,
  onSignInGoogle,
  onSignOutGoogle,
}) => {
  const t = STRINGS[locale];
  const [qrDataUrl, setQrDataUrl] = useState<string | null>(null);
  const [qrLinkInput, setQrLinkInput] = useState('');
  const [codeInput, setCodeInput] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [copiedCode, setCopiedCode] = useState(false);
  const [copiedLink, setCopiedLink] = useState(false);
  const copyTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const permanentQrUrl = isLinked ? buildPermanentPairQrUrl(userKey, serverBaseUrl) : '';
  const permanentPairCode = isLinked ? computePairCode(userKey) : '';
  const formattedPairCode =
    permanentPairCode.length === 6
      ? `${permanentPairCode.slice(0, 3)} ${permanentPairCode.slice(3)}`
      : permanentPairCode;

  useEffect(() => {
    return () => {
      if (copyTimerRef.current) clearTimeout(copyTimerRef.current);
    };
  }, []);

  useEffect(() => {
    let cancelled = false;
    if (!isLinked || !permanentQrUrl) {
      setQrDataUrl(null);
      return;
    }
    QRCode.toDataURL(permanentQrUrl, {
      width: 224,
      margin: 2,
      color: {
        dark: '#09090B',
        light: '#FFFFFF',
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
  }, [isLinked, permanentQrUrl]);

  const handleCopy = async (text: string, target: 'code' | 'link') => {
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      // Clipboard unavailable in non-secure context
    }
    if (copyTimerRef.current) clearTimeout(copyTimerRef.current);
    if (target === 'code') {
      setCopiedCode(true);
      setCopiedLink(false);
      copyTimerRef.current = setTimeout(() => setCopiedCode(false), 1800);
    } else {
      setCopiedLink(true);
      setCopiedCode(false);
      copyTimerRef.current = setTimeout(() => setCopiedLink(false), 1800);
    }
  };

  const handleSubmitGuestLink = async (raw: string) => {
    if (isLinked || busy) return;
    const parsed = parsePairingInput(raw);
    if (!parsed) {
      setErrorMsg(t.qrInvalidError);
      return;
    }
    setErrorMsg(null);
    setBusy(true);
    try {
      const res = await onLinkByQrOrCode(raw);
      if (res.ok) {
        setCodeInput('');
        setErrorMsg(null);
      } else {
        setErrorMsg(res.error || t.qrCodeNotFoundError);
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-3.5" data-testid="qr-pair-screen" data-pair-state={isLinked ? 'host' : 'guest'}>
      {/* Header & Namespace Status */}
      <div className="flex items-center justify-between gap-2">
        <div className="min-w-0">
          <h3 className="text-sm font-bold text-zinc-100">{t.qrPairTitle}</h3>
          <p className="text-[10.5px] font-mono text-cyan-300 truncate">
            /teslamedia/{userKey}
          </p>
        </div>
        <span
          className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold shrink-0 ${
            isLinked
              ? 'border-emerald-500/45 bg-emerald-950/40 text-emerald-300'
              : 'border-zinc-700 bg-zinc-900 text-zinc-400'
          }`}
        >
          <ShieldCheck className="w-3 h-3" />
          <span>{isLinked ? t.pairStatusConnected : t.pairStatusDisconnected}</span>
        </span>
      </div>

      {isLinked ? (
        /* STATE A (Host / Linked): Automatic Permanent QR + Deterministic 6-Digit Code + Logout ONLY */
        <div className="space-y-3.5" data-testid="pair-host-view">
          {/* Linked Account Bar + Logout */}
          <div className="rounded-2xl border border-emerald-500/35 bg-emerald-950/20 p-3 flex items-center justify-between gap-2">
            <div className="min-w-0 space-y-0.5">
              <div className="flex items-center gap-1.5">
                <CheckCircle2 className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                <p className="text-xs font-bold text-zinc-100 truncate">
                  {googleAccount?.displayName || userKey}
                </p>
              </div>
              <p className="text-[10px] font-mono text-cyan-300 truncate">
                /teslamedia/{userKey}
              </p>
              {googleAccount?.email && (
                <p className="text-[10px] text-zinc-400 truncate">{googleAccount.email}</p>
              )}
            </div>
            <button
              type="button"
              data-testid="pair-logout-btn"
              onClick={() => {
                setErrorMsg(null);
                setCodeInput('');
                onSignOutGoogle();
              }}
              aria-label={t.googleSignOutBtn}
              className="shrink-0 min-h-[36px] rounded-xl border border-red-500/55 bg-red-950/35 hover:bg-red-950/60 px-3 py-1.5 text-xs font-semibold text-red-200 flex items-center gap-1.5 transition-colors"
            >
              <LogOut className="w-3.5 h-3.5" />
              <span>{t.googleSignOutBtn}</span>
            </button>
          </div>

          {/* Permanent Unified QR + Deterministic 6-Digit Code Card */}
          <div className="rounded-2xl border border-zinc-800 bg-[#0d0d11] p-4 space-y-3.5">
            <div className="flex items-start gap-2.5">
              <QrCode className="w-4 h-4 text-cyan-400 shrink-0 mt-0.5" />
              <div className="min-w-0">
                <p className="text-xs font-bold text-zinc-100">{t.qrHostTitle}</p>
                <p className="text-[10.5px] text-zinc-400 leading-snug mt-0.5">{t.qrHostDesc}</p>
              </div>
            </div>

            {/* Deterministic 6-Digit Code */}
            <div className="flex justify-center">
              <div
                data-testid="permanent-pair-code"
                className="inline-flex items-center gap-2.5 rounded-xl border border-cyan-500/40 bg-cyan-950/25 px-5 py-2.5"
              >
                <KeyRound className="w-4 h-4 text-cyan-300 shrink-0" />
                <span className="font-mono text-2xl font-black tracking-[0.22em] text-zinc-50 tabular-nums">
                  {formattedPairCode}
                </span>
              </div>
            </div>

            {/* Permanent QR Code Image (?pairKey={userKey}) */}
            <div className="flex flex-col items-center gap-2.5">
              {qrDataUrl && (
                <div className="rounded-2xl bg-white p-2.5 shadow-lg border border-white/10">
                  <img
                    src={qrDataUrl}
                    alt={`Permanent QR for /teslamedia/${userKey}`}
                    data-testid="permanent-pair-qr-image"
                    className="w-44 h-44 block"
                  />
                </div>
              )}

              <p
                data-testid="permanent-pair-url"
                className="w-full rounded-lg border border-zinc-800 bg-[#09090B] px-2.5 py-2 text-[10px] font-mono text-cyan-300 break-all text-center"
              >
                {permanentQrUrl}
              </p>

              <div className="grid grid-cols-2 gap-2 w-full">
                <button
                  type="button"
                  onClick={() => handleCopy(permanentPairCode, 'code')}
                  className="min-h-[38px] rounded-xl border border-zinc-700 bg-[#15151a] hover:border-cyan-400/60 px-2.5 py-1.5 text-[11px] font-semibold text-zinc-100 flex items-center justify-center gap-1.5 transition-colors"
                >
                  {copiedCode ? (
                    <Check className="w-3.5 h-3.5 text-emerald-400" />
                  ) : (
                    <Copy className="w-3.5 h-3.5 text-zinc-400" />
                  )}
                  <span>{copiedCode ? t.qrCodeCopied : t.qrCopyCode}</span>
                </button>
                <button
                  type="button"
                  onClick={() => handleCopy(permanentQrUrl, 'link')}
                  className="min-h-[38px] rounded-xl bg-red-600 hover:bg-red-700 px-2.5 py-1.5 text-[11px] font-semibold text-white flex items-center justify-center gap-1.5 transition-colors"
                >
                  {copiedLink ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                  <span>{copiedLink ? t.qrLinkCopied : t.qrCopyLink}</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      ) : (
        /* STATE B (Guest): Strictly NO QR Code — ONLY (1) QR Scanner, (2) 6-Digit Code Entry, (3) Google Sign-In */
        <div className="space-y-3" data-testid="pair-guest-view">
          <p className="text-[11px] text-zinc-400 leading-relaxed">{t.qrGuestSubtitle}</p>

          {errorMsg && (
            <p
              role="alert"
              className="rounded-xl border border-amber-500/45 bg-amber-950/30 px-3 py-2 text-[11px] text-amber-300"
            >
              {errorMsg}
            </p>
          )}

          {/* Option 1: Scan or Paste QR Link (?pairKey=...) */}
          <div className="rounded-2xl border border-zinc-800 bg-[#0d0d11] p-3.5 space-y-2.5">
            <div className="flex items-center gap-2">
              <ScanLine className="w-4 h-4 text-cyan-400 shrink-0" />
              <label htmlFor="sim-pair-link-input" className="text-xs font-bold text-zinc-100">
                {t.qrScanTitle}
              </label>
            </div>
            <p className="text-[10.5px] text-zinc-400 leading-snug">{t.qrScanDesc}</p>
            <input
              id="sim-pair-link-input"
              data-testid="guest-qr-link-input"
              type="url"
              value={qrLinkInput}
              placeholder="https://teslamedia.onrender.com/?pairKey=..."
              onChange={(e) => {
                setQrLinkInput(e.target.value);
                if (errorMsg) setErrorMsg(null);
              }}
              className="w-full rounded-xl border border-zinc-700 bg-[#09090b] px-3 py-2 text-xs font-mono text-zinc-100 placeholder:text-zinc-600 focus:border-cyan-400 focus:outline-none"
            />
            <button
              type="button"
              disabled={busy || authBusy || !qrLinkInput.trim()}
              data-testid="guest-scan-qr-btn"
              onClick={() => handleSubmitGuestLink(qrLinkInput)}
              className="w-full min-h-[40px] rounded-xl border border-cyan-500/50 bg-cyan-950/35 hover:bg-cyan-900/45 px-3 py-2 text-xs font-semibold text-cyan-100 flex items-center justify-center gap-1.5 transition-colors disabled:opacity-50"
            >
              <ScanLine className="w-3.5 h-3.5" />
              <span>{t.qrScanCameraBtn}</span>
            </button>
          </div>

          {/* Option 2: Enter 6-Digit Code + Link Button (GET /teslamedia/_pairIndex/{code}.json) */}
          <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
            <div className="flex items-center gap-2">
              <KeyRound className="w-4 h-4 text-cyan-400 shrink-0" />
              <label htmlFor="sim-pair-code-input" className="text-xs font-bold text-zinc-100">
                {t.qrManualTitle}
              </label>
            </div>
            <input
              id="sim-pair-code-input"
              data-testid="guest-code-input"
              type="text"
              inputMode="numeric"
              maxLength={6}
              value={codeInput}
              placeholder="123456"
              aria-label={t.qrManualLabel}
              onChange={(e) => {
                const digits = e.target.value.replace(/\D/g, '').slice(0, 6);
                setCodeInput(digits);
                if (errorMsg) setErrorMsg(null);
              }}
              className="w-full rounded-xl border border-zinc-700 bg-[#09090b] px-3 py-2.5 text-center text-base font-mono tracking-[0.3em] text-zinc-100 placeholder:text-zinc-600 focus:border-cyan-400 focus:outline-none"
            />
            <button
              type="button"
              disabled={busy || authBusy || codeInput.length !== 6}
              data-testid="guest-link-code-btn"
              onClick={() => handleSubmitGuestLink(codeInput)}
              className="w-full min-h-[40px] rounded-xl bg-red-600 hover:bg-red-700 px-3 py-2 text-xs font-semibold text-white transition-colors disabled:opacity-45"
            >
              {busy ? t.qrJoining : t.qrJoinBtn}
            </button>
          </div>

          {/* Option 3: Sign in with Google */}
          <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
            <div className="min-w-0">
              <p className="text-xs font-bold text-zinc-100">{t.googleSignInBtn}</p>
              <p className="text-[10.5px] text-zinc-400 leading-snug mt-0.5">
                {t.googleSyncDesc}
              </p>
            </div>
            <button
              type="button"
              disabled={authBusy || busy}
              data-testid="guest-google-signin-btn"
              onClick={onSignInGoogle}
              className="w-full min-h-[40px] rounded-xl border border-zinc-700 bg-[#18181f] hover:border-cyan-400/60 px-3 py-2 text-xs font-semibold text-zinc-100 flex items-center justify-center gap-2 transition-colors disabled:opacity-50"
            >
              <LogIn className="w-3.5 h-3.5 text-cyan-300" />
              <span>{t.googleSignInBtn}</span>
            </button>
          </div>
        </div>
      )}
    </div>
  );
};
