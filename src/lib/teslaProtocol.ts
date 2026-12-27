export const TESLA_BLE_UUIDS = {
  service: '00000211-b2d1-43f0-9b88-960cebf8b91e',
  writeCharacteristic: '00000212-b2d1-43f0-9b88-960cebf8b91e',
  indicateCharacteristic: '00000213-b2d1-43f0-9b88-960cebf8b91e',
} as const;

export const TESLAMEDIA_BASE_URL = 'https://teslamedia.onrender.com';
export const RTDB_BASE_URL =
  'https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia';
export const ADMIN_USER_KEY = 'sarkmmg';
export const DEFAULT_TPMS_MIN_BAR = 2.6;

/**
 * Builds a Firebase Realtime Database REST `.json` URL and appends `?auth={idToken}`
 * when a Firebase Auth ID token is available (preventing 401 Unauthorized on protected rules).
 */
export function buildRtdbJsonUrl(relativePath: string, authToken?: string | null): string {
  const clean = relativePath.replace(/^\/+/, '');
  const base = `${RTDB_BASE_URL}/${clean}.json`;
  const token = typeof authToken === 'string' ? authToken.trim() : '';
  return token ? `${base}?auth=${encodeURIComponent(token)}` : base;
}

const VIN_REGEX = /^[A-HJ-NPR-Z0-9]{17}$/;
const BLE_NAME_REGEX = /^S[0-9a-fA-F]{16}C$/;
const PAIR_CODE_6_DIGIT_REGEX = /^\d{6}$/;
const PAIR_KEY_REGEX = /^[a-z0-9_-]{2,64}$/i;
const MILES_TO_KM = 1.60934;
const PSI_TO_BAR = 0.0689476;

export type AppThemeMode = 's3xy' | 'classic';

export type TeslaModelId = 'model_y' | 'model_3' | 'model_s' | 'model_x' | 'cybertruck' | 'roadster';

export type VehicleGear = 'P' | 'R' | 'N' | 'D';

export type QuickControlId =
  | 'doors'
  | 'climate'
  | 'frunk'
  | 'trunk'
  | 'port'
  | 'windows'
  | 'hazards'
  | 'lights'
  | 'fog_lights'
  | 'mirrors'
  | 'wake'
  | 'honk'
  | 'sentry'
  | 'ble';

export const DEFAULT_QUICK_CONTROLS_ORDER: QuickControlId[] = [
  'doors',
  'climate',
  'frunk',
  'trunk',
  'port',
  'windows',
  'hazards',
  'lights',
  'fog_lights',
  'mirrors',
  'wake',
  'honk',
  'sentry',
  'ble',
];

const QUICK_CONTROL_ID_SET = new Set<string>(DEFAULT_QUICK_CONTROLS_ORDER);

/**
 * Formats charging remaining minutes into human-readable hours + minutes
 * (e.g., 465 -> "7სთ 45წთ" in KA, "7h 45m" in EN).
 */
export function formatChargeEta(
  minutes: number | null | undefined,
  locale: 'ka' | 'en'
): string {
  if (typeof minutes !== 'number' || !Number.isFinite(minutes) || minutes <= 0) {
    return '—';
  }
  const total = Math.round(minutes);
  const hours = Math.floor(total / 60);
  const mins = total % 60;
  if (hours <= 0) {
    return locale === 'ka' ? `${mins}წთ` : `${mins}m`;
  }
  if (mins === 0) {
    return locale === 'ka' ? `${hours}სთ` : `${hours}h`;
  }
  return locale === 'ka' ? `${hours}სთ ${mins}წთ` : `${hours}h ${mins}m`;
}

/**
 * Reorders quick control IDs cleanly for drag-and-drop.
 */
export function reorderQuickControls(
  order: readonly QuickControlId[],
  fromIndex: number,
  toIndex: number
): QuickControlId[] {
  if (
    fromIndex === toIndex ||
    fromIndex < 0 ||
    toIndex < 0 ||
    fromIndex >= order.length ||
    toIndex >= order.length
  ) {
    return [...order];
  }
  const next = [...order];
  const [moved] = next.splice(fromIndex, 1);
  next.splice(toIndex, 0, moved);
  return next;
}

/**
 * Sanitizes any persisted/cloud quickControlsOrder so every known command appears exactly once.
 */
export function sanitizeQuickControlsOrder(raw: unknown): QuickControlId[] {
  const seen = new Set<QuickControlId>();
  const result: QuickControlId[] = [];
  if (Array.isArray(raw)) {
    for (const item of raw) {
      if (typeof item === 'string' && QUICK_CONTROL_ID_SET.has(item)) {
        const id = item as QuickControlId;
        if (!seen.has(id)) {
          seen.add(id);
          result.push(id);
        }
      }
    }
  }
  for (const fallback of DEFAULT_QUICK_CONTROLS_ORDER) {
    if (!seen.has(fallback)) {
      seen.add(fallback);
      result.push(fallback);
    }
  }
  return result;
}

/**
 * Validates and normalizes the configurable companion server base URL.
 */
export function normalizeServerBaseUrl(raw: string): string {
  const trimmed = raw.trim().replace(/\/+$/, '');
  if (!trimmed) return TESLAMEDIA_BASE_URL;
  const hasExplicitScheme = /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(trimmed);
  const candidate = hasExplicitScheme ? trimmed : `https://${trimmed}`;
  try {
    const parsed = new URL(candidate);
    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
      return TESLAMEDIA_BASE_URL;
    }
    return parsed.origin + parsed.pathname.replace(/\/+$/, '');
  } catch {
    return TESLAMEDIA_BASE_URL;
  }
}

export interface TeslaModelPreset {
  id: TeslaModelId;
  name: string;
  bodyStyle: 'suv' | 'sedan' | 'truck' | 'coupe';
}

export interface TeslaPaintPreset {
  id: string;
  nameEn: string;
  nameKa: string;
  hex: string;
  highlightHex: string;
  shadowHex: string;
}

export const TESLA_MODELS: TeslaModelPreset[] = [
  { id: 'model_y', name: 'Model Y', bodyStyle: 'suv' },
  { id: 'model_3', name: 'Model 3', bodyStyle: 'sedan' },
  { id: 'model_s', name: 'Model S', bodyStyle: 'sedan' },
  { id: 'model_x', name: 'Model X', bodyStyle: 'suv' },
  { id: 'cybertruck', name: 'Cybertruck', bodyStyle: 'truck' },
  { id: 'roadster', name: 'Roadster', bodyStyle: 'coupe' },
];

export const TESLA_PAINTS: TeslaPaintPreset[] = [
  {
    id: 'quicksilver',
    nameEn: 'Quicksilver',
    nameKa: 'ქვიქსილვერი',
    hex: '#A7B0BA',
    highlightHex: '#E5EAF0',
    shadowHex: '#4E5661',
  },
  {
    id: 'pearl_white',
    nameEn: 'Pearl White',
    nameKa: 'თეთრი მარგალიტი',
    hex: '#E4E7EC',
    highlightHex: '#FFFFFF',
    shadowHex: '#89929E',
  },
  {
    id: 'solid_black',
    nameEn: 'Solid Black',
    nameKa: 'შავი',
    hex: '#22252A',
    highlightHex: '#4A5059',
    shadowHex: '#0A0B0D',
  },
  {
    id: 'stealth_grey',
    nameEn: 'Stealth Grey',
    nameKa: 'მუქი ნაცრისფერი',
    hex: '#4A525D',
    highlightHex: '#7D8794',
    shadowHex: '#20242A',
  },
  {
    id: 'deep_blue',
    nameEn: 'Deep Blue',
    nameKa: 'მუქი ლურჯი',
    hex: '#1F4270',
    highlightHex: '#4973A8',
    shadowHex: '#0D1E36',
  },
  {
    id: 'ultra_red',
    nameEn: 'Ultra Red',
    nameKa: 'ულტრა წითელი',
    hex: '#B91C1C',
    highlightHex: '#EA4A4A',
    shadowHex: '#5C0B0B',
  },
];

export interface LatLngPoint {
  lat: number;
  lng: number;
}

export interface GeorgiaChargerRegion {
  id: string;
  nameKa: string;
  nameEn: string;
  queryCity: string;
  center: LatLngPoint;
  zoom: number;
  /** Optional sub-zone centers queried in parallel to cover suburbs & highways (e.g. Tskneti, Bagebi, Dighomi) */
  extraCenters?: LatLngPoint[];
}

export const GEORGIA_CHARGER_REGIONS: GeorgiaChargerRegion[] = [
  {
    id: 'tbilisi',
    nameKa: 'თბილისი',
    nameEn: 'Tbilisi',
    queryCity: 'Tbilisi, Georgia',
    center: { lat: 41.7151, lng: 44.8271 },
    zoom: 12,
    extraCenters: [
      { lat: 41.6945, lng: 44.7145 }, // Tskneti / Tskneti Highway / Bagebi / Vake
      { lat: 41.7580, lng: 44.7760 }, // Saburtalo / Dighomi / Gldani
      { lat: 41.6920, lng: 44.8880 }, // Isani / Airport Highway / East Point
    ],
  },
  {
    id: 'tskneti',
    nameKa: 'წყნეთი',
    nameEn: 'Tskneti',
    queryCity: 'Tskneti, Tbilisi, Georgia',
    center: { lat: 41.6942, lng: 44.7025 },
    zoom: 13,
    extraCenters: [
      { lat: 41.7038, lng: 44.7365 }, // Tskneti Highway / Bagebi / Kaklebi
    ],
  },
  {
    id: 'batumi',
    nameKa: 'ბათუმი',
    nameEn: 'Batumi',
    queryCity: 'Batumi, Georgia',
    center: { lat: 41.6168, lng: 41.6367 },
    zoom: 12,
  },
  {
    id: 'kutaisi',
    nameKa: 'ქუთაისი',
    nameEn: 'Kutaisi',
    queryCity: 'Kutaisi, Georgia',
    center: { lat: 42.2679, lng: 42.6946 },
    zoom: 12,
  },
  {
    id: 'gori',
    nameKa: 'გორი',
    nameEn: 'Gori',
    queryCity: 'Gori, Georgia',
    center: { lat: 41.9842, lng: 44.1158 },
    zoom: 12,
  },
  {
    id: 'gudauri',
    nameKa: 'გუდაური',
    nameEn: 'Gudauri',
    queryCity: 'Gudauri, Georgia',
    center: { lat: 42.4779, lng: 44.4762 },
    zoom: 12,
  },
  {
    id: 'telavi',
    nameKa: 'თელავი',
    nameEn: 'Telavi',
    queryCity: 'Telavi, Georgia',
    center: { lat: 41.9198, lng: 45.4731 },
    zoom: 12,
  },
];

export const LOW_BATTERY_THRESHOLD_PCT = 20;

export function isLowBatteryWarning(batteryPct: number | null | undefined): boolean {
  return typeof batteryPct === 'number' && Number.isFinite(batteryPct) && batteryPct <= LOW_BATTERY_THRESHOLD_PCT;
}

/**
 * Great-circle Haversine distance in kilometers between two WGS-84 coordinates.
 */
export function haversineDistanceKm(a: LatLngPoint, b: LatLngPoint): number {
  const R = 6371;
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const lat1 = toRad(a.lat);
  const lat2 = toRad(b.lat);
  const sinLat = Math.sin(dLat / 2);
  const sinLng = Math.sin(dLng / 2);
  const h = sinLat * sinLat + Math.cos(lat1) * Math.cos(lat2) * sinLng * sinLng;
  const c = 2 * Math.atan2(Math.sqrt(h), Math.sqrt(Math.max(0, 1 - h)));
  return Math.round(R * c * 100) / 100;
}

export function formatDistanceLabel(km: number, locale: 'ka' | 'en'): string {
  if (km < 1) {
    const meters = Math.round(km * 1000);
    return locale === 'ka' ? `${meters} მ` : `${meters} m`;
  }
  const rounded = km >= 10 ? Math.round(km) : Math.round(km * 10) / 10;
  return locale === 'ka' ? `${rounded} კმ` : `${rounded} km`;
}

export type EvConnectorCategory =
  | 'all'
  | 'ccs2'
  | 'ccs1'
  | 'gbt'
  | 'type2'
  | 'type1'
  | 'tesla'
  | 'chademo';

export type EvPowerTier = 'all' | 'ac' | 'fast50' | 'ultra100';

export type EvNetworkId =
  | 'all'
  | 'espace'
  | 'datene'
  | 'martev'
  | 'chargerplus'
  | 'ecocars'
  | 'electrify';

export interface GeorgianEvNetworkInfo {
  id: Exclude<EvNetworkId, 'all'>;
  label: string;
  searchQuery: string;
  accentClass: string;
}

export const GEORGIAN_EV_NETWORKS: GeorgianEvNetworkInfo[] = [
  {
    id: 'espace',
    label: 'E-Space',
    searchQuery: 'E-Space EV charging station Georgia',
    accentClass: 'border-sky-500/50 bg-sky-950/50 text-sky-300',
  },
  {
    id: 'datene',
    label: 'Da-tene',
    searchQuery: 'Da-tene დატენე EV charging station Georgia',
    accentClass: 'border-red-500/50 bg-red-950/50 text-red-300',
  },
  {
    id: 'martev',
    label: 'Martev',
    searchQuery: 'Martev EV charging station Georgia',
    accentClass: 'border-violet-500/50 bg-violet-950/50 text-violet-300',
  },
  {
    id: 'chargerplus',
    label: 'Charger+',
    searchQuery: 'Charger Plus C+ EV charging station Georgia',
    accentClass: 'border-lime-500/50 bg-lime-950/50 text-lime-300',
  },
  {
    id: 'ecocars',
    label: 'EcoCars',
    searchQuery: 'EcoCars EV charging station Georgia',
    accentClass: 'border-emerald-500/50 bg-emerald-950/50 text-emerald-300',
  },
  {
    id: 'electrify',
    label: 'Electrify',
    searchQuery: 'Electrify Georgia EV charging station',
    accentClass: 'border-teal-500/50 bg-teal-950/50 text-teal-300',
  },
];

export function detectGeorgianEvNetwork(
  name: string | null | undefined,
  address?: string | null
): Exclude<EvNetworkId, 'all'> | null {
  const hay = `${name ?? ''} ${address ?? ''}`.toLowerCase();
  if (hay.includes('da-tene') || hay.includes('datene') || hay.includes('da tene') || hay.includes('დატენე')) {
    return 'datene';
  }
  if (hay.includes('e-space') || hay.includes('espace') || hay.includes('e space') || hay.includes('ი-სპეის')) {
    return 'espace';
  }
  if (hay.includes('martev') || hay.includes('mart ev') || hay.includes('მარტევ') || hay.includes('მარტ ev')) {
    return 'martev';
  }
  if (hay.includes('charger+') || hay.includes('charger plus') || hay.includes('chargerplus')) {
    return 'chargerplus';
  }
  if (hay.includes('ecocars') || hay.includes('eco cars') || hay.includes('ეკოქარს')) {
    return 'ecocars';
  }
  if (hay.includes('electrify') || hay.includes('ელექტრიფაი')) {
    return 'electrify';
  }
  return null;
}

export function normalizeGoogleEvConnector(
  rawType: string | null | undefined
): Exclude<EvConnectorCategory, 'all'> | null {
  if (!rawType) return null;
  const upper = rawType.toUpperCase();
  if (upper.includes('CCS_COMBO_2') || upper.includes('CCS2')) {
    return 'ccs2';
  }
  if (upper.includes('CCS_COMBO_1') || upper.includes('CCS1')) {
    return 'ccs1';
  }
  if (upper.includes('GB_T') || upper.includes('GBT') || upper.includes('GB/T')) {
    return 'gbt';
  }
  if (upper.includes('TYPE_2') || upper.includes('MENNEKES')) {
    return 'type2';
  }
  if (upper.includes('J1772') || upper.includes('TYPE_1') || upper.includes('TYPE1')) {
    return 'type1';
  }
  if (upper.includes('TESLA') || upper.includes('NACS')) {
    return 'tesla';
  }
  if (upper.includes('CHADEMO')) {
    return 'chademo';
  }
  return null;
}

export function formatConnectorShortLabel(cat: Exclude<EvConnectorCategory, 'all'>): string {
  switch (cat) {
    case 'ccs2':
      return 'CCS2';
    case 'ccs1':
      return 'CCS1';
    case 'gbt':
      return 'GB/T';
    case 'type2':
      return 'Type 2';
    case 'type1':
      return 'Type 1';
    case 'tesla':
      return 'Tesla';
    case 'chademo':
      return 'CHAdeMO';
  }
}

export function matchesEvChargerFilter(
  station: {
    connectorTypes: Exclude<EvConnectorCategory, 'all'>[];
    maxKw: number | null;
    network?: Exclude<EvNetworkId, 'all'> | null;
  },
  connectorFilter: EvConnectorCategory,
  powerFilter: EvPowerTier,
  networkFilter: EvNetworkId = 'all'
): boolean {
  if (networkFilter !== 'all' && station.network !== networkFilter) {
    return false;
  }
  if (connectorFilter !== 'all' && !station.connectorTypes.includes(connectorFilter)) {
    return false;
  }
  if (powerFilter === 'ac') {
    return station.maxKw !== null && station.maxKw <= 22;
  }
  if (powerFilter === 'fast50') {
    return station.maxKw !== null && station.maxKw >= 50;
  }
  if (powerFilter === 'ultra100') {
    return station.maxKw !== null && station.maxKw >= 100;
  }
  return true;
}

export interface VehicleTelemetryPayload {
  vin: string | null;
  gear: VehicleGear;
  speed: number;
  battery: number | null;
  rangeKm: number | null;
  odometerKm: number | null;
  charging: {
    state: string | null;
    powerKw: number | null;
    minutesToFull: number | null;
    limit: number | null;
    voltage: number | null;
    currentA: number | null;
    addedKwh: number | null;
  };
  insideTemp: number | null;
  outsideTemp: number | null;
  targetTemp: number | null;
  climateOn: boolean | null;
  locked: boolean | null;
  sentry: boolean | null;
  frunkOpen: boolean | null;
  trunkOpen: boolean | null;
  chargePortOpen: boolean | null;
  windowsOpen: boolean | null;
  windowPositionPct?: number;
  mirrorsFolded?: boolean;
  steeringAngleDeg?: number;
  lighting?: {
    headlights: boolean;
    fogLights: boolean;
    taillights: boolean;
    brakeLights: boolean;
    hazards: boolean;
  };
  account?: {
    uid: string;
    email: string | null;
    displayName: string | null;
  } | null;
  asleep: boolean;
  tires: {
    fl: number | null;
    fr: number | null;
    rl: number | null;
    rr: number | null;
  };
  software: string | null;
  updatedAt: number;
}

/**
 * Triggers Drive safety warnings ONLY when gear === 'D' OR speed >= 3 km/h
 * and frunkOpen, trunkOpen, or chargePortOpen is true.
 * Strictly ignores windowsOpen.
 */
export function getDriveSafetyWarnings(
  telemetry: Pick<
    VehicleTelemetryPayload,
    'gear' | 'frunkOpen' | 'trunkOpen' | 'chargePortOpen'
  > & {
    speed?: number | null;
    windowsOpen?: boolean | null;
    charging?: { state?: string | null; powerKw?: number | null } | null;
  }
): ('frunk' | 'trunk' | 'chargePort')[] {
  const chargingState = telemetry.charging?.state?.toLowerCase() ?? '';
  const isActivelyCharging =
    chargingState === 'charging' ||
    chargingState === 'starting' ||
    chargingState === 'complete' ||
    (typeof telemetry.charging?.powerKw === 'number' && telemetry.charging.powerKw > 0);
  if (isActivelyCharging) return [];

  const inDriveOrMoving =
    telemetry.gear === 'D' ||
    (typeof telemetry.speed === 'number' && Number.isFinite(telemetry.speed) && telemetry.speed >= 3);
  if (!inDriveOrMoving) return [];
  const warnings: ('frunk' | 'trunk' | 'chargePort')[] = [];
  if (telemetry.frunkOpen) warnings.push('frunk');
  if (telemetry.trunkOpen) warnings.push('trunk');
  if (telemetry.chargePortOpen) warnings.push('chargePort');
  return warnings;
}

export function isTirePressureLow(
  pressureBar: number | null | undefined,
  tpmsMinBar: number = DEFAULT_TPMS_MIN_BAR
): boolean {
  return (
    typeof pressureBar === 'number' &&
    Number.isFinite(pressureBar) &&
    pressureBar > 0.1 &&
    pressureBar < tpmsMinBar
  );
}

/**
 * Derives permanent RTDB userKey:
 * - Authenticated Gmail/email -> username before '@', sanitized to lowercase [a-z0-9_]
 *   Example: "sarkmmg@gmail.com" -> "sarkmmg"
 * - Unauthenticated / guest -> "guest_{deviceId}"
 */
export function deriveUserKey(
  email: string | null | undefined,
  deviceId: string
): string {
  const safeDevice = deviceId
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_]+/g, '_')
    .replace(/^_+|_+$/g, '') || 'device';

  if (typeof email === 'string' && email.includes('@')) {
    const localPart = email.split('@')[0].trim().toLowerCase();
    const sanitized = localPart
      .replace(/[^a-z0-9_]+/g, '_')
      .replace(/_+/g, '_')
      .replace(/^_+|_+$/g, '');
    if (sanitized.length > 0) {
      return sanitized;
    }
  }
  return `guest_${safeDevice}`;
}

export function isAdminUserKey(userKey: string | null | undefined): boolean {
  return userKey === ADMIN_USER_KEY;
}

export function sanitizeVinKey(vin: string): string {
  const cleaned = vin.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
  return cleaned || 'UNASSIGNED_VIN';
}

/**
 * Deterministic FNV-1a 32-bit permanent 6-digit pair code (100000..999999).
 * Uses unsigned 32-bit Math.imul to match Android Kotlin Long arithmetic bit-for-bit.
 */
export function computePairCode(userKey: string): string {
  const normalized = userKey.trim();
  let h = 0x811c9dc5 >>> 0;
  for (let i = 0; i < normalized.length; i++) {
    h = (h ^ normalized.charCodeAt(i)) >>> 0;
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return String(100000 + (h % 900000));
}

export function buildPermanentPairQrUrl(
  userKey: string,
  baseUrl: string = TESLAMEDIA_BASE_URL
): string {
  const cleanKey = userKey.trim().toLowerCase();
  const normalizedBase = normalizeServerBaseUrl(baseUrl);
  return `${normalizedBase}/?pairKey=${encodeURIComponent(cleanKey)}`;
}

export type ParsedPairingInput =
  | { type: 'pairKey'; userKey: string }
  | { type: 'sixDigitCode'; code: string };

/**
 * Parses either:
 * - Permanent QR URL containing ?pairKey={userKey} (rejects guest_* and internal _* keys)
 * - Deterministic 6-digit pair code (e.g. "731942" or "731 942")
 */
export function parsePairingInput(raw: string): ParsedPairingInput | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;

  const digitsOnly = trimmed.replace(/[\s-]+/g, '');
  if (/^\d+$/.test(digitsOnly)) {
    return PAIR_CODE_6_DIGIT_REGEX.test(digitsOnly)
      ? { type: 'sixDigitCode', code: digitsOnly }
      : null;
  }

  let candidateKey: string | null = null;
  try {
    const parsed = new URL(trimmed);
    candidateKey = parsed.searchParams.get('pairKey')?.trim() ?? null;
  } catch {
    const match = trimmed.match(/[?&]pairKey=([^&#]+)/i);
    if (match) {
      try {
        candidateKey = decodeURIComponent(match[1]).trim();
      } catch {
        candidateKey = match[1].trim();
      }
    }
  }

  if (candidateKey) {
    const normalizedKey = candidateKey.toLowerCase();
    if (
      PAIR_KEY_REGEX.test(normalizedKey) &&
      !normalizedKey.startsWith('guest_') &&
      !normalizedKey.startsWith('_')
    ) {
      return { type: 'pairKey', userKey: normalizedKey };
    }
  }

  return null;
}

export function buildRtdbPaths(userKey: string, vin: string = 'UNASSIGNED_VIN', deviceId: string = 'device') {
  const safeUser =
    userKey
      .trim()
      .replace(/[^a-zA-Z0-9_-]+/g, '') || 'guest_device';
  const safeVin = sanitizeVinKey(vin);
  const safeDevice =
    deviceId
      .trim()
      .replace(/[^a-zA-Z0-9_-]+/g, '_') || 'device';

  const relative = {
    userRoot: `${safeUser}`,
    profile: `${safeUser}/profile`,
    settings: `${safeUser}/settings`,
    history: `${safeUser}/history`,
    accountPairCode: `${safeUser}/account/pairCode`,
    devices: `${safeUser}/devices`,
    device: `${safeUser}/devices/${safeDevice}`,
    vehicles: `${safeUser}/vehicles`,
    vehicleRoot: `${safeUser}/vehicles/${safeVin}`,
    vehicleTelemetry: `${safeUser}/vehicles/${safeVin}/telemetry`,
    vehicleSettings: `${safeUser}/vehicles/${safeVin}/settings`,
    vehicleCommands: `${safeUser}/vehicles/${safeVin}/commands`,
    globalConfig: `_globalConfig`,
    globalDefaultTheme: `_globalConfig/defaultTheme`,
  };

  return {
    baseUrl: RTDB_BASE_URL,
    relative,
    full: {
      userRoot: `${RTDB_BASE_URL}/${relative.userRoot}`,
      profile: `${RTDB_BASE_URL}/${relative.profile}`,
      settings: `${RTDB_BASE_URL}/${relative.settings}`,
      history: `${RTDB_BASE_URL}/${relative.history}`,
      accountPairCode: `${RTDB_BASE_URL}/${relative.accountPairCode}`,
      devices: `${RTDB_BASE_URL}/${relative.devices}`,
      device: `${RTDB_BASE_URL}/${relative.device}`,
      vehicles: `${RTDB_BASE_URL}/${relative.vehicles}`,
      vehicleRoot: `${RTDB_BASE_URL}/${relative.vehicleRoot}`,
      vehicleTelemetry: `${RTDB_BASE_URL}/${relative.vehicleTelemetry}`,
      vehicleSettings: `${RTDB_BASE_URL}/${relative.vehicleSettings}`,
      vehicleCommands: `${RTDB_BASE_URL}/${relative.vehicleCommands}`,
      globalDefaultTheme: `${RTDB_BASE_URL}/${relative.globalDefaultTheme}`,
    },
    pairIndexUrl: (code: string) =>
      `${RTDB_BASE_URL}/_pairIndex/${encodeURIComponent(code.trim().replace(/[^a-zA-Z0-9_-]/g, ''))}`,
  };
}

export interface FirebaseTelemetryPayload {
  battery: number;
  rangeKm: number;
  odometerKm: number;
  charging: {
    state: string;
    powerKw: number;
    minutesToFull: number;
    limit: number;
  };
  insideTemp: number;
  outsideTemp: number;
  locked: boolean;
  sentry: boolean;
  tires: {
    fl: number;
    fr: number;
    rl: number;
    rr: number;
  };
  software: string;
  updatedAt: number;
}

export interface MappedTelemetryResult {
  isAsleep: boolean;
  payload: FirebaseTelemetryPayload | null;
}

export function formatRelativeSeconds(
  updatedAtMs: number,
  nowMs: number,
  locale: 'ka' | 'en'
): string {
  const diffSec = Math.max(0, Math.floor((nowMs - updatedAtMs) / 1000));
  if (diffSec < 3) {
    return locale === 'ka' ? 'განახლდა ახლახან' : 'Updated just now';
  }
  if (diffSec < 60) {
    return locale === 'ka'
      ? `განახლდა ${diffSec} წამის წინ`
      : `Updated ${diffSec}s ago`;
  }
  const mins = Math.floor(diffSec / 60);
  return locale === 'ka'
    ? `განახლდა ${mins} წუთის წინ`
    : `Updated ${mins}m ago`;
}

/**
 * Pure RFC 3174 SHA-1 digest returning raw 20-byte Uint8Array.
 * Synchronous and zero-dependency so it runs identically in browsers and node:test.
 */
export function sha1Digest(asciiInput: string): Uint8Array {
  const bytes = new TextEncoder().encode(asciiInput);
  const bitLen = bytes.length * 8;
  const paddedLen = Math.ceil((bytes.length + 9) / 64) * 64;
  const padded = new Uint8Array(paddedLen);
  padded.set(bytes);
  padded[bytes.length] = 0x80;

  const view = new DataView(padded.buffer);
  view.setUint32(paddedLen - 4, bitLen >>> 0, false);
  view.setUint32(paddedLen - 8, Math.floor(bitLen / 0x100000000) >>> 0, false);

  let h0 = 0x67452301;
  let h1 = 0xefcdab89;
  let h2 = 0x98badcfe;
  let h3 = 0x10325476;
  let h4 = 0xc3d2e1f0;

  const w = new Uint32Array(80);
  const rotl = (n: number, s: number) => ((n << s) | (n >>> (32 - s))) >>> 0;

  for (let offset = 0; offset < paddedLen; offset += 64) {
    for (let i = 0; i < 16; i++) {
      w[i] = view.getUint32(offset + i * 4, false);
    }
    for (let i = 16; i < 80; i++) {
      w[i] = rotl(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
    }

    let a = h0;
    let b = h1;
    let c = h2;
    let d = h3;
    let e = h4;

    for (let i = 0; i < 80; i++) {
      let f = 0;
      let k = 0;
      if (i < 20) {
        f = (b & c) | (~b & d);
        k = 0x5a827999;
      } else if (i < 40) {
        f = b ^ c ^ d;
        k = 0x6ed9eba1;
      } else if (i < 60) {
        f = (b & c) | (b & d) | (c & d);
        k = 0x8f1bbcdc;
      } else {
        f = b ^ c ^ d;
        k = 0xca62c1d6;
      }
      const temp = (rotl(a, 5) + f + e + k + w[i]) >>> 0;
      e = d;
      d = c;
      c = rotl(b, 30);
      b = a;
      a = temp;
    }

    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
  }

  const out = new Uint8Array(20);
  const outView = new DataView(out.buffer);
  outView.setUint32(0, h0, false);
  outView.setUint32(4, h1, false);
  outView.setUint32(8, h2, false);
  outView.setUint32(12, h3, false);
  outView.setUint32(16, h4, false);
  return out;
}

export function isValidVin(vin: string): boolean {
  return VIN_REGEX.test(vin.trim().toUpperCase());
}

export function isTeslaBleName(localName: string): boolean {
  return BLE_NAME_REGEX.test(localName);
}

/**
 * Computes Tesla BLE local name: "S" + lowercase hex of first 8 bytes of SHA1(VIN) + "C".
 */
export function vinToBleLocalName(vin: string): string {
  const normalized = vin.trim().toUpperCase();
  if (!isValidVin(normalized)) {
    throw new Error('VIN must be 17 alphanumeric characters (excluding I, O, Q).');
  }
  const digest = sha1Digest(normalized);
  const hex = Array.from(digest.slice(0, 8))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
  return `S${hex}C`;
}

/**
 * Prefixes payload with 2-byte big-endian length and fragments into ATT MTU chunks.
 */
export function encodeBleFrame(protobufBytes: Uint8Array): Uint8Array {
  if (protobufBytes.length > 0xffff) {
    throw new RangeError(`BLE frame payload exceeds 65535 bytes (${protobufBytes.length})`);
  }
  const framed = new Uint8Array(2 + protobufBytes.length);
  framed[0] = (protobufBytes.length >> 8) & 0xff;
  framed[1] = protobufBytes.length & 0xff;
  framed.set(protobufBytes, 2);
  return framed;
}

export function fragmentForMtu(framedBytes: Uint8Array, negotiatedMtu: number): Uint8Array[] {
  const maxChunk = Math.max(20, negotiatedMtu - 3);
  const chunks: Uint8Array[] = [];
  for (let offset = 0; offset < framedBytes.length; offset += maxChunk) {
    chunks.push(framedBytes.slice(offset, Math.min(offset + maxChunk, framedBytes.length)));
  }
  return chunks;
}

export function toHexString(bytes: Uint8Array): string {
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, '0'))
    .join(' ');
}

export function buildShareIntentUrl(
  params: {
    title?: string;
    text?: string;
    url?: string;
  },
  baseUrl: string = TESLAMEDIA_BASE_URL
): string {
  const target = new URL(normalizeServerBaseUrl(baseUrl));
  if (params.title?.trim()) target.searchParams.set('title', params.title.trim());
  if (params.text?.trim()) target.searchParams.set('text', params.text.trim());
  if (params.url?.trim()) target.searchParams.set('url', params.url.trim());
  return target.toString();
}

function normalizeBar(val: unknown): number {
  const num = typeof val === 'number' && Number.isFinite(val) ? val : 0;
  const bar = num > 10 ? num * PSI_TO_BAR : num;
  return Math.round(bar * 10) / 10;
}

function finiteNumberOr(val: unknown, fallback: number): number {
  return typeof val === 'number' && Number.isFinite(val) ? val : fallback;
}

export function mapTeslemetryToFirebase(
  rawInput: Record<string, unknown>,
  nowEpochMs: number = Date.now()
): MappedTelemetryResult {
  const vehicle = (
    typeof rawInput.response === 'object' && rawInput.response !== null
      ? rawInput.response
      : rawInput
  ) as Record<string, unknown>;

  const stateRaw = typeof vehicle.state === 'string' ? vehicle.state.toLowerCase() : 'online';
  if (stateRaw === 'asleep' || stateRaw === 'offline') {
    return { isAsleep: true, payload: null };
  }

  const charge = (vehicle.charge_state ?? {}) as Record<string, unknown>;
  const vState = (vehicle.vehicle_state ?? {}) as Record<string, unknown>;
  const climate = (vehicle.climate_state ?? {}) as Record<string, unknown>;

  const rangeMiles = finiteNumberOr(charge.battery_range, 0);
  const odometerMiles = finiteNumberOr(vState.odometer, 0);
  const powerKw = finiteNumberOr(charge.charger_power, 0);
  const insideTemp = finiteNumberOr(climate.inside_temp, 0);
  const outsideTemp = finiteNumberOr(climate.outside_temp, 0);
  const carVersion = typeof vState.car_version === 'string' ? vState.car_version : 'unknown';

  const rawBatteryLevel =
    typeof charge.battery_level === 'number' && Number.isFinite(charge.battery_level)
      ? Math.floor(charge.battery_level)
      : null;
  const usableBatteryLevel =
    typeof charge.usable_battery_level === 'number' && Number.isFinite(charge.usable_battery_level)
      ? Math.floor(charge.usable_battery_level)
      : null;
  const battery =
    usableBatteryLevel !== null &&
    (usableBatteryLevel > 0 || rawBatteryLevel === null || rawBatteryLevel <= 2)
      ? usableBatteryLevel
      : (rawBatteryLevel ?? 0);

  return {
    isAsleep: false,
    payload: {
      battery,
      rangeKm: Math.round(rangeMiles * MILES_TO_KM),
      odometerKm: Math.round(odometerMiles * MILES_TO_KM),
      charging: {
        state: typeof charge.charging_state === 'string' ? charge.charging_state : 'Disconnected',
        powerKw: Math.round(powerKw * 10) / 10,
        minutesToFull: Math.round(finiteNumberOr(charge.minutes_to_full_charge, 0)),
        limit: Math.round(finiteNumberOr(charge.charge_limit_soc, 80)),
      },
      insideTemp: Math.round(insideTemp),
      outsideTemp: Math.round(outsideTemp),
      locked: typeof vState.locked === 'boolean' ? vState.locked : true,
      sentry: typeof vState.sentry_mode === 'boolean' ? vState.sentry_mode : false,
      tires: {
        fl: normalizeBar(vState.tpms_pressure_fl),
        fr: normalizeBar(vState.tpms_pressure_fr),
        rl: normalizeBar(vState.tpms_pressure_rl),
        rr: normalizeBar(vState.tpms_pressure_rr),
      },
      software: carVersion.split(' ')[0].trim(),
      updatedAt: nowEpochMs,
    },
  };
}
