import {
  ADMIN_USER_KEY,
  type AppThemeMode,
  buildRtdbPaths,
  computePairCode,
  DEFAULT_TPMS_MIN_BAR,
  type TeslaModelId,
  type VehicleTelemetryPayload,
} from './teslaProtocol.ts';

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

/**
 * Purely local in-memory preview store for the Web Simulator (`src/`).
 * Real Firebase RTDB writes (PUT/PATCH/DELETE) are intentionally disabled here so
 * simulator defaults (e.g. 41% / 149 km / 28410 km or demo VINs) NEVER pollute
 * the production `/teslamedia` database.
 */
const localPreviewStore = new Map<string, unknown>([
  ['_globalConfig/defaultTheme', 's3xy'],
  [
    `_pairIndex/${computePairCode(ADMIN_USER_KEY)}`,
    {
      userKey: ADMIN_USER_KEY,
      email: 'sarkmmg@gmail.com',
      updatedAt: Date.now(),
    } satisfies RtdbPairIndexEntry,
  ],
]);

function normalizeStoreKey(relativePath: string): string {
  return relativePath.replace(/^\/+|\/+$/g, '');
}

function readLocalCollectionOrValue<T>(key: string): T | null {
  if (localPreviewStore.has(key)) {
    return (localPreviewStore.get(key) as T) ?? null;
  }
  const prefix = `${key}/`;
  const collected: Record<string, unknown> = {};
  let found = false;
  for (const [k, v] of localPreviewStore.entries()) {
    if (k.startsWith(prefix)) {
      const childKey = k.slice(prefix.length);
      if (!childKey.includes('/')) {
        collected[childKey] = v;
        found = true;
      }
    }
  }
  return found ? (collected as T) : null;
}

async function rtdbRequest<T = unknown>(
  method: 'GET' | 'PUT' | 'PATCH' | 'DELETE',
  relativePath: string,
  body?: unknown
): Promise<RtdbRequestResult<T>> {
  const key = normalizeStoreKey(relativePath);
  const fullDisplayPath = `/teslamedia/${key}`;

  if (method === 'GET') {
    const value = readLocalCollectionOrValue<T>(key);
    return {
      ok: true,
      status: 200,
      method,
      path: fullDisplayPath,
      data: value,
      note: 'local-preview',
    };
  }

  if (method === 'PUT') {
    localPreviewStore.set(key, body ?? null);
    return {
      ok: true,
      status: 200,
      method,
      path: fullDisplayPath,
      data: (body as T) ?? null,
      note: 'local-preview',
    };
  }

  if (method === 'PATCH') {
    const existing = localPreviewStore.get(key);
    const merged =
      existing && typeof existing === 'object' && body && typeof body === 'object'
        ? { ...(existing as Record<string, unknown>), ...(body as Record<string, unknown>) }
        : body ?? null;
    localPreviewStore.set(key, merged);
    return {
      ok: true,
      status: 200,
      method,
      path: fullDisplayPath,
      data: (merged as T) ?? null,
      note: 'local-preview',
    };
  }

  // DELETE (also removes nested keys under the deleted path)
  localPreviewStore.delete(key);
  const prefix = `${key}/`;
  for (const existingKey of Array.from(localPreviewStore.keys())) {
    if (existingKey.startsWith(prefix)) {
      localPreviewStore.delete(existingKey);
    }
  }
  return {
    ok: true,
    status: 200,
    method: 'DELETE',
    path: fullDisplayPath,
    data: null,
    note: 'local-preview',
  };
}

export async function deleteRtdbGuestNamespace(
  guestUserKey: string
): Promise<RtdbRequestResult<null>> {
  const cleanKey = guestUserKey.trim();
  if (!cleanKey.startsWith('guest_')) {
    return {
      ok: false,
      status: 400,
      method: 'DELETE',
      path: `/teslamedia/${cleanKey}`,
      data: null,
      note: 'Only guest_* namespaces can be deleted',
    };
  }
  return rtdbRequest<null>('DELETE', cleanKey);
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
  const payload: Record<string, unknown> = {
    vin: telemetry.vin,
    battery: telemetry.battery,
    rangeKm: telemetry.rangeKm,
    odometerKm: telemetry.odometerKm,
    insideTemp: telemetry.insideTemp,
    outsideTemp: telemetry.outsideTemp,
    targetTemp: telemetry.targetTemp,
    climateOn: telemetry.climateOn,
    locked: telemetry.locked,
    sentry: telemetry.sentry,
    frunkOpen: telemetry.frunkOpen ?? false,
    trunkOpen: telemetry.trunkOpen ?? false,
    chargePortOpen: telemetry.chargePortOpen ?? false,
    gear: telemetry.gear,
    speed: telemetry.speed,
    charging: telemetry.charging,
    tires: telemetry.tires,
    updatedAt: telemetry.updatedAt,
  };
  return rtdbRequest<Record<string, unknown>>('PATCH', paths.relative.vehicleTelemetry, payload);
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
