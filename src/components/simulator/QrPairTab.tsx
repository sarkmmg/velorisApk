import React, { useState } from 'react';
import { CheckCircle2, QrCode, ScanLine, Unplug } from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import { parsePairingQrUrl, TESLAMEDIA_BASE_URL } from '../../lib/teslaProtocol';
import { PairStatus } from './types';

interface QrPairTabProps {
  locale: AppLocale;
  pairStatus: PairStatus;
  pairCode: string | null;
  onPairSuccess: (code: string, key: string) => void;
  onDisconnectPair: () => void;
}

const SAMPLE_QR_URL = `${TESLAMEDIA_BASE_URL}/?pair=TM-4821&k=a1b2c3d4e5f60718293a4b5c`;

export const QrPairTab: React.FC<QrPairTabProps> = ({
  locale,
  pairStatus,
  pairCode,
  onPairSuccess,
  onDisconnectPair,
}) => {
  const t = STRINGS[locale];
  const [manualUrl, setManualUrl] = useState(SAMPLE_QR_URL);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [joining, setJoining] = useState(false);

  const runJoin = (rawUrl: string) => {
    const parsed = parsePairingQrUrl(rawUrl);
    if (!parsed) {
      setErrorMsg(t.qrInvalidError);
      return;
    }
    setErrorMsg(null);
    setJoining(true);
    setTimeout(() => {
      setJoining(false);
      onPairSuccess(parsed.code, parsed.key);
    }, 350);
  };

  return (
    <div className="space-y-3.5">
      <div className="flex items-center justify-between">
        <div>
          <h3 className="text-sm font-bold text-zinc-100">{t.qrPairTitle}</h3>
          <p className="text-[11px] text-zinc-400 mt-0.5">{t.qrScanHint}</p>
        </div>
        <span
          className={`text-[11px] font-semibold ${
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

      {/* Simulated CameraX + ML Kit QR Viewfinder */}
      <div className="relative rounded-2xl border border-zinc-800 bg-[#0b0b0e] p-4 flex flex-col items-center justify-center gap-3 overflow-hidden">
        <div className="relative w-40 h-40 rounded-2xl border border-zinc-800 bg-[#121216] flex items-center justify-center">
          {/* Crimson Corner Reticles */}
          <span className="absolute top-2 left-2 w-4 h-4 border-t-2 border-l-2 border-red-500 rounded-tl-md" />
          <span className="absolute top-2 right-2 w-4 h-4 border-t-2 border-r-2 border-red-500 rounded-tr-md" />
          <span className="absolute bottom-2 left-2 w-4 h-4 border-b-2 border-l-2 border-red-500 rounded-bl-md" />
          <span className="absolute bottom-2 right-2 w-4 h-4 border-b-2 border-r-2 border-red-500 rounded-br-md" />

          {pairStatus === 'connected' ? (
            <div className="flex flex-col items-center gap-1.5 text-center px-3">
              <CheckCircle2 className="w-8 h-8 text-emerald-400" />
              <p className="text-xs font-mono font-bold text-zinc-100">{pairCode}</p>
              <p className="text-[10px] text-emerald-400">{t.pairStatusConnected}</p>
            </div>
          ) : (
            <div className="flex flex-col items-center gap-2 text-zinc-500">
              <QrCode className="w-12 h-12 text-zinc-400" />
              <ScanLine className="w-5 h-5 text-red-500" />
            </div>
          )}
        </div>

        <button
          type="button"
          disabled={joining}
          onClick={() => runJoin(SAMPLE_QR_URL)}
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

      {/* Manual QR URL Test Box */}
      <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3.5 space-y-2.5">
        <label htmlFor="sim-qr-url" className="block text-[11px] font-medium text-zinc-400">
          {t.qrManualLabel}
        </label>
        <input
          id="sim-qr-url"
          type="text"
          value={manualUrl}
          onChange={(e) => {
            setManualUrl(e.target.value);
            if (errorMsg) setErrorMsg(null);
          }}
          className="w-full rounded-lg border border-zinc-700 bg-[#09090b] px-2.5 py-2 text-[11px] font-mono text-zinc-100 focus:border-red-500 focus:outline-none"
        />
        {errorMsg && <p className="text-[11px] text-amber-400">{errorMsg}</p>}
        <button
          type="button"
          disabled={joining}
          onClick={() => runJoin(manualUrl)}
          className="w-full min-h-[38px] rounded-lg border border-zinc-700 bg-[#18181b] text-xs font-semibold text-zinc-100 hover:border-zinc-500 transition-colors"
        >
          {t.qrJoinBtn} (POST /api/pair/join)
        </button>
      </div>
    </div>
  );
};
