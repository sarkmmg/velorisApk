import React, { useEffect, useRef, useState } from 'react';
import { Download } from 'lucide-react';
import { AppLocale, STRINGS } from './lib/i18n';
import {
  DEFAULT_QUICK_CONTROLS_ORDER,
  encodeBleFrame,
  fragmentForMtu,
  isLowBatteryWarning,
  isValidVin,
  LatLngPoint,
  normalizeServerBaseUrl,
  QuickControlId,
  sanitizeQuickControlsOrder,
  TESLA_BLE_UUIDS,
  TESLAMEDIA_BASE_URL,
  toHexString,
  VehicleGear,
  VehicleTelemetryPayload,
  vinToBleLocalName,
} from './lib/teslaProtocol';
import {
  saveUserPreferencesToCloud,
  signInWithGoogleAccount,
  signOutGoogleAccount,
  subscribeAuthState,
  subscribeUserPreferences,
} from './firebase';
import type { User } from 'firebase/auth';
import { S3xyDriveWordmark, TeslaMediaLogo } from './components/TeslaMediaLogo';
import { AndroidPhoneSimulator } from './components/AndroidPhoneSimulator';
import {
  BleFrameLogEntry,
  ProtocolInspectorPanel,
} from './components/ProtocolInspectorPanel';
import { AndroidCodeExplorer } from './components/AndroidCodeExplorer';
import { ProtocolArchitectureView } from './components/ProtocolArchitectureView';
import {
  CabinOverheatMode,
  ClimateKeeperMode,
  CommandConfirmationState,
  PhoneScreen,
  SeatPosition,
  ServerUploadLogEntry,
  SimulatorState,
} from './components/simulator/types';

type WorkspaceMode = 'simulator' | 'code' | 'protocol';

const INITIAL_VIN = '5YJ3E1EA1NF000001';
const STORAGE_QUICK_ORDER_KEY = 's3xy_quick_controls_order_v1';
const STORAGE_SERVER_URL_KEY = 's3xy_server_base_url_v1';

function loadCachedQuickOrder(): QuickControlId[] {
  try {
    const raw = localStorage.getItem(STORAGE_QUICK_ORDER_KEY);
    if (!raw) return [...DEFAULT_QUICK_CONTROLS_ORDER];
    return sanitizeQuickControlsOrder(JSON.parse(raw));
  } catch {
    return [...DEFAULT_QUICK_CONTROLS_ORDER];
  }
}

function loadCachedServerUrl(): string {
  try {
    const raw = localStorage.getItem(STORAGE_SERVER_URL_KEY);
    return raw ? normalizeServerBaseUrl(raw) : TESLAMEDIA_BASE_URL;
  } catch {
    return TESLAMEDIA_BASE_URL;
  }
}

const createInitialState = (): SimulatorState => ({
  modelId: 'model_y',
  paintId: 'quicksilver',
  vin: INITIAL_VIN,
  serverBaseUrl: loadCachedServerUrl(),
  quickControlsOrder: loadCachedQuickOrder(),
  googleAccount: null,
  passivePhoneKey: false,
  requireBiometrics: true,
  pairStatus: 'connected',
  pairCode: 'TM-4821',
  pairToken: 'tm_live_8c4e1a90d7f23b6e',
  uploadEnabled: true,
  lastUploadAt: Date.now() - 8000,
  climateOn: true,
  targetTempC: 21.0,
  seatHeaters: { fl: 2, fr: 0, rl: 0, rc: 0, rr: 0 },
  steeringWheelHeat: true,
  defrostOn: false,
  bioweaponOn: false,
  climateKeeper: 'off',
  cabinOverheat: 'no_ac',
  chargeLimitPct: 80,
  chargeAmps: 16,
  scheduledChargeEnabled: false,
  scheduledChargeTime: '23:30',
  windowsVented: false,
  windowPositionPct: 0,
  mirrorsFolded: false,
  steeringAngleDeg: 0,
  gear: 'P',
  chargePortOpen: true,
  chargePortHeaterOn: false,
  sentryOn: false,
  headlightsOn: false,
  fogLightsOn: false,
  taillightsOn: false,
  brakePressed: false,
  hazardsOn: false,
  lightsFlashing: false,
  vehicleLocation: { lat: 41.7089, lng: 44.7896 }, // Rustaveli / Vera, Tbilisi
  userLocation: { lat: 41.7124, lng: 44.7848 },
});

const createInitialTelemetry = (now: number): VehicleTelemetryPayload => ({
  vin: INITIAL_VIN,
  gear: 'P',
  battery: 41,
  rangeKm: 149,
  odometerKm: 28410,
  charging: {
    state: 'Charging',
    powerKw: 5.0,
    minutesToFull: 465,
    limit: 80,
    voltage: 232,
    currentA: 16,
    addedKwh: 12.4,
  },
  insideTemp: 21,
  outsideTemp: 11,
  targetTemp: 21.0,
  climateOn: true,
  locked: true,
  sentry: false,
  frunkOpen: false,
  trunkOpen: false,
  chargePortOpen: true,
  windowsOpen: false,
  windowPositionPct: 0,
  mirrorsFolded: false,
  steeringAngleDeg: 0,
  lighting: {
    headlights: false,
    fogLights: false,
    taillights: false,
    brakeLights: false,
    hazards: false,
  },
  account: null,
  asleep: false,
  tires: { fl: 2.9, fr: 2.9, rl: 2.8, rr: 2.9 },
  software: '2025.8.4',
  updatedAt: now - 5000,
});

export default function App() {
  const [locale, setLocale] = useState<AppLocale>('ka');
  const [workspaceMode, setWorkspaceMode] = useState<WorkspaceMode>('simulator');
  const [activeScreen, setActiveScreen] = useState<PhoneScreen>('vehicle');
  const [simState, setSimState] = useState<SimulatorState>(() => createInitialState());
  const [telemetry, setTelemetry] = useState<VehicleTelemetryPayload>(() =>
    createInitialTelemetry(Date.now())
  );
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [firebaseUser, setFirebaseUser] = useState<User | null>(null);
  const [authBusy, setAuthBusy] = useState(false);

  const [bluetoothEnabled, setBluetoothEnabled] = useState(true);
  const [permissionsGranted, setPermissionsGranted] = useState(true);
  const [showOnboarding, setShowOnboarding] = useState(false);

  const [bleScanning, setBleScanning] = useState(false);
  const [bleConnected, setBleConnected] = useState(true);
  const [discoveredDevices, setDiscoveredDevices] = useState<
    { localName: string; address: string; rssi: number }[]
  >([]);
  const [enrollmentStep, setEnrollmentStep] = useState<'idle' | 'tap_card' | 'enrolled'>(
    'enrolled'
  );
  const [enrolledFingerprint, setEnrolledFingerprint] = useState<string | null>(
    'EC-P256 · StrongBox · 04:a9:3e:..:7f'
  );
  const [confirmation, setConfirmation] = useState<CommandConfirmationState | null>(null);
  const confirmTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const clearConfirmRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const cloudSaveTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const simStateRef = useRef(simState);

  useEffect(() => {
    simStateRef.current = simState;
  }, [simState]);

  const [bleLogs, setBleLogs] = useState<BleFrameLogEntry[]>(() => {
    const initialFramed = encodeBleFrame(
      new Uint8Array([0x08, 0x02, 0x12, 0x04, 0x56, 0x43, 0x53, 0x45])
    );
    return [
      {
        id: 'init-1',
        timestamp: '18:41:52',
        command: `GATT_SESSION_READY(${vinToBleLocalName(INITIAL_VIN)})`,
        serviceUuid: TESLA_BLE_UUIDS.service,
        characteristicUuid: TESLA_BLE_UUIDS.writeCharacteristic,
        chunkCount: 1,
        hexPreview: toHexString(initialFramed),
      },
    ];
  });

  const [serverLogs, setServerLogs] = useState<ServerUploadLogEntry[]>([
    {
      id: 'srv-init-1',
      timestamp: '18:41:58',
      method: 'POST',
      endpoint: '/api/pair/vehicle',
      status: 200,
      summary: 'gear=P · battery=41% · 5.0kW · locked=true',
    },
  ]);

  // Subscribe to Firebase Google Auth state
  useEffect(() => {
    const unsub = subscribeAuthState((user) => {
      setFirebaseUser(user);
      const accountObj = user
        ? {
            uid: user.uid,
            email: user.email,
            displayName: user.displayName,
            photoURL: user.photoURL,
          }
        : null;
      setSimState((prev) => ({ ...prev, googleAccount: accountObj }));
      setTelemetry((prev) => ({
        ...prev,
        account: user
          ? { uid: user.uid, email: user.email, displayName: user.displayName }
          : null,
      }));
    });
    return unsub;
  }, []);

  // Live Cloud Sync for quickControlsOrder + serverBaseUrl when signed in
  useEffect(() => {
    if (!firebaseUser?.uid) return;
    const unsub = subscribeUserPreferences(firebaseUser.uid, (prefs) => {
      if (!prefs) return;
      if (prefs.quickControlsOrder && prefs.quickControlsOrder.length >= 5) {
        const sanitized = sanitizeQuickControlsOrder(prefs.quickControlsOrder);
        setSimState((prev) => ({ ...prev, quickControlsOrder: sanitized }));
        try {
          localStorage.setItem(STORAGE_QUICK_ORDER_KEY, JSON.stringify(sanitized));
        } catch {
          // Ignore storage quota errors
        }
      }
      if (prefs.serverBaseUrl) {
        const normalized = normalizeServerBaseUrl(prefs.serverBaseUrl);
        setSimState((prev) => ({ ...prev, serverBaseUrl: normalized }));
        try {
          localStorage.setItem(STORAGE_SERVER_URL_KEY, normalized);
        } catch {
          // Ignore storage quota errors
        }
      }
    });
    return unsub;
  }, [firebaseUser?.uid]);

  useEffect(() => {
    const id = setInterval(() => setNowMs(Date.now()), 5000);
    return () => clearInterval(id);
  }, []);

  useEffect(() => {
    return () => {
      if (confirmTimerRef.current) clearTimeout(confirmTimerRef.current);
      if (clearConfirmRef.current) clearTimeout(clearConfirmRef.current);
      if (cloudSaveTimerRef.current) clearTimeout(cloudSaveTimerRef.current);
    };
  }, []);

  const t = STRINGS[locale];

  const scheduleCloudPrefsSync = (nextOrder: QuickControlId[], nextUrl: string, pairCode: string | null) => {
    if (!firebaseUser) return;
    if (cloudSaveTimerRef.current) clearTimeout(cloudSaveTimerRef.current);
    cloudSaveTimerRef.current = setTimeout(() => {
      saveUserPreferencesToCloud(firebaseUser, {
        quickControlsOrder: nextOrder,
        serverBaseUrl: nextUrl,
        pairedCode: pairCode,
      }).catch(() => {
        // Structured error already logged by handleFirestoreError
      });
    }, 800);
  };

  const triggerConfirmation = (label: string) => {
    if (confirmTimerRef.current) clearTimeout(confirmTimerRef.current);
    if (clearConfirmRef.current) clearTimeout(clearConfirmRef.current);
    setConfirmation({ label, phase: 'confirming' });
    confirmTimerRef.current = setTimeout(() => {
      setConfirmation({ label, phase: 'confirmed' });
      clearConfirmRef.current = setTimeout(() => setConfirmation(null), 2600);
    }, 550);
  };

  const appendServerLog = (
    endpoint: '/api/pair/join' | '/api/pair/vehicle',
    status: number,
    summary: string
  ) => {
    const now = new Date().toTimeString().slice(0, 8);
    setServerLogs((prev) => [
      {
        id: `${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        timestamp: now,
        method: 'POST',
        endpoint,
        status,
        summary,
      },
      ...prev.slice(0, 14),
    ]);
  };

  const maybeUploadTelemetry = (nextTelemetry: VehicleTelemetryPayload, force = false) => {
    if (simStateRef.current.pairStatus !== 'connected') return;
    if (!force && !simStateRef.current.uploadEnabled) return;
    const now = Date.now();
    setSimState((prev) => ({ ...prev, lastUploadAt: now }));
    appendServerLog(
      '/api/pair/vehicle',
      200,
      `gear=${nextTelemetry.gear} · battery=${nextTelemetry.battery ?? 'null'}% · inside=${
        nextTelemetry.insideTemp ?? 'null'
      }°C`
    );
  };

  const appendBleFrameLog = (command: string, rawPayloadBytes: number[]) => {
    const framed = encodeBleFrame(new Uint8Array(rawPayloadBytes));
    const chunks = fragmentForMtu(framed, 247);
    const now = new Date().toTimeString().slice(0, 8);
    setBleLogs((prev) => [
      {
        id: `${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        timestamp: now,
        command,
        serviceUuid: TESLA_BLE_UUIDS.service,
        characteristicUuid: TESLA_BLE_UUIDS.writeCharacteristic,
        chunkCount: chunks.length,
        hexPreview: toHexString(framed),
      },
      ...prev.slice(0, 19),
    ]);
    triggerConfirmation(command);
  };

  const updateTelemetryAndUpload = (
    updater: (prev: VehicleTelemetryPayload) => VehicleTelemetryPayload
  ) => {
    setTelemetry((prev) => {
      const next = { ...updater(prev), updatedAt: Date.now() };
      maybeUploadTelemetry(next);
      return next;
    });
  };

  const handleUpdateSimState = (patch: Partial<SimulatorState>) => {
    setSimState((prev) => ({ ...prev, ...patch }));
    if (typeof patch.vin === 'string') {
      setTelemetry((prev) => ({ ...prev, vin: patch.vin || null }));
    }
  };

  const handleReorderQuickControls = (nextOrder: QuickControlId[]) => {
    const clean = sanitizeQuickControlsOrder(nextOrder);
    setSimState((prev) => ({ ...prev, quickControlsOrder: clean }));
    try {
      localStorage.setItem(STORAGE_QUICK_ORDER_KEY, JSON.stringify(clean));
    } catch {
      // Ignore storage quota errors
    }
    scheduleCloudPrefsSync(clean, simStateRef.current.serverBaseUrl, simStateRef.current.pairCode);
  };

  const handleSaveServerBaseUrl = (rawUrl: string) => {
    const normalized = normalizeServerBaseUrl(rawUrl);
    setSimState((prev) => ({ ...prev, serverBaseUrl: normalized }));
    try {
      localStorage.setItem(STORAGE_SERVER_URL_KEY, normalized);
    } catch {
      // Ignore storage quota errors
    }
    scheduleCloudPrefsSync(
      simStateRef.current.quickControlsOrder,
      normalized,
      simStateRef.current.pairCode
    );
  };

  const handleSignInGoogle = async () => {
    setAuthBusy(true);
    try {
      const user = await signInWithGoogleAccount();
      await saveUserPreferencesToCloud(user, {
        quickControlsOrder: simStateRef.current.quickControlsOrder,
        serverBaseUrl: simStateRef.current.serverBaseUrl,
        pairedCode: simStateRef.current.pairCode,
      });
      if (simStateRef.current.pairStatus === 'connected') {
        appendServerLog(
          '/api/pair/join',
          200,
          `Google synced bidirectionally (${user.email ?? user.uid})`
        );
      }
    } catch {
      // Popup closed or blocked
    } finally {
      setAuthBusy(false);
    }
  };

  const handleSignOutGoogle = async () => {
    try {
      await signOutGoogleAccount();
    } catch {
      // Ignore signout error
    }
  };

  const handleSetGear = (gear: VehicleGear) => {
    setSimState((prev) => ({ ...prev, gear }));
    appendBleFrameLog(`DriveState.shiftState(${gear})`, [0x32, 0x04, 0x10, gear.charCodeAt(0)]);
    updateTelemetryAndUpload((prev) => ({ ...prev, gear }));
  };

  const handleSetLighting = (
    patch: Partial<{
      headlightsOn: boolean;
      fogLightsOn: boolean;
      taillightsOn: boolean;
      brakePressed: boolean;
      hazardsOn: boolean;
    }>
  ) => {
    setSimState((prev) => {
      const next = { ...prev, ...patch };
      updateTelemetryAndUpload((tPrev) => ({
        ...tPrev,
        lighting: {
          headlights: next.headlightsOn,
          fogLights: next.fogLightsOn,
          taillights: next.taillightsOn,
          brakeLights: next.brakePressed,
          hazards: next.hazardsOn,
        },
      }));
      return next;
    });
  };

  const handleSetWindowPosition = (pct: number) => {
    const clamped = Math.min(100, Math.max(0, Math.round(pct)));
    setSimState((prev) => ({
      ...prev,
      windowPositionPct: clamped,
      windowsVented: clamped > 0,
    }));
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      windowsOpen: clamped > 0,
      windowPositionPct: clamped,
    }));
  };

  const handleSetSteeringAngle = (deg: number) => {
    const clamped = Math.min(450, Math.max(-450, Math.round(deg)));
    setSimState((prev) => ({ ...prev, steeringAngleDeg: clamped }));
    updateTelemetryAndUpload((prev) => ({ ...prev, steeringAngleDeg: clamped }));
  };

  const handleToggleMirrors = () => {
    const next = !simState.mirrorsFolded;
    setSimState((prev) => ({ ...prev, mirrorsFolded: next }));
    appendBleFrameLog(
      `CarServer.VehicleControlFoldMirrors(${next ? 'FOLD' : 'UNFOLD'})`,
      [0x32, 0x03, 0x60, 0x02, 0x08, next ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, mirrorsFolded: next }));
  };

  const handleToggleFogLights = () => {
    const next = !simState.fogLightsOn;
    handleSetLighting({ fogLightsOn: next });
    appendBleFrameLog(
      `CarServer.ExteriorLighting.fogLights(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x54, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleStartScan = () => {
    setBleScanning(true);
    const targetName = isValidVin(simState.vin)
      ? vinToBleLocalName(simState.vin)
      : 'S8a4f2c19d0e17b3aC';
    setDiscoveredDevices([
      {
        localName: targetName,
        address: 'E4:C8:19:4A:2B:91',
        rssi: -52,
      },
    ]);
  };

  const handleConnectDevice = (localName: string) => {
    setBleScanning(false);
    setBleConnected(true);
    appendBleFrameLog(
      `GATT_CONNECT(${localName})`,
      [0x08, 0x02, 0x12, 0x04, 0x56, 0x43, 0x53, 0x45]
    );
  };

  const handleDisconnectDevice = () => {
    setBleConnected(false);
    setBleScanning(false);
  };

  const handleStartEnroll = () => {
    setEnrollmentStep('tap_card');
    setEnrolledFingerprint('EC-P256 · StrongBox · 04:a9:3e:..:7f');
    appendBleFrameLog(
      'WhitelistOperation.addPublicKeyToWhitelist',
      [0x32, 0x02, 0x82, 0x01, 0x41, 0x04, 0xa9, 0x3e, 0x18, 0xd4, 0x7f, 0x91, 0x22, 0x0c]
    );
  };

  const handleConfirmCardTap = () => {
    setEnrollmentStep('enrolled');
    appendBleFrameLog('FromVCSEC.whitelistOperationStatus(COMPLETE)', [0x10, 0x01, 0x18, 0x00]);
  };

  const handleLock = () => {
    appendBleFrameLog('RKEAction_E.RKE_ACTION_LOCK', [0x32, 0x02, 0x52, 0x02, 0x10, 0x01]);
    setSimState((prev) => ({ ...prev, mirrorsFolded: true }));
    updateTelemetryAndUpload((prev) => ({ ...prev, locked: true, mirrorsFolded: true }));
  };

  const handleExecuteBiometricCommand = (cmd: 'unlock' | 'trunk' | 'frunk') => {
    if (cmd === 'unlock') {
      appendBleFrameLog('RKEAction_E.RKE_ACTION_UNLOCK', [0x32, 0x02, 0x52, 0x02, 0x10, 0x00]);
      setSimState((prev) => ({ ...prev, mirrorsFolded: false }));
      updateTelemetryAndUpload((prev) => ({ ...prev, locked: false, mirrorsFolded: false }));
    } else if (cmd === 'trunk') {
      appendBleFrameLog('ClosureMoveRequest.rearTrunk(MOVE)', [0x32, 0x02, 0x52, 0x04, 0x22, 0x02, 0x28, 0x01]);
      updateTelemetryAndUpload((prev) => ({ ...prev, trunkOpen: !prev.trunkOpen }));
    } else {
      appendBleFrameLog('ClosureMoveRequest.frontTrunk(OPEN)', [0x32, 0x02, 0x52, 0x04, 0x22, 0x02, 0x30, 0x03]);
      updateTelemetryAndUpload((prev) => ({ ...prev, frunkOpen: !prev.frunkOpen }));
    }
  };

  const handleToggleClimate = () => {
    const nextOn = !simState.climateOn;
    setSimState((prev) => ({ ...prev, climateOn: nextOn }));
    appendBleFrameLog(
      `CarServer.HvacAutoAction(power=${nextOn})`,
      [0x32, 0x03, 0x5a, 0x04, 0x08, nextOn ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, climateOn: nextOn }));
  };

  const handleCommitTargetTemp = (tempC: number) => {
    setSimState((prev) => ({ ...prev, targetTempC: tempC, climateOn: true }));
    const byteTemp = Math.round(tempC * 2);
    appendBleFrameLog(
      `CarServer.HvacTemperatureAdjustmentAction(${tempC.toFixed(1)}°C)`,
      [0x32, 0x03, 0x62, 0x04, 0x0d, byteTemp, 0x15, byteTemp]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, targetTemp: tempC, climateOn: true }));
  };

  const handleCycleSeatHeater = (seat: SeatPosition) => {
    setSimState((prev) => {
      const nextLevel = (prev.seatHeaters[seat] + 1) % 4;
      appendBleFrameLog(
        `CarServer.HvacSeatHeaterActions(${seat.toUpperCase()}=${nextLevel})`,
        [0x32, 0x03, 0x6a, 0x03, 0x08, nextLevel]
      );
      return {
        ...prev,
        seatHeaters: { ...prev.seatHeaters, [seat]: nextLevel },
      };
    });
  };

  const handleToggleSteeringWheel = () => {
    const next = !simState.steeringWheelHeat;
    setSimState((prev) => ({ ...prev, steeringWheelHeat: next }));
    appendBleFrameLog(
      `CarServer.HvacSteeringWheelHeaterAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x72, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleToggleDefrost = () => {
    const next = !simState.defrostOn;
    setSimState((prev) => ({ ...prev, defrostOn: next, climateOn: next || prev.climateOn }));
    appendBleFrameLog(
      `CarServer.HvacSetPreconditioningMaxAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x7a, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleToggleBioweapon = () => {
    const next = !simState.bioweaponOn;
    setSimState((prev) => ({ ...prev, bioweaponOn: next }));
    appendBleFrameLog(
      `CarServer.HvacBioweaponModeAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x82, 0x01, next ? 0x01 : 0x00]
    );
  };

  const handleSetKeeperMode = (mode: ClimateKeeperMode) => {
    setSimState((prev) => ({ ...prev, climateKeeper: mode, climateOn: mode !== 'off' }));
    appendBleFrameLog(
      `CarServer.HvacClimateKeeperAction(${mode.toUpperCase()})`,
      [0x32, 0x03, 0x8a, 0x01, mode === 'off' ? 0x00 : 0x01]
    );
  };

  const handleSetCabinOverheat = (mode: CabinOverheatMode) => {
    setSimState((prev) => ({ ...prev, cabinOverheat: mode }));
    const modeByte = mode === 'off' ? 0x00 : mode === 'no_ac' ? 0x01 : 0x02;
    appendBleFrameLog(
      `CarServer.SetCabinOverheatProtectionAction(${mode.toUpperCase()})`,
      [0x32, 0x03, 0x92, 0x01, modeByte]
    );
  };

  const handleToggleLowBattery = () => {
    const currentlyLow = isLowBatteryWarning(telemetry.battery);
    const nextBattery = currentlyLow ? 41 : 16;
    const nextRange = currentlyLow ? 149 : 58;
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      battery: nextBattery,
      rangeKm: nextRange,
      charging: currentlyLow
        ? { ...prev.charging, state: 'Charging', powerKw: 5.0, currentA: simState.chargeAmps }
        : { ...prev.charging, state: 'Disconnected', powerKw: 0, currentA: 0 },
    }));
  };

  const handleUpdateUserLocation = (point: LatLngPoint) => {
    setSimState((prev) => ({ ...prev, userLocation: point }));
  };

  const handleStartCharging = () => {
    appendBleFrameLog('CarServer.ChargingStartStopAction(START)', [0x32, 0x03, 0x32, 0x02, 0x12, 0x00]);
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      charging: {
        ...prev.charging,
        state: 'Charging',
        powerKw: Math.round(((simState.chargeAmps * 232) / 1000) * 10) / 10,
        currentA: simState.chargeAmps,
        voltage: 232,
      },
    }));
  };

  const handleStopCharging = () => {
    appendBleFrameLog('CarServer.ChargingStartStopAction(STOP)', [0x32, 0x03, 0x32, 0x02, 0x1a, 0x00]);
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      charging: {
        ...prev.charging,
        state: 'Stopped',
        powerKw: 0,
        currentA: 0,
      },
    }));
  };

  const handleToggleChargePort = () => {
    const next = !simState.chargePortOpen;
    setSimState((prev) => ({ ...prev, chargePortOpen: next }));
    appendBleFrameLog(
      `CarServer.ChargePortDoor(${next ? 'OPEN' : 'CLOSE'})`,
      [0x32, 0x03, 0x22, 0x02, 0x08, next ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, chargePortOpen: next }));
  };

  const handleToggleChargePortHeater = () => {
    const next = !simState.chargePortHeaterOn;
    setSimState((prev) => ({ ...prev, chargePortHeaterOn: next }));
    appendBleFrameLog(
      `CarServer.ChargePortHeaterAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x26, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleCommitChargeLimit = (limitPct: number) => {
    setSimState((prev) => ({ ...prev, chargeLimitPct: limitPct }));
    appendBleFrameLog(
      `CarServer.ChargingSetLimitAction(${limitPct}%)`,
      [0x32, 0x03, 0x2a, 0x02, 0x08, limitPct]
    );
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      charging: { ...prev.charging, limit: limitPct },
    }));
  };

  const handleCommitChargeAmps = (amps: number) => {
    setSimState((prev) => ({ ...prev, chargeAmps: amps }));
    appendBleFrameLog(
      `CarServer.SetChargingAmpsAction(${amps}A)`,
      [0x32, 0x03, 0x3a, 0x02, 0x08, amps]
    );
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      charging: {
        ...prev.charging,
        currentA: prev.charging.state === 'Charging' ? amps : 0,
        powerKw:
          prev.charging.state === 'Charging'
            ? Math.round(((amps * 232) / 1000) * 10) / 10
            : 0,
      },
    }));
  };

  const handleUpdateSchedule = (enabled: boolean, time: string) => {
    setSimState((prev) => ({
      ...prev,
      scheduledChargeEnabled: enabled,
      scheduledChargeTime: time,
    }));
    appendBleFrameLog(
      `CarServer.ScheduledChargingAction(enabled=${enabled}, at=${time})`,
      [0x32, 0x03, 0x42, 0x03, 0x08, enabled ? 0x01 : 0x00]
    );
  };

  const handleToggleWindows = () => {
    const nextOpen = simState.windowPositionPct === 0;
    const nextPct = nextOpen ? 30 : 0;
    setSimState((prev) => ({
      ...prev,
      windowsVented: nextOpen,
      windowPositionPct: nextPct,
    }));
    appendBleFrameLog(
      `CarServer.VehicleControlWindowAction(${nextOpen ? 'VENT_30%' : 'CLOSE_0%'})`,
      [0x32, 0x03, 0x4a, 0x02, 0x08, nextOpen ? 0x01 : 0x02]
    );
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      windowsOpen: nextOpen,
      windowPositionPct: nextPct,
    }));
  };

  const handleToggleHazards = () => {
    const next = !simState.hazardsOn;
    handleSetLighting({ hazardsOn: next });
    appendBleFrameLog(
      `CarServer.VehicleControlFlashLightsAction(hazards=${next})`,
      [0x32, 0x03, 0x52, 0x02, 0x10, next ? 0x01 : 0x00]
    );
  };

  const handleFlashLights = () => {
    setSimState((prev) => ({ ...prev, lightsFlashing: true }));
    appendBleFrameLog('CarServer.VehicleControlFlashLightsAction()', [0x32, 0x03, 0x52, 0x02, 0x08, 0x01]);
    setTimeout(() => {
      setSimState((prev) => ({ ...prev, lightsFlashing: false }));
    }, 1200);
  };

  const handleWakeVehicle = () => {
    appendBleFrameLog('RKEAction_E.RKE_ACTION_WAKE_VEHICLE', [0x32, 0x02, 0x52, 0x02, 0x10, 0x1e]);
    updateTelemetryAndUpload((prev) => ({ ...prev, asleep: false }));
  };

  const handleHonkHorn = () => {
    appendBleFrameLog('CarServer.VehicleControlHonkHornAction()', [0x32, 0x03, 0x56, 0x02, 0x08, 0x01]);
  };

  const handleToggleSentry = () => {
    const next = !simState.sentryOn;
    setSimState((prev) => ({ ...prev, sentryOn: next }));
    appendBleFrameLog(
      `CarServer.VehicleControlSetSentryModeAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x58, 0x02, 0x08, next ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, sentry: next }));
  };

  const handleRefreshTelemetry = () => {
    appendBleFrameLog(
      'CarServer.GetVehicleData(charge+climate+closures+drive)',
      [0x32, 0x03, 0x12, 0x04, 0x0a, 0x02, 0x08, 0x01]
    );
    updateTelemetryAndUpload((prev) => {
      const nextBattery =
        prev.charging.state === 'Charging'
          ? Math.min(simState.chargeLimitPct, (prev.battery ?? 41) + 1)
          : prev.battery ?? 41;
      return {
        ...prev,
        battery: nextBattery,
        rangeKm: Math.round(nextBattery * 3.64),
      };
    });
  };

  const handlePairSuccess = (code: string, key: string) => {
    const token = `tm_tok_${key.slice(0, 12)}`;
    setSimState((prev) => ({
      ...prev,
      pairStatus: 'connected',
      pairCode: code,
      pairToken: token,
      lastUploadAt: Date.now(),
    }));
    const acctNote = simStateRef.current.googleAccount?.email
      ? ` · Google=${simStateRef.current.googleAccount.email}`
      : '';
    appendServerLog(
      '/api/pair/join',
      200,
      `code=${code}${acctNote} · bidirectional sync active`
    );
    appendServerLog(
      '/api/pair/vehicle',
      200,
      `initial sync gear=${telemetry.gear} · battery=${telemetry.battery ?? 0}%`
    );
    scheduleCloudPrefsSync(
      simStateRef.current.quickControlsOrder,
      simStateRef.current.serverBaseUrl,
      code
    );
  };

  const handleSendNow = () => {
    maybeUploadTelemetry(telemetry, true);
  };

  const handleDisconnectPair = () => {
    setSimState((prev) => ({
      ...prev,
      pairStatus: 'disconnected',
      pairCode: null,
      pairToken: null,
      lastUploadAt: null,
    }));
  };

  const handleSimulateExpired = () => {
    setSimState((prev) => ({ ...prev, pairStatus: 'expired' }));
    appendServerLog('/api/pair/vehicle', 401, 'token rejected — uploader halted until QR re-scan');
  };

  const handleWipeReset = () => {
    setBleConnected(false);
    setBleScanning(false);
    setDiscoveredDevices([]);
    setEnrollmentStep('idle');
    setEnrolledFingerprint(null);
    setBleLogs([]);
    setServerLogs([]);
    try {
      localStorage.removeItem(STORAGE_QUICK_ORDER_KEY);
      localStorage.removeItem(STORAGE_SERVER_URL_KEY);
    } catch {
      // Ignore storage error
    }
    setSimState({
      ...createInitialState(),
      quickControlsOrder: [...DEFAULT_QUICK_CONTROLS_ORDER],
      serverBaseUrl: TESLAMEDIA_BASE_URL,
      pairStatus: 'disconnected',
      pairCode: null,
      pairToken: null,
      lastUploadAt: null,
      vin: '',
    });
  };

  return (
    <div className="min-h-screen bg-[#09090B] text-zinc-100 flex flex-col">
      {/* Strict 3-Zone Top Bar Contract */}
      <header className="border-b border-zinc-800/90 bg-[#09090B]">
        <div className="mx-auto max-w-7xl px-4 sm:px-6 py-3.5 flex items-center justify-between gap-3 sm:gap-8">
          <a
            href="/"
            className="inline-flex items-center gap-2.5 text-base sm:text-lg font-bold tracking-tight whitespace-nowrap shrink-0"
          >
            <TeslaMediaLogo className="w-8 h-8" />
            <S3xyDriveWordmark className="text-base sm:text-lg font-extrabold tracking-tight" />
          </a>

          <nav
            aria-label="Primary sections"
            className="hidden md:flex items-center gap-6 text-sm font-medium text-zinc-400"
          >
            <button
              type="button"
              onClick={() => setWorkspaceMode('simulator')}
              className={`whitespace-nowrap shrink-0 transition-colors hover:text-zinc-100 ${
                workspaceMode === 'simulator'
                  ? 'text-zinc-100 underline underline-offset-8 decoration-red-600'
                  : ''
              }`}
            >
              {t.navSimulator}
            </button>
            <button
              type="button"
              onClick={() => setWorkspaceMode('code')}
              className={`whitespace-nowrap shrink-0 transition-colors hover:text-zinc-100 ${
                workspaceMode === 'code'
                  ? 'text-zinc-100 underline underline-offset-8 decoration-red-600'
                  : ''
              }`}
            >
              {t.navExplorer}
            </button>
            <button
              type="button"
              onClick={() => setWorkspaceMode('protocol')}
              className={`whitespace-nowrap shrink-0 transition-colors hover:text-zinc-100 ${
                workspaceMode === 'protocol'
                  ? 'text-zinc-100 underline underline-offset-8 decoration-red-600'
                  : ''
              }`}
            >
              {t.navProtocol}
            </button>
          </nav>

          <div className="shrink-0">
            <a
              href="/api/android-project.zip"
              download="S3XY-Drive-Android.zip"
              aria-label={t.downloadZip}
              className="inline-flex items-center gap-2 rounded-lg bg-red-600 px-3 sm:px-4 py-2 text-xs font-semibold text-white hover:bg-red-700 transition-colors whitespace-nowrap shrink-0"
            >
              <Download className="w-3.5 h-3.5" />
              <span className="hidden sm:inline">{t.downloadZip}</span>
              <span className="sm:hidden">ZIP</span>
            </a>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="mx-auto w-full max-w-7xl flex-1 px-4 sm:px-6 py-6 sm:py-8 space-y-8">
        {/* Hero & Workspace Toolbar */}
        <section className="flex flex-col lg:flex-row lg:items-end justify-between gap-6 pb-6 border-b border-zinc-800/80">
          <div className="max-w-2xl space-y-2.5">
            <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-zinc-100 text-balance">
              {t.heroTitle}
            </h1>
            <p className="text-sm sm:text-base text-zinc-400 leading-relaxed">{t.heroSubtitle}</p>
            <div className="flex flex-wrap items-center gap-2 text-xs text-zinc-500 pt-1">
              <span>Kotlin</span>
              <span aria-hidden="true">·</span>
              <span>Jetpack Compose Material 3</span>
              <span aria-hidden="true">·</span>
              <span>BLE + Cloud Sync</span>
              <span aria-hidden="true">·</span>
              <span>Georgian (ka) + English</span>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            {/* Mobile view switcher on small screens */}
            <div className="flex flex-wrap md:hidden items-center gap-1 rounded-lg bg-[#111114] border border-zinc-800 p-1 w-full">
              {(
                [
                  { id: 'simulator', label: t.navSimulator },
                  { id: 'code', label: t.navExplorer },
                  { id: 'protocol', label: t.navProtocol },
                ] as const
              ).map((m) => (
                <button
                  key={m.id}
                  type="button"
                  onClick={() => setWorkspaceMode(m.id)}
                  className={`flex-1 min-h-[36px] px-2.5 py-1.5 rounded-md text-xs font-medium whitespace-nowrap ${
                    workspaceMode === m.id ? 'bg-red-600 text-white' : 'text-zinc-400'
                  }`}
                >
                  {m.label}
                </button>
              ))}
            </div>

            {/* Simulator Hardware / Flow Test Controls */}
            {workspaceMode === 'simulator' && (
              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={handleToggleLowBattery}
                  className={`rounded-lg border px-3 py-2 text-xs font-semibold transition-colors whitespace-nowrap ${
                    isLowBatteryWarning(telemetry.battery)
                      ? 'border-red-500 bg-red-600/25 text-red-200'
                      : 'border-zinc-800 bg-[#111114] text-zinc-300 hover:border-red-500/70'
                  }`}
                >
                  {isLowBatteryWarning(telemetry.battery) ? t.simNormalBattery : t.simLowBattery}
                </button>
                <button
                  type="button"
                  onClick={() => setShowOnboarding((v) => !v)}
                  className={`rounded-lg border px-3 py-2 text-xs font-medium transition-colors whitespace-nowrap ${
                    showOnboarding
                      ? 'border-red-500 bg-red-950/40 text-red-200'
                      : 'border-zinc-800 bg-[#111114] text-zinc-300 hover:border-zinc-600'
                  }`}
                >
                  {t.simOnboarding}
                </button>
                <button
                  type="button"
                  onClick={() => setBluetoothEnabled((b) => !b)}
                  className="rounded-lg border border-zinc-800 bg-[#111114] px-3 py-2 text-xs font-medium text-zinc-300 hover:border-zinc-600 transition-colors whitespace-nowrap"
                >
                  {bluetoothEnabled ? t.simBtOff : t.simBtOn}
                </button>
                <button
                  type="button"
                  onClick={() => setPermissionsGranted((p) => !p)}
                  className="rounded-lg border border-zinc-800 bg-[#111114] px-3 py-2 text-xs font-medium text-zinc-300 hover:border-zinc-600 transition-colors whitespace-nowrap"
                >
                  {permissionsGranted ? t.simPermDenied : t.simPermGrant}
                </button>
              </div>
            )}

            {/* Georgian / English Switcher */}
            <div
              role="group"
              aria-label="Language switch"
              className="flex items-center gap-1 rounded-lg border border-zinc-800 bg-[#111114] p-1"
            >
              <button
                type="button"
                onClick={() => setLocale('ka')}
                className={`px-3 py-1.5 text-xs font-semibold rounded-md transition-colors whitespace-nowrap ${
                  locale === 'ka' ? 'bg-red-600 text-white' : 'text-zinc-400 hover:text-zinc-100'
                }`}
              >
                ქარ (KA)
              </button>
              <button
                type="button"
                onClick={() => setLocale('en')}
                className={`px-3 py-1.5 text-xs font-semibold rounded-md transition-colors whitespace-nowrap ${
                  locale === 'en' ? 'bg-red-600 text-white' : 'text-zinc-400 hover:text-zinc-100'
                }`}
              >
                ENG (EN)
              </button>
            </div>
          </div>
        </section>

        {/* Active Workspace Mode */}
        {workspaceMode === 'simulator' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
            <div className="lg:col-span-5">
              <AndroidPhoneSimulator
                locale={locale}
                activeScreen={activeScreen}
                onSelectScreen={setActiveScreen}
                simState={simState}
                onUpdateState={handleUpdateSimState}
                bluetoothEnabled={bluetoothEnabled}
                permissionsGranted={permissionsGranted}
                showOnboarding={showOnboarding}
                onCloseOnboarding={() => setShowOnboarding(false)}
                onToggleBluetooth={setBluetoothEnabled}
                onGrantPermissions={() => setPermissionsGranted(true)}
                bleConnected={bleConnected}
                bleScanning={bleScanning}
                discoveredDevices={discoveredDevices}
                enrollmentStep={enrollmentStep}
                telemetry={telemetry}
                nowMs={nowMs}
                confirmation={confirmation}
                onRefreshTelemetry={handleRefreshTelemetry}
                onStartScan={handleStartScan}
                onConnectDevice={handleConnectDevice}
                onDisconnectDevice={handleDisconnectDevice}
                onStartEnroll={handleStartEnroll}
                onConfirmCardTap={handleConfirmCardTap}
                onLock={handleLock}
                onExecuteBiometricCommand={handleExecuteBiometricCommand}
                onToggleClimate={handleToggleClimate}
                onCommitTargetTemp={handleCommitTargetTemp}
                onCycleSeatHeater={handleCycleSeatHeater}
                onToggleSteeringWheel={handleToggleSteeringWheel}
                onToggleDefrost={handleToggleDefrost}
                onToggleBioweapon={handleToggleBioweapon}
                onSetKeeperMode={handleSetKeeperMode}
                onSetCabinOverheat={handleSetCabinOverheat}
                onStartCharging={handleStartCharging}
                onStopCharging={handleStopCharging}
                onToggleChargePort={handleToggleChargePort}
                onToggleChargePortHeater={handleToggleChargePortHeater}
                onCommitChargeLimit={handleCommitChargeLimit}
                onCommitChargeAmps={handleCommitChargeAmps}
                onUpdateSchedule={handleUpdateSchedule}
                onToggleWindows={handleToggleWindows}
                onToggleHazards={handleToggleHazards}
                onFlashLights={handleFlashLights}
                onToggleFogLights={handleToggleFogLights}
                onToggleMirrors={handleToggleMirrors}
                onReorderQuickControls={handleReorderQuickControls}
                onSaveServerBaseUrl={handleSaveServerBaseUrl}
                onSignInGoogle={handleSignInGoogle}
                onSignOutGoogle={handleSignOutGoogle}
                authBusy={authBusy}
                onWakeVehicle={handleWakeVehicle}
                onHonkHorn={handleHonkHorn}
                onToggleSentry={handleToggleSentry}
                onToggleSleep={() =>
                  updateTelemetryAndUpload((prev) => ({ ...prev, asleep: !prev.asleep }))
                }
                onUpdateUserLocation={handleUpdateUserLocation}
                onPairSuccess={handlePairSuccess}
                onSendNow={handleSendNow}
                onDisconnectPair={handleDisconnectPair}
                onSimulateExpired={handleSimulateExpired}
                onWipeReset={handleWipeReset}
              />
            </div>

            <div className="lg:col-span-7 space-y-6">
              {/* Live Vehicle Telemetry Simulator Workbench (Lighting, Gear, Mechanical Animations) */}
              <section
                data-testid="telemetry-animation-workbench"
                className="rounded-2xl border border-zinc-800 bg-[#111114] p-5 space-y-4"
              >
                <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-zinc-800/80">
                  <div>
                    <h2 className="text-sm font-bold text-zinc-100">
                      {locale === 'ka'
                        ? 'ცოცხალი ტელემეტრიის ანიმაციების სიმულაცია'
                        : 'Live Vehicle Telemetry Animation Controls'}
                    </h2>
                    <p className="text-xs text-zinc-400">
                      {locale === 'ka'
                        ? 'გამოსცადეთ ფარები, სტოპები, გადაცემა (P/R/N/D), შუშები, სარკეები, საჭე და კაპოტი/საბარგული'
                        : 'Drive live headlight, fog, taillight, brake, gear (P/R/N/D), window %, mirror fold & steering animations'}
                    </p>
                  </div>
                  {/* Gear Shift Selector */}
                  <div
                    role="group"
                    aria-label="Vehicle Gear"
                    className="flex items-center gap-1 rounded-xl border border-zinc-800 bg-[#09090B] p-1"
                  >
                    {(['P', 'R', 'N', 'D'] as VehicleGear[]).map((g) => (
                      <button
                        key={g}
                        type="button"
                        onClick={() => handleSetGear(g)}
                        className={`h-7 w-8 rounded-lg text-xs font-mono font-bold transition-colors ${
                          simState.gear === g
                            ? g === 'D' || g === 'R'
                              ? 'bg-cyan-500 text-zinc-950'
                              : 'bg-red-600 text-white'
                            : 'text-zinc-400 hover:text-zinc-100'
                        }`}
                      >
                        {g}
                      </button>
                    ))}
                  </div>
                </div>

                {/* Lighting Telemetry Toggles */}
                <div className="flex flex-wrap gap-2">
                  {[
                    {
                      id: 'headlights',
                      label: locale === 'ka' ? 'წინა ფარები' : 'Headlights',
                      active: simState.headlightsOn,
                      onClick: () => handleSetLighting({ headlightsOn: !simState.headlightsOn }),
                      tone: 'cyan',
                    },
                    {
                      id: 'fog',
                      label: locale === 'ka' ? 'ნისლის ფარები' : 'Fog Lights',
                      active: simState.fogLightsOn,
                      onClick: () => handleSetLighting({ fogLightsOn: !simState.fogLightsOn }),
                      tone: 'amber',
                    },
                    {
                      id: 'taillights',
                      label: locale === 'ka' ? 'უკანა გაბარიტები' : 'Taillights',
                      active: simState.taillightsOn,
                      onClick: () => handleSetLighting({ taillightsOn: !simState.taillightsOn }),
                      tone: 'red',
                    },
                    {
                      id: 'brake',
                      label: locale === 'ka' ? 'სამუხრუჭე (Brake)' : 'Brake Lights',
                      active: simState.brakePressed,
                      onClick: () => handleSetLighting({ brakePressed: !simState.brakePressed }),
                      tone: 'red',
                    },
                    {
                      id: 'hazards',
                      label: locale === 'ka' ? 'ავარიული' : 'Hazards',
                      active: simState.hazardsOn,
                      onClick: handleToggleHazards,
                      tone: 'amber',
                    },
                    {
                      id: 'mirrors',
                      label: locale === 'ka' ? 'სარკეების დაკეცვა' : 'Fold Mirrors',
                      active: simState.mirrorsFolded,
                      onClick: handleToggleMirrors,
                      tone: 'amber',
                    },
                    {
                      id: 'frunk_sim',
                      label: locale === 'ka' ? 'კაპოტი (Frunk)' : 'Frunk',
                      active: Boolean(telemetry.frunkOpen),
                      onClick: () => handleExecuteBiometricCommand('frunk'),
                      tone: 'red',
                    },
                    {
                      id: 'trunk_sim',
                      label: locale === 'ka' ? 'საბარგული (Trunk)' : 'Trunk',
                      active: Boolean(telemetry.trunkOpen),
                      onClick: () => handleExecuteBiometricCommand('trunk'),
                      tone: 'red',
                    },
                  ].map((btn) => (
                    <button
                      key={btn.id}
                      type="button"
                      onClick={btn.onClick}
                      className={`rounded-xl border px-3 py-1.5 text-xs font-semibold transition-all ${
                        btn.active
                          ? btn.tone === 'cyan'
                            ? 'border-cyan-400/70 bg-cyan-950/50 text-cyan-200'
                            : btn.tone === 'amber'
                            ? 'border-amber-400/70 bg-amber-950/50 text-amber-200'
                            : 'border-red-500/75 bg-red-950/50 text-red-200'
                          : 'border-zinc-800 bg-[#09090B] text-zinc-300 hover:border-zinc-600'
                      }`}
                    >
                      {btn.label}
                    </button>
                  ))}
                </div>

                {/* Mechanical Sliders: Window Position % & Steering Angle */}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-1">
                  <div className="rounded-xl border border-zinc-800/90 bg-[#09090B] p-3 space-y-1.5">
                    <div className="flex items-center justify-between text-xs">
                      <label htmlFor="sim-window-pct" className="text-zinc-400 font-medium">
                        {locale === 'ka' ? 'შუშების გაღება (%)' : 'Windows Open (%)'}
                      </label>
                      <span className="font-mono font-bold text-cyan-300 tabular-nums">
                        {simState.windowPositionPct}%
                      </span>
                    </div>
                    <input
                      id="sim-window-pct"
                      type="range"
                      min={0}
                      max={100}
                      step={5}
                      value={simState.windowPositionPct}
                      onChange={(e) => handleSetWindowPosition(Number(e.target.value))}
                      className="w-full accent-cyan-400 cursor-pointer"
                    />
                  </div>

                  <div className="rounded-xl border border-zinc-800/90 bg-[#09090B] p-3 space-y-1.5">
                    <div className="flex items-center justify-between text-xs">
                      <label htmlFor="sim-steering-deg" className="text-zinc-400 font-medium">
                        {locale === 'ka' ? 'საჭის კუთხე' : 'Steering Wheel Angle'}
                      </label>
                      <span className="font-mono font-bold text-zinc-200 tabular-nums">
                        {simState.steeringAngleDeg > 0
                          ? `+${simState.steeringAngleDeg}°`
                          : `${simState.steeringAngleDeg}°`}
                      </span>
                    </div>
                    <input
                      id="sim-steering-deg"
                      type="range"
                      min={-450}
                      max={450}
                      step={15}
                      value={simState.steeringAngleDeg}
                      onChange={(e) => handleSetSteeringAngle(Number(e.target.value))}
                      className="w-full accent-red-500 cursor-pointer"
                    />
                  </div>
                </div>
              </section>

              <ProtocolInspectorPanel
                locale={locale}
                serverBaseUrl={simState.serverBaseUrl}
                bleLogs={bleLogs}
                serverLogs={serverLogs}
                telemetryPayload={telemetry}
                pairStatus={simState.pairStatus}
                pairCode={simState.pairCode}
                pairToken={simState.pairToken}
                uploadEnabled={simState.uploadEnabled}
                passivePhoneKey={simState.passivePhoneKey}
                enrolledKeyFingerprint={enrolledFingerprint}
              />
            </div>
          </div>
        )}

        {workspaceMode === 'code' && <AndroidCodeExplorer locale={locale} />}

        {workspaceMode === 'protocol' && <ProtocolArchitectureView locale={locale} />}
      </main>
    </div>
  );
}
