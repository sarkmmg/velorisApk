import React from 'react';
import { AppLocale, STRINGS } from '../lib/i18n';
import {
  TESLA_BLE_UUIDS,
  TESLAMEDIA_BASE_URL,
  VehicleTelemetryPayload,
} from '../lib/teslaProtocol';
import { PairStatus, ServerUploadLogEntry } from './simulator/types';

export interface BleFrameLogEntry {
  id: string;
  timestamp: string;
  command: string;
  serviceUuid: string;
  characteristicUuid: string;
  chunkCount: number;
  hexPreview: string;
}

interface ProtocolInspectorPanelProps {
  locale: AppLocale;
  serverBaseUrl?: string;
  bleLogs: BleFrameLogEntry[];
  serverLogs: ServerUploadLogEntry[];
  telemetryPayload: VehicleTelemetryPayload;
  pairStatus: PairStatus;
  pairCode: string | null;
  pairToken: string | null;
  uploadEnabled: boolean;
  passivePhoneKey: boolean;
  enrolledKeyFingerprint: string | null;
}

export const ProtocolInspectorPanel: React.FC<ProtocolInspectorPanelProps> = ({
  locale,
  serverBaseUrl = TESLAMEDIA_BASE_URL,
  bleLogs,
  serverLogs,
  telemetryPayload,
  pairStatus,
  pairCode,
  pairToken,
  uploadEnabled,
  passivePhoneKey,
  enrolledKeyFingerprint,
}) => {
  const t = STRINGS[locale];
  const uploadEndpoint = `${serverBaseUrl.replace(/\/+$/, '')}/api/pair/vehicle`;
  const maskedToken = pairToken
    ? `${pairToken.slice(0, 6)}••••${pairToken.slice(-4)}`
    : '—';

  const statusText =
    pairStatus === 'connected'
      ? uploadEnabled
        ? 'Connected · Conflated Sync'
        : 'Connected · Upload Paused'
      : pairStatus === 'expired'
      ? '401 Expired · Re-scan QR'
      : 'Not Paired · Local BLE Only';

  return (
    <div className="space-y-6">
      {/* Vehicle Command BLE GATT Frame Monitor */}
      <section className="rounded-2xl border border-zinc-800 bg-[#111114] p-5 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2 pb-4 border-b border-zinc-800/80">
          <h2 className="text-base font-semibold text-zinc-100">{t.bleLogTitle}</h2>
          <span className="text-xs font-mono text-zinc-400">
            SVC {TESLA_BLE_UUIDS.service.slice(0, 8)} · WRITE{' '}
            {TESLA_BLE_UUIDS.writeCharacteristic.slice(0, 8)}
          </span>
        </div>

        <div className="mt-4 space-y-1.5 text-xs text-zinc-400">
          <div className="flex flex-wrap items-center gap-2">
            <span>StrongBox EC P-256:</span>
            <span className="font-mono text-zinc-200">
              {enrolledKeyFingerprint ?? t.keyNotGenerated}
            </span>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <span>Passive Phone-Key:</span>
            <span className="font-mono text-zinc-200">
              {passivePhoneKey ? 'ON' : 'OFF (default)'}
            </span>
            <span aria-hidden="true">·</span>
            <span>{t.foregroundActive}</span>
          </div>
        </div>

        <div className="mt-4 max-h-56 overflow-y-auto space-y-2.5 pr-1">
          {bleLogs.length === 0 ? (
            <p className="text-sm text-zinc-500 py-4">
              {locale === 'ka'
                ? 'მართეთ მანქანა, კლიმატი ან დამტენი მობილურ სიმულატორში BLE GATT ჩარჩოების სანახავად.'
                : 'Use Vehicle, Climate, or Charging controls in the simulator to inspect 2-byte length-prefixed BLE GATT frames.'}
            </p>
          ) : (
            bleLogs.map((entry) => (
              <div
                key={entry.id}
                className="rounded-xl border border-zinc-800/90 bg-[#09090B] p-3 font-mono text-xs"
              >
                <div className="flex items-center justify-between gap-3 text-zinc-300">
                  <span className="font-semibold text-red-400 truncate">{entry.command}</span>
                  <span className="text-zinc-500 tabular-nums shrink-0">
                    {entry.timestamp} · {entry.chunkCount} MTU{' '}
                    {entry.chunkCount === 1 ? 'chunk' : 'chunks'}
                  </span>
                </div>
                <p className="mt-1.5 break-all text-zinc-400 leading-relaxed">{entry.hexPreview}</p>
              </div>
            ))
          )}
        </div>
      </section>

      {/* TeslaMedia Server Pairing & Telemetry Upload Inspector */}
      <section className="rounded-2xl border border-zinc-800 bg-[#111114] p-5 sm:p-6 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2 pb-4 border-b border-zinc-800/80">
          <h2 className="text-base font-semibold text-zinc-100">{t.serverUploadTitle}</h2>
          <span
            className={`text-xs font-mono ${
              pairStatus === 'connected'
                ? 'text-emerald-400'
                : pairStatus === 'expired'
                ? 'text-amber-400'
                : 'text-zinc-400'
            }`}
          >
            {statusText}
          </span>
        </div>

        <div className="space-y-1.5 font-mono text-xs">
          <p className="text-zinc-300 break-all">POST {uploadEndpoint}</p>
          <div className="flex flex-wrap gap-x-4 gap-y-1 text-zinc-500">
            <span>
              X-Pair-Code: <span className="text-zinc-200">{pairCode ?? '—'}</span>
            </span>
            <span>
              X-Pair-Token: <span className="text-zinc-200">{maskedToken}</span>
            </span>
          </div>
        </div>

        {serverLogs.length > 0 && (
          <div className="space-y-1.5 max-h-32 overflow-y-auto pr-1">
            {serverLogs.map((log) => (
              <div
                key={log.id}
                className="rounded-lg border border-zinc-800/80 bg-[#09090B] px-3 py-2 font-mono text-[11px] flex items-center justify-between gap-2"
              >
                <div className="flex items-center gap-2 min-w-0">
                  <span
                    className={`font-semibold shrink-0 ${
                      log.status >= 200 && log.status < 300 ? 'text-emerald-400' : 'text-amber-400'
                    }`}
                  >
                    {log.status}
                  </span>
                  <span className="text-zinc-200 shrink-0">
                    {log.method} {log.endpoint}
                  </span>
                  <span className="text-zinc-500 truncate">{log.summary}</span>
                </div>
                <span className="text-zinc-500 tabular-nums shrink-0">{log.timestamp}</span>
              </div>
            ))}
          </div>
        )}

        <pre
          data-testid="telemetry-json-preview"
          className="rounded-xl border border-zinc-800/90 bg-[#09090B] p-4 font-mono text-xs text-zinc-200 overflow-x-auto max-h-72 tabular-nums leading-relaxed"
        >
          {JSON.stringify(telemetryPayload, null, 2)}
        </pre>
      </section>
    </div>
  );
};
