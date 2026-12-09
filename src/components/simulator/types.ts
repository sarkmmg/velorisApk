import { LatLngPoint, QuickControlId, TeslaModelId, VehicleGear } from '../../lib/teslaProtocol';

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

export type PairStatus = 'disconnected' | 'connected' | 'expired';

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

export interface SimulatorState {
  modelId: TeslaModelId;
  paintId: string;
  vin: string;
  serverBaseUrl: string;
  quickControlsOrder: QuickControlId[];
  googleAccount: SyncedGoogleAccount | null;
  passivePhoneKey: boolean;
  requireBiometrics: boolean;
  pairStatus: PairStatus;
  pairCode: string | null;
  pairToken: string | null;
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

export interface ServerUploadLogEntry {
  id: string;
  timestamp: string;
  method: 'POST';
  endpoint: '/api/pair/join' | '/api/pair/vehicle';
  status: number;
  summary: string;
}

export interface CommandConfirmationState {
  label: string;
  phase: 'confirming' | 'confirmed';
}
