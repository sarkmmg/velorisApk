import { getCurrentFirebaseIdToken } from '../firebase';
import {
  ADMIN_USER_KEY,
  AppThemeMode,
  buildRtdbJsonUrl,
  buildRtdbPaths,
  computePairCode,
  DEFAULT_TPMS_MIN_BAR,
  TeslaModelId,
  VehicleTelemetryPayload,
} from './teslaProtocol';

export interface RtdbUserProfile {
  email: string | null;
  userKey: string;
  updatedAt: number;
}

export interface RtdbUserSettings {
  theme: AppThemeMode;
  language: 'ka' | 'en';
  quickControlsOrder: string[];
  updatedAt: number;
}

export interface RtdbTrustedDevice {
  deviceId: string;
  label: string;
  trusted: boolean;
  lastSeen: number;
}

export interface RtdbVehicleSettings {
  model: TeslaModelId;
  paintColor: string;
  tpmsMinBar: number;
  updatedAt: number;
}

export interface RtdbVehicleCommand {
  id: string;
  command: string;
  payload?: Record<string, unknown>;
  createdAt: number;
  deviceId: string;
}

export interface RtdbMediaHistoryEntry {
  id: string;
  title: string;
  url: string;
  playedAt: number;
}

export interface RtdbPairIndexEntry {
  userKey: string;
  email: string | null;
  updatedAt: number;
}

export interface RtdbRequestResult<T = unknown> {
  ok: boolean;
  status: number;
  method: 'GET' | 'PUT' | 'PATCH' | 'DELETE';
  path: string;
  data: T | null;
  note?: string;
}

// Local mirror for deterministic 6-digit _pairIndex entries so Preview linking works offline or unauthenticated
const localPairIndexFallback = new Map<string, RtdbPairIndexEntry>([
  [
    computePairCode(ADMIN_USER_KEY),
    {
      userKey: ADMIN_USER_KEY,
      email: 'sarkmmg@gmail.com',
      updatedAt: Date.now(),
    },
  ],
]);

async function rtdbRequest<T = unknown>(
  method: 'GET' | 'PUT' | 'PATCH' | 'DELETE',
  relativePath: string,
  body?: unknown
): Promise<RtdbRequestResult<T>> {
  const fullDisplayPath = `/teslamedia/${relativePath.replace(/^\/+/, '')}`;
  const init: RequestInit = {
    method,
    headers: body !== undefined ? { 'Content-Type': 'application/json' } : undefined,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  };
  try {
    const idToken = await getCurrentFirebaseIdToken(false);
    let res = await fetch(buildRtdbJsonUrl(relativePath, idToken), init);

    // If token expired and server returned 401, force-refresh Firebase ID token and retry once
    if (res.status === 401) {
      const refreshedToken = await getCurrentFirebaseIdToken(true);
      if (refreshedToken && refreshedToken !== idToken) {
        res = await fetch(buildRtdbJsonUrl(relativePath, refreshedToken), init);
      }
    }

    let parsed: T | null = null;
    if (res.ok && method !== 'DELETE') {
      try {
        parsed = (await res.json()) as T;
      } catch {
        parsed = null;
      }
    }
    return {
      ok: res.ok,
      status: res.status,
      method,
      path: fullDisplayPath,
      data: parsed,
    };
  } catch (err) {
    return {
      ok: false,
      status: 0,
      method,
      path: fullDisplayPath,
      data: null,
      note: err instanceof Error ? err.message : 'Network unavailable (cached locally)',
    };
  }
}

export async function syncRtdbProfile(
  userKey: string,
  email: string | null
): Promise<RtdbRequestResult<RtdbUserProfile>> {
  const paths = buildRtdbPaths(userKey);
  const payload: RtdbUserProfile = {
    email,
    userKey,
    updatedAt: Date.now(),
  };
  return rtdbRequest<RtdbUserProfile>('PUT', paths.relative.profile, payload);
}

export async function syncRtdbUserSettings(
  userKey: string,
  settings: Omit<RtdbUserSettings, 'updatedAt'>
): Promise<RtdbRequestResult<RtdbUserSettings>> {
  const paths = buildRtdbPaths(userKey);
  const payload: RtdbUserSettings = {
    ...settings,
    updatedAt: Date.now(),
  };
  return rtdbRequest<RtdbUserSettings>('PATCH', paths.relative.settings, payload);
}

export async function fetchRtdbUserSettings(
  userKey: string
): Promise<RtdbRequestResult<Partial<RtdbUserSettings>>> {
  const paths = buildRtdbPaths(userKey);
  return rtdbRequest<Partial<RtdbUserSettings>>('GET', paths.relative.settings);
}

export async function syncRtdbMediaHistory(
  userKey: string,
  history: RtdbMediaHistoryEntry[]
): Promise<RtdbRequestResult<RtdbMediaHistoryEntry[]>> {
  const paths = buildRtdbPaths(userKey);
  return rtdbRequest<RtdbMediaHistoryEntry[]>('PUT', paths.relative.history, history);
}

export async function registerRtdbTrustedDevice(
  userKey: string,
  device: RtdbTrustedDevice
): Promise<RtdbRequestResult<RtdbTrustedDevice>> {
  const paths = buildRtdbPaths(userKey, undefined, device.deviceId);
  return rtdbRequest<RtdbTrustedDevice>('PUT', paths.relative.device, device);
}

export async function fetchRtdbTrustedDevices(
  userKey: string
): Promise<RtdbRequestResult<Record<string, RtdbTrustedDevice>>> {
  const paths = buildRtdbPaths(userKey);
  return rtdbRequest<Record<string, RtdbTrustedDevice>>('GET', paths.relative.devices);
}

export async function removeRtdbTrustedDevice(
  userKey: string,
  deviceId: string
): Promise<RtdbRequestResult<null>> {
  const paths = buildRtdbPaths(userKey, undefined, deviceId);
  return rtdbRequest<null>('DELETE', paths.relative.device);
}

export async function syncRtdbVehicleTelemetry(
  userKey: string,
  vin: string,
  telemetry: VehicleTelemetryPayload
): Promise<RtdbRequestResult<Record<string, unknown>>> {
  const paths = buildRtdbPaths(userKey, vin);
  const payload = {
    vin: telemetry.vin,
    battery: telemetry.battery,
    range: telemetry.rangeKm,
    rangeKm: telemetry.rangeKm,
    speed: telemetry.speed,
    gear: telemetry.gear,
    lights: telemetry.lighting ?? {
      headlights: false,
      fogLights: false,
      taillights: false,
      brakeLights: false,
      hazards: false,
    },
    windows: telemetry.windowsOpen ?? false,
    windowPositionPct: telemetry.windowPositionPct ?? 0,
    frunkOpen: telemetry.frunkOpen ?? false,
    trunkOpen: telemetry.trunkOpen ?? false,
    chargePortOpen: telemetry.chargePortOpen ?? false,
    tpms: telemetry.tires,
    insideTemp: telemetry.insideTemp,
    outsideTemp: telemetry.outsideTemp,
    targetTemp: telemetry.targetTemp,
    climateOn: telemetry.climateOn,
    locked: telemetry.locked,
    sentry: telemetry.sentry,
    charging: telemetry.charging,
    odometerKm: telemetry.odometerKm,
    software: telemetry.software,
    asleep: telemetry.asleep,
    updatedAt: telemetry.updatedAt,
  };
  return rtdbRequest<Record<string, unknown>>('PUT', paths.relative.vehicleTelemetry, payload);
}

export async function syncRtdbVehicleSettings(
  userKey: string,
  vin: string,
  settings: { model: TeslaModelId; paintColor: string; tpmsMinBar: number }
): Promise<RtdbRequestResult<RtdbVehicleSettings>> {
  const paths = buildRtdbPaths(userKey, vin);
  const payload: RtdbVehicleSettings = {
    model: settings.model,
    paintColor: settings.paintColor,
    tpmsMinBar: Number.isFinite(settings.tpmsMinBar) ? settings.tpmsMinBar : DEFAULT_TPMS_MIN_BAR,
    updatedAt: Date.now(),
  };
  return rtdbRequest<RtdbVehicleSettings>('PUT', paths.relative.vehicleSettings, payload);
}

export async function pushRtdbVehicleCommand(
  userKey: string,
  vin: string,
  cmd: RtdbVehicleCommand
): Promise<RtdbRequestResult<RtdbVehicleCommand>> {
  const paths = buildRtdbPaths(userKey, vin);
  return rtdbRequest<RtdbVehicleCommand>('PUT', `${paths.relative.vehicleCommands}/${cmd.id}`, cmd);
}

export async function syncRtdbPairIndexAndAccountCode(
  userKey: string,
  email: string | null
): Promise<{
  pairCode: string;
  indexResult: RtdbRequestResult<RtdbPairIndexEntry>;
  accountResult: RtdbRequestResult<string>;
}> {
  const cleanKey = userKey.trim().toLowerCase();
  const pairCode = computePairCode(cleanKey);
  const entry: RtdbPairIndexEntry = {
    userKey: cleanKey,
    email,
    updatedAt: Date.now(),
  };
  localPairIndexFallback.set(pairCode, entry);

  const paths = buildRtdbPaths(cleanKey);
  const [indexResult, accountResult] = await Promise.all([
    rtdbRequest<RtdbPairIndexEntry>('PUT', `_pairIndex/${pairCode}`, entry),
    rtdbRequest<string>('PUT', paths.relative.accountPairCode, pairCode),
  ]);

  return { pairCode, indexResult, accountResult };
}

export async function lookupRtdbPairCode(code: string): Promise<{
  ok: boolean;
  userKey?: string;
  email?: string | null;
  result: RtdbRequestResult<RtdbPairIndexEntry | string>;
}> {
  const cleanCode = code.trim();
  const result = await rtdbRequest<RtdbPairIndexEntry | string>('GET', `_pairIndex/${cleanCode}`);

  let resolvedKey: string | null = null;
  let resolvedEmail: string | null = null;

  if (result.ok && result.data) {
    if (typeof result.data === 'string' && result.data.trim()) {
      resolvedKey = result.data.trim().toLowerCase();
    } else if (typeof result.data === 'object' && typeof result.data.userKey === 'string') {
      resolvedKey = result.data.userKey.trim().toLowerCase();
      resolvedEmail = typeof result.data.email === 'string' ? result.data.email : null;
    }
  }

  if (!resolvedKey) {
    const fallback = localPairIndexFallback.get(cleanCode);
    if (fallback?.userKey) {
      resolvedKey = fallback.userKey;
      resolvedEmail = fallback.email;
    }
  }

  if (!resolvedKey || resolvedKey.startsWith('guest_') || resolvedKey.startsWith('_')) {
    return { ok: false, result };
  }

  return { ok: true, userKey: resolvedKey, email: resolvedEmail, result };
}

export async function fetchRtdbGlobalDefaultTheme(): Promise<{
  theme: AppThemeMode | null;
  result: RtdbRequestResult<string>;
}> {
  const result = await rtdbRequest<string>('GET', '_globalConfig/defaultTheme');
  const val = result.data === 's3xy' || result.data === 'classic' ? result.data : null;
  return { theme: val, result };
}

export async function writeRtdbGlobalDefaultTheme(
  theme: AppThemeMode
): Promise<RtdbRequestResult<AppThemeMode>> {
  return rtdbRequest<AppThemeMode>('PUT', '_globalConfig/defaultTheme', theme);
}
