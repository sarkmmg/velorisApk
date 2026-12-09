import React from 'react';
import { Lock, Unlock, Zap } from 'lucide-react';
import topdownExteriorImg from '../assets/images/tesla_topdown_overhead_1796848396561.jpg';
import { PaintedVehicleCanvas } from './PaintedVehicleCanvas';

interface TeslaSilhouetteSvgProps {
  locked: boolean;
  trunkOpen: boolean;
  frunkOpen: boolean;
  chargePortOpen?: boolean;
  isCharging?: boolean;
  paintHex?: string;
  paintId?: string;
  tires?: {
    fl: number | null;
    fr: number | null;
    rl: number | null;
    rr: number | null;
  };
  onToggleLock?: () => void;
  onToggleFrunk?: () => void;
  onToggleTrunk?: () => void;
  onToggleChargePort?: () => void;
  disabled?: boolean;
  labels?: {
    frunk: string;
    trunk: string;
    port: string;
    lock: string;
    unlock: string;
  };
}

export const TeslaSilhouetteSvg: React.FC<TeslaSilhouetteSvgProps> = ({
  locked,
  trunkOpen,
  frunkOpen,
  chargePortOpen = false,
  isCharging = false,
  paintHex = '#A7B0BA',
  paintId = 'quicksilver',
  tires,
  onToggleLock,
  onToggleFrunk,
  onToggleTrunk,
  onToggleChargePort,
  disabled = false,
  labels = {
    frunk: 'Frunk',
    trunk: 'Trunk',
    port: 'Port',
    lock: 'Lock',
    unlock: 'Unlock',
  },
}) => {
  const formatTire = (v: number | null | undefined) =>
    typeof v === 'number' ? v.toFixed(1) : '—';

  const isLowTire = (v: number | null | undefined) =>
    typeof v === 'number' && v > 0.1 && v < 2.5;

  const interactive = Boolean(
    onToggleLock || onToggleFrunk || onToggleTrunk || onToggleChargePort
  );
  const resolvedPaintId =
    paintId && paintId !== 'quicksilver'
      ? paintId
      : paintHex?.toLowerCase() === '#b91c1c'
      ? 'ultra_red'
      : 'quicksilver';

  const renderTireMetric = (
    label: string,
    val: number | null | undefined,
    side: 'left' | 'right'
  ) => {
    const low = isLowTire(val);
    return (
      <div
        className={`flex items-center gap-1.5 ${
          side === 'left' ? 'justify-end' : 'justify-start flex-row-reverse'
        }`}
      >
        <div
          className={`min-w-[48px] rounded-xl border px-2 py-1.5 backdrop-blur-md transition-colors ${
            side === 'left' ? 'text-right' : 'text-left'
          } ${
            low
              ? 'border-amber-500/60 bg-amber-950/60 text-amber-200'
              : 'border-zinc-800/90 bg-[#101015]/90 text-zinc-100'
          }`}
        >
          <p className="text-[8.5px] font-mono uppercase tracking-wider text-zinc-500 leading-none">
            {label}
          </p>
          <p className="mt-0.5 text-[12px] font-mono font-bold tabular-nums leading-none">
            {formatTire(val)}
          </p>
          <p className="mt-0.5 text-[8px] font-mono text-zinc-500 leading-none">bar</p>
        </div>
        <span
          className={`h-px w-2.5 shrink-0 ${
            low ? 'bg-amber-500/70' : 'bg-zinc-700/80'
          }`}
        />
      </div>
    );
  };

  return (
    <div className="relative mx-auto w-full overflow-hidden rounded-2xl bg-black px-2 py-2.5 select-none">
      <div
        className={`grid items-center gap-1 ${
          tires ? 'grid-cols-[62px_minmax(0,1fr)_62px]' : 'grid-cols-1'
        }`}
      >
        {/* Left TPMS Column (FL / RL) */}
        {tires && (
          <div className="flex h-[228px] flex-col justify-between py-6">
            {renderTireMetric('FL', tires.fl, 'left')}
            {renderTireMetric('RL', tires.rl, 'left')}
          </div>
        )}

        {/* Aspect-locked Clean Flush Overhead Vehicle Stage (3:4) */}
        <div className="relative mx-auto w-full max-w-[172px] aspect-[3/4] overflow-hidden rounded-xl bg-black">
          <PaintedVehicleCanvas
            src={topdownExteriorImg}
            alt="Tesla vehicle clean overhead top-down view"
            paintId={resolvedPaintId}
            modelId="model_y"
            profile="overhead_topdown"
            className="h-full w-full object-cover object-center transition-all duration-300"
          />

          {/* Soft obsidian edge vignette */}
          <div
            className="pointer-events-none absolute inset-0"
            style={{
              background:
                'radial-gradient(ellipse at center, rgba(0,0,0,0) 54%, rgba(0,0,0,0.92) 98%)',
            }}
          />

          {/* Subtle status glows */}
          {frunkOpen && (
            <div className="pointer-events-none absolute top-[10%] left-1/2 -translate-x-1/2 h-9 w-16 rounded-full bg-red-600/40 blur-lg animate-pulse" />
          )}
          {trunkOpen && (
            <div className="pointer-events-none absolute bottom-[8%] left-1/2 -translate-x-1/2 h-9 w-16 rounded-full bg-red-600/40 blur-lg animate-pulse" />
          )}
          {(chargePortOpen || isCharging) && (
            <div
              className={`pointer-events-none absolute left-[18%] top-[77%] -translate-x-1/2 -translate-y-1/2 h-4 w-4 rounded-full blur-[3px] animate-pulse ${
                isCharging ? 'bg-emerald-400' : 'bg-amber-400'
              }`}
            />
          )}

          {/* Sleek Anatomically Positioned Hotspot Controls */}
          {interactive && (
            <>
              {/* Frunk pill over front hood */}
              {onToggleFrunk && (
                <button
                  type="button"
                  disabled={disabled}
                  onClick={onToggleFrunk}
                  style={{ left: '50%', top: '12%' }}
                  className={`absolute z-10 -translate-x-1/2 -translate-y-1/2 rounded-full px-2.5 py-0.5 text-[9.5px] font-semibold tracking-tight border backdrop-blur-md shadow-md transition-all active:scale-95 disabled:opacity-40 whitespace-nowrap ${
                    frunkOpen
                      ? 'bg-red-600/90 border-red-300/80 text-white shadow-[0_0_12px_rgba(220,38,38,0.45)]'
                      : 'bg-black/75 border-white/20 text-zinc-100 hover:border-white/45'
                  }`}
                >
                  {labels.frunk}
                </button>
              )}

              {/* Refined Lock/Unlock Ring centered on panoramic glass roof */}
              {onToggleLock && (
                <button
                  type="button"
                  disabled={disabled}
                  onClick={onToggleLock}
                  aria-label={locked ? labels.unlock : labels.lock}
                  style={{ left: '50%', top: '50%' }}
                  className={`absolute z-10 -translate-x-1/2 -translate-y-1/2 h-9 w-9 rounded-full border backdrop-blur-md flex items-center justify-center shadow-lg transition-all active:scale-90 disabled:opacity-40 ${
                    locked
                      ? 'bg-black/70 border-emerald-400/70 text-emerald-400 hover:border-emerald-300 shadow-[0_0_14px_rgba(16,185,129,0.28)]'
                      : 'bg-red-600/90 border-red-300/80 text-white shadow-[0_0_16px_rgba(220,38,38,0.5)]'
                  }`}
                >
                  {locked ? <Lock className="w-3.5 h-3.5" /> : <Unlock className="w-3.5 h-3.5" />}
                </button>
              )}

              {/* Compact Charge Port button positioned at rear-left fender port */}
              {onToggleChargePort && (
                <button
                  type="button"
                  disabled={disabled}
                  onClick={onToggleChargePort}
                  aria-label={labels.port}
                  style={{ left: '19%', top: '77%' }}
                  className={`absolute z-10 -translate-x-1/2 -translate-y-1/2 h-7 w-7 rounded-full border backdrop-blur-md flex items-center justify-center shadow-md transition-all active:scale-90 disabled:opacity-40 ${
                    isCharging
                      ? 'bg-emerald-500/90 border-emerald-200 text-zinc-950 shadow-[0_0_14px_rgba(16,185,129,0.55)]'
                      : chargePortOpen
                      ? 'bg-amber-500/90 border-amber-200 text-zinc-950 shadow-[0_0_12px_rgba(245,158,11,0.45)]'
                      : 'bg-black/75 border-white/25 text-zinc-200 hover:border-white/50'
                  }`}
                >
                  <Zap className="w-3 h-3" />
                </button>
              )}

              {/* Trunk pill over rear deck */}
              {onToggleTrunk && (
                <button
                  type="button"
                  disabled={disabled}
                  onClick={onToggleTrunk}
                  style={{ left: '50%', top: '89%' }}
                  className={`absolute z-10 -translate-x-1/2 -translate-y-1/2 rounded-full px-2.5 py-0.5 text-[9.5px] font-semibold tracking-tight border backdrop-blur-md shadow-md transition-all active:scale-95 disabled:opacity-40 whitespace-nowrap ${
                    trunkOpen
                      ? 'bg-red-600/90 border-red-300/80 text-white shadow-[0_0_12px_rgba(220,38,38,0.45)]'
                      : 'bg-black/75 border-white/20 text-zinc-100 hover:border-white/45'
                  }`}
                >
                  {labels.trunk}
                </button>
              )}
            </>
          )}
        </div>

        {/* Right TPMS Column (FR / RR) */}
        {tires && (
          <div className="flex h-[228px] flex-col justify-between py-6">
            {renderTireMetric('FR', tires.fr, 'right')}
            {renderTireMetric('RR', tires.rr, 'right')}
          </div>
        )}
      </div>
    </div>
  );
};
