import {
  AppThemeMode,
  LatLngPoint,
  QuickControlId,
  TeslaModelId,
  VehicleGear,
} from '../../lib/teslaProtocol';

export type PhoneScreen =
  | 'vehicle'
  | 'climate'
  | 'charging'
  | 'location'
  | 'chargers'
  | 'media'
  | 'status'
  | 'qr_pair'
  | 'ble_key'
  | 'settings';

export type ClimateKeeperMode = 'off' | 'keep' | 'dog' | 'camp';

export type CabinOverheatMode = 'off' | 'no_ac' | 'on';

export type SeatPosition = 'fl' | 'fr' | 'rl' | 'rc' | 'rr';

export interface SeatHeaterState {
  fl: number;
  fr: number;
  rl: number;
  rc: number;
  rr: number;
}

export interface SyncedGoogleAccount {
  uid: string;
  email: string | null;
  displayName: string | null;
  photoURL?: string | null;
}

export interface VehicleGarageEntry {
  vin: string;
  nickname: string;
  modelId: TeslaModelId;
  paintId: string;
  tpmsMinBar: number;
}

export interface TrustedDevice {
  deviceId: string;
  label: string;
  trusted: boolean;
  lastSeen: number;
}

export interface ActivePairingPin {
  pin: string;
  userKey: string;
  expiresAt: number;
  directUrl: string;
}

export interface MediaHistoryItem {
  id: string;
  title: string;
  url: string;
  playedAt: number;
}

export interface SimulatorState {
  deviceId: string;
  deviceLabel: string;
  userKey: string;
  linkedUserKey: string | null;
  personalTheme: AppThemeMode | null;
  globalDefaultTheme: AppThemeMode;
  vehicles: VehicleGarageEntry[];
  modelId: TeslaModelId;
  paintId: string;
  tpmsMinBar: number;
  vin: string;
  serverBaseUrl: string;
  quickControlsOrder: QuickControlId[];
  googleAccount: SyncedGoogleAccount | null;
  trustedDevices: TrustedDevice[];
  activePin: ActivePairingPin | null;
  mediaHistory: MediaHistoryItem[];
  passivePhoneKey: boolean;
  requireBiometrics: boolean;
  uploadEnabled: boolean;
  lastUploadAt: number | null;
  climateOn: boolean;
  targetTempC: number;
  seatHeaters: SeatHeaterState;
  steeringWheelHeat: boolean;
  defrostOn: boolean;
  bioweaponOn: boolean;
  climateKeeper: ClimateKeeperMode;
  cabinOverheat: CabinOverheatMode;
  chargeLimitPct: number;
  chargeAmps: number;
  scheduledChargeEnabled: boolean;
  scheduledChargeTime: string;
  windowsVented: boolean;
  windowPositionPct: number;
  mirrorsFolded: boolean;
  steeringAngleDeg: number;
  gear: VehicleGear;
  speedKmh: number;
  chargePortOpen: boolean;
  chargePortHeaterOn: boolean;
  sentryOn: boolean;
  headlightsOn: boolean;
  fogLightsOn: boolean;
  taillightsOn: boolean;
  brakePressed: boolean;
  hazardsOn: boolean;
  lightsFlashing: boolean;
  vehicleLocation: LatLngPoint;
  userLocation: LatLngPoint;
}

export interface RtdbSyncLogEntry {
  id: string;
  timestamp: string;
  method: 'GET' | 'PUT' | 'PATCH' | 'DELETE';
  path: string;
  status: number;
  summary: string;
}

export interface CommandConfirmationState {
  label: string;
  phase: 'confirming' | 'confirmed';
}
