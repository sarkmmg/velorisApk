import React, { useEffect, useRef, useState } from 'react';
import { Download } from 'lucide-react';
import { AppLocale, STRINGS } from './lib/i18n';
import {
  AppThemeMode,
  buildRtdbPaths,
  computePairCode,
  DEFAULT_QUICK_CONTROLS_ORDER,
  DEFAULT_TPMS_MIN_BAR,
  deriveUserKey,
  encodeBleFrame,
  fragmentForMtu,
  isAdminUserKey,
  isLowBatteryWarning,
  isValidVin,
  LatLngPoint,
  normalizeServerBaseUrl,
  parsePairingInput,
  QuickControlId,
  sanitizeQuickControlsOrder,
  TESLA_BLE_UUIDS,
  TESLAMEDIA_BASE_URL,
  TeslaModelId,
  toHexString,
  VehicleGear,
  VehicleTelemetryPayload,
  vinToBleLocalName,
} from './lib/teslaProtocol';
import {
  deleteRtdbGuestNamespace,
  fetchRtdbGlobalDefaultTheme,
  fetchRtdbTrustedDevices,
  lookupRtdbPairCode,
  registerRtdbTrustedDevice,
  removeRtdbTrustedDevice,
  RtdbRequestResult,
  syncRtdbPairIndexAndAccountCode,
  syncRtdbProfile,
  syncRtdbUserSettings,
  syncRtdbVehicleSettings,
  syncRtdbVehicleTelemetry,
  writeRtdbGlobalDefaultTheme,
} from './lib/rtdbClient';
import {
  signInWithGoogleAccount,
  signOutGoogleAccount,
  subscribeAuthState,
} from './firebase';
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
  MediaHistoryItem,
  PhoneScreen,
  RtdbSyncLogEntry,
  SeatPosition,
  SimulatorState,
  TrustedDevice,
  VehicleGarageEntry,
} from './components/simulator/types';

type WorkspaceMode = 'simulator' | 'code' | 'protocol';

const INITIAL_VIN = '5YJ3E1EA1NF000001';
const STORAGE_DEVICE_ID_KEY = 's3xy_permanent_device_id_v2';
const STORAGE_LINKED_USER_KEY = 's3xy_linked_user_key_v2';
const STORAGE_SIGNED_OUT_KEY = 's3xy_preview_signed_out_v1';
const STORAGE_QUICK_ORDER_KEY = 's3xy_quick_controls_order_v1';
const STORAGE_SERVER_URL_KEY = 's3xy_server_base_url_v1';
const STORAGE_PERSONAL_THEME_KEY = 's3xy_personal_theme_v2';
const STORAGE_VEHICLES_KEY = 's3xy_vehicles_garage_v2';

function loadOrCreateDeviceId(): string {
  try {
    const existing = localStorage.getItem(STORAGE_DEVICE_ID_KEY);
    if (existing && /^[a-z0-9_]{6,24}$/i.test(existing)) {
      return existing;
    }
    const generated = `dev_${Math.random().toString(36).slice(2, 8)}`;
    localStorage.setItem(STORAGE_DEVICE_ID_KEY, generated);
    return generated;
  } catch {
    return 'dev_local1';
  }
}

function loadLinkedUserKey(): string | null {
  try {
    const raw = localStorage.getItem(STORAGE_LINKED_USER_KEY);
    return raw && raw.trim() ? raw.trim().toLowerCase() : null;
  } catch {
    return null;
  }
}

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

function loadCachedPersonalTheme(): AppThemeMode | null {
  try {
    const raw = localStorage.getItem(STORAGE_PERSONAL_THEME_KEY);
    return raw === 's3xy' || raw === 'classic' ? raw : null;
  } catch {
    return null;
  }
}

function loadCachedVehicles(): VehicleGarageEntry[] {
  const defaultVehicle: VehicleGarageEntry = {
    vin: INITIAL_VIN,
    nickname: 'Model Y',
    modelId: 'model_y',
    paintId: 'quicksilver',
    tpmsMinBar: DEFAULT_TPMS_MIN_BAR,
  };
  try {
    const raw = localStorage.getItem(STORAGE_VEHICLES_KEY);
    if (!raw) return [defaultVehicle];
    const parsed = JSON.parse(raw) as VehicleGarageEntry[];
    if (!Array.isArray(parsed) || parsed.length === 0) return [defaultVehicle];
    return parsed.map((v) => ({
      vin: v.vin || INITIAL_VIN,
      nickname: v.nickname || 'Tesla',
      modelId: v.modelId || 'model_y',
      paintId: v.paintId || 'quicksilver',
      tpmsMinBar:
        typeof v.tpmsMinBar === 'number' && Number.isFinite(v.tpmsMinBar)
          ? v.tpmsMinBar
          : DEFAULT_TPMS_MIN_BAR,
    }));
  } catch {
    return [defaultVehicle];
  }
}

function createInitialState(): SimulatorState {
  const deviceId = loadOrCreateDeviceId();
  const linkedUserKey = loadLinkedUserKey();

  const googleAccount = null;
  const userKey = linkedUserKey || deriveUserKey(null, deviceId);

  const vehicles = loadCachedVehicles();
  const active = vehicles[0];
  const now = Date.now();

  return {
    deviceId,
    deviceLabel: 'Android Companion',
    userKey,
    linkedUserKey,
    personalTheme: loadCachedPersonalTheme(),
    globalDefaultTheme: 's3xy',
    vehicles,
    modelId: active.modelId,
    paintId: active.paintId,
    tpmsMinBar: active.tpmsMinBar,
    vin: active.vin,
    serverBaseUrl: loadCachedServerUrl(),
    quickControlsOrder: loadCachedQuickOrder(),
    googleAccount,
    trustedDevices: [
      {
        deviceId,
        label: 'Android Companion',
        trusted: true,
        lastSeen: now,
      },
    ],
    mediaHistory: [
      {
        id: 'hist-1',
        title: 'Tesla Tbilisi Coastal Drive 4K',
        url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
        playedAt: now - 120000,
      },
    ],
    passivePhoneKey: false,
    requireBiometrics: true,
    uploadEnabled: true,
    lastUploadAt: now - 5000,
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
    speedKmh: 0,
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
  };
}

const createInitialTelemetry = (vin: string, now: number): VehicleTelemetryPayload => ({
  vin,
  gear: 'P',
  speed: 0,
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
    createInitialTelemetry(simState.vin, Date.now())
  );
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [authBusy, setAuthBusy] = useState(false);

  const [bluetoothEnabled, setBluetoothEnabled] = useState(true);
  const [bleAppEnabled, setBleAppEnabled] = useState<boolean>(() => {
    try {
      return localStorage.getItem('s3xy_ble_enabled_v1') !== '0';
    } catch {
      return true;
    }
  });
  const [permissionsGranted, setPermissionsGranted] = useState(true);
  const [showOnboarding, setShowOnboarding] = useState(false);

  const [bleScanning, setBleScanning] = useState(false);
  const [bleConnected, setBleConnected] = useState<boolean>(() => {
    try {
      return localStorage.getItem('s3xy_ble_enabled_v1') !== '0';
    } catch {
      return true;
    }
  });
  const [discoveredDevices, setDiscoveredDevices] = useState<
    { localName: string; address: string; rssi: number; isVinMatch?: boolean }[]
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
  const flashLightsTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const simStateRef = useRef(simState);
  const telemetryRef = useRef(telemetry);

  useEffect(() => {
    simStateRef.current = simState;
  }, [simState]);

  useEffect(() => {
    telemetryRef.current = telemetry;
  }, [telemetry]);

  const effectiveTheme: AppThemeMode =
    simState.personalTheme ?? simState.globalDefaultTheme ?? 's3xy';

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

  const [rtdbLogs, setRtdbLogs] = useState<RtdbSyncLogEntry[]>(() => {
    const initPaths = buildRtdbPaths(simState.userKey, simState.vin, simState.deviceId);
    return [
      {
        id: 'rtdb-init-1',
        timestamp: '18:41:58',
        method: 'PUT',
        path: `/teslamedia/${initPaths.relative.vehicleTelemetry}`,
        status: 200,
        summary: 'gear=P · speed=0 · battery=41%',
      },
    ];
  });

  const appendRtdbLog = (res: RtdbRequestResult<unknown>, summary: string) => {
    const now = new Date().toTimeString().slice(0, 8);
    setRtdbLogs((prev) => [
      {
        id: `${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        timestamp: now,
        method: res.method,
        path: res.path,
        status: res.status,
        summary: res.note ? `${summary} (${res.note})` : summary,
      },
      ...prev.slice(0, 19),
    ]);
  };

  const persistVehicles = (vehicles: VehicleGarageEntry[]) => {
    try {
      localStorage.setItem(STORAGE_VEHICLES_KEY, JSON.stringify(vehicles));
    } catch {
      // Ignore storage quota errors
    }
  };

  const syncUserNamespaceBootstrap = async (
    nextUserKey: string,
    email: string | null,
    stateSnap: SimulatorState
  ) => {
    const profileRes = await syncRtdbProfile(nextUserKey, email);
    appendRtdbLog(profileRes, `userKey=${nextUserKey}`);

    const selfDevice: TrustedDevice = {
      deviceId: stateSnap.deviceId,
      label: stateSnap.deviceLabel,
      trusted: true,
      lastSeen: Date.now(),
    };
    const devRes = await registerRtdbTrustedDevice(nextUserKey, selfDevice);
    appendRtdbLog(devRes, `trusted=${selfDevice.deviceId}`);

    const devicesRes = await fetchRtdbTrustedDevices(nextUserKey);
    const remoteDevices =
      devicesRes.ok && devicesRes.data && typeof devicesRes.data === 'object'
        ? Object.values(devicesRes.data).filter(
            (d): d is TrustedDevice => Boolean(d && d.deviceId)
          )
        : [];
    const mergedMap = new Map<string, TrustedDevice>();
    for (const d of remoteDevices) mergedMap.set(d.deviceId, d);
    mergedMap.set(selfDevice.deviceId, selfDevice);

    setSimState((prev) => ({
      ...prev,
      trustedDevices: Array.from(mergedMap.values()),
    }));

    const settingsRes = await syncRtdbUserSettings(nextUserKey, {
      theme: stateSnap.personalTheme ?? stateSnap.globalDefaultTheme,
      language: locale,
      quickControlsOrder: stateSnap.quickControlsOrder,
    });
    appendRtdbLog(settingsRes, `theme=${stateSnap.personalTheme ?? stateSnap.globalDefaultTheme}`);

    const vehSettingsRes = await syncRtdbVehicleSettings(nextUserKey, stateSnap.vin, {
      model: stateSnap.modelId,
      paintColor: stateSnap.paintId,
      tpmsMinBar: stateSnap.tpmsMinBar,
    });
    appendRtdbLog(vehSettingsRes, `VIN=${stateSnap.vin} tpmsMin=${stateSnap.tpmsMinBar}bar`);

    // Sync permanent deterministic 6-digit pairCode to _pairIndex/{pairCode} and {userKey}/account/pairCode
    if (!nextUserKey.startsWith('guest_')) {
      const pairRes = await syncRtdbPairIndexAndAccountCode(nextUserKey, email);
      appendRtdbLog(pairRes.indexResult, `pairCode=${pairRes.pairCode} -> ${nextUserKey}`);

      const guestKey = `guest_${stateSnap.deviceId}`;
      const cleanupRes = await deleteRtdbGuestNamespace(guestKey);
      appendRtdbLog(cleanupRes, `cleaned ${guestKey}`);
    }
  };

  // Bootstrap global default theme + check ?pairKey= query param on mount (Guest only)
  useEffect(() => {
    let active = true;
    (async () => {
      const globalRes = await fetchRtdbGlobalDefaultTheme();
      if (active && globalRes.theme) {
        setSimState((prev) => ({ ...prev, globalDefaultTheme: globalRes.theme! }));
      }
      if (active) {
        appendRtdbLog(
          globalRes.result,
          `defaultTheme=${globalRes.theme ?? simStateRef.current.globalDefaultTheme}`
        );
      }

      // If Guest opens a permanent ?pairKey={userKey} direct link, link immediately into State A
      const snap = simStateRef.current;
      const alreadyLinked =
        Boolean(snap.googleAccount || snap.linkedUserKey) && !snap.userKey.startsWith('guest_');
      if (!alreadyLinked && typeof window !== 'undefined' && window.location.search) {
        const parsed = parsePairingInput(window.location.href);
        if (parsed?.type === 'pairKey' && active) {
          const targetKey = parsed.userKey;
          try {
            localStorage.setItem(STORAGE_LINKED_USER_KEY, targetKey);
            localStorage.removeItem(STORAGE_SIGNED_OUT_KEY);
          } catch {
            // Ignore
          }
          setSimState((prev) => ({
            ...prev,
            linkedUserKey: targetKey,
            userKey: targetKey,
          }));
          void syncUserNamespaceBootstrap(targetKey, null, {
            ...simStateRef.current,
            userKey: targetKey,
            linkedUserKey: targetKey,
          });
          try {
            const cleaned = new URL(window.location.href);
            cleaned.searchParams.delete('pairKey');
            window.history.replaceState({}, '', cleaned.toString());
          } catch {
            // Ignore history errors
          }
        }
      }
    })();

    return () => {
      active = false;
    };
  }, []);

  // Subscribe to Firebase Google Auth state -> derive permanent /teslamedia/{userKey}
  useEffect(() => {
    const unsub = subscribeAuthState((user) => {
      if (!user) {
        const snap = simStateRef.current;
        if (snap.googleAccount) {
          const fallbackKey = snap.linkedUserKey || deriveUserKey(null, snap.deviceId);
          setSimState((prev) => ({
            ...prev,
            googleAccount: null,
            userKey: fallbackKey,
          }));
          setTelemetry((prev) => ({ ...prev, account: null }));
        }
        return;
      }
      const derivedKey = deriveUserKey(user.email, simStateRef.current.deviceId);
      const accountObj = {
        uid: user.uid,
        email: user.email,
        displayName: user.displayName,
        photoURL: user.photoURL,
      };
      setSimState((prev) => ({
        ...prev,
        googleAccount: accountObj,
        userKey: derivedKey,
        linkedUserKey: null,
      }));
      setTelemetry((prev) => ({
        ...prev,
        account: { uid: user.uid, email: user.email, displayName: user.displayName },
      }));
      void syncUserNamespaceBootstrap(derivedKey, user.email, {
        ...simStateRef.current,
        userKey: derivedKey,
        googleAccount: accountObj,
      });
      void fetchRtdbGlobalDefaultTheme().then((globalRes) => {
        if (globalRes.theme) {
          setSimState((prev) => ({ ...prev, globalDefaultTheme: globalRes.theme! }));
        }
        appendRtdbLog(
          globalRes.result,
          `defaultTheme=${globalRes.theme ?? simStateRef.current.globalDefaultTheme}`
        );
      });
    });
    return unsub;
  }, []);

  useEffect(() => {
    const id = setInterval(() => setNowMs(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);

  useEffect(() => {
    return () => {
      if (confirmTimerRef.current) clearTimeout(confirmTimerRef.current);
      if (clearConfirmRef.current) clearTimeout(clearConfirmRef.current);
      if (flashLightsTimerRef.current) clearTimeout(flashLightsTimerRef.current);
    };
  }, []);

  const t = STRINGS[locale];

  const triggerConfirmation = (label: string) => {
    if (confirmTimerRef.current) clearTimeout(confirmTimerRef.current);
    if (clearConfirmRef.current) clearTimeout(clearConfirmRef.current);
    setConfirmation({ label, phase: 'confirming' });
    confirmTimerRef.current = setTimeout(() => {
      setConfirmation({ label, phase: 'confirmed' });
      clearConfirmRef.current = setTimeout(() => setConfirmation(null), 2600);
    }, 550);
  };

  const maybeSyncTelemetryToRtdb = (nextTelemetry: VehicleTelemetryPayload, force = false) => {
    const snap = simStateRef.current;
    if (!force && !snap.uploadEnabled) return;
    const now = Date.now();
    setSimState((prev) => ({ ...prev, lastUploadAt: now }));
    void syncRtdbVehicleTelemetry(snap.userKey, snap.vin, nextTelemetry).then((res) => {
      appendRtdbLog(
        res,
        `gear=${nextTelemetry.gear} · speed=${nextTelemetry.speed}km/h · batt=${nextTelemetry.battery ?? 0}%`
      );
    });
  };

  const recordRemoteCommand = (_command: string, _payload?: Record<string, unknown>) => {
    // Local phone button taps execute directly over BLE only; never pollute /commands in Firebase.
  };

  const canSendBleCommand = () => bleAppEnabled && bluetoothEnabled;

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
    recordRemoteCommand(command);
  };

  const updateTelemetryAndUpload = (
    updater: (prev: VehicleTelemetryPayload) => VehicleTelemetryPayload
  ) => {
    const next = { ...updater(telemetryRef.current), updatedAt: Date.now() };
    telemetryRef.current = next;
    setTelemetry(next);
    maybeSyncTelemetryToRtdb(next);
  };

  const handleUpdateSimState = (patch: Partial<SimulatorState>) => {
    const prev = simStateRef.current;
    const next: SimulatorState = { ...prev, ...patch };
    let shouldSyncVehicle = false;
    // Keep active vehicle record in garage synchronized with modelId, paintId, vin
    if (patch.modelId !== undefined || patch.paintId !== undefined || patch.vin !== undefined) {
      const updatedVehicles = prev.vehicles.map((v) =>
        v.vin === prev.vin
          ? {
              ...v,
              vin: next.vin || v.vin,
              modelId: next.modelId,
              paintId: next.paintId,
              tpmsMinBar: next.tpmsMinBar,
            }
          : v
      );
      next.vehicles = updatedVehicles;
      persistVehicles(updatedVehicles);
      shouldSyncVehicle = true;
    }
    simStateRef.current = next;
    setSimState(next);
    if (shouldSyncVehicle) {
      void syncRtdbVehicleSettings(next.userKey, next.vin, {
        model: next.modelId,
        paintColor: next.paintId,
        tpmsMinBar: next.tpmsMinBar,
      }).then((res) => appendRtdbLog(res, `model=${next.modelId} paint=${next.paintId}`));
    }
    if (typeof patch.vin === 'string') {
      setTelemetry((prevTel) => ({ ...prevTel, vin: patch.vin || null }));
    }
  };

  // Multi-Vehicle Switcher: switch active VIN and restore its isolated model, paint & tpmsMinBar
  const handleSwitchVehicle = (vin: string) => {
    const target = simStateRef.current.vehicles.find((v) => v.vin === vin);
    if (!target) return;
    setSimState((prev) => ({
      ...prev,
      vin: target.vin,
      modelId: target.modelId,
      paintId: target.paintId,
      tpmsMinBar: target.tpmsMinBar,
    }));
    setTelemetry((prev) => ({
      ...prev,
      vin: target.vin,
      updatedAt: Date.now(),
    }));
    void syncRtdbVehicleSettings(simStateRef.current.userKey, target.vin, {
      model: target.modelId,
      paintColor: target.paintId,
      tpmsMinBar: target.tpmsMinBar,
    }).then((res) =>
      appendRtdbLog(res, `switched VIN=${target.vin} tpmsMin=${target.tpmsMinBar.toFixed(1)}bar`)
    );
  };

  // Multi-Vehicle Switcher: add new VIN under /teslamedia/{userKey}/vehicles/{VIN}
  const handleAddVehicle = (
    vin: string,
    nickname: string,
    modelId: TeslaModelId
  ): { ok: boolean; error?: string } => {
    const cleanVin = vin.trim().toUpperCase();
    if (!isValidVin(cleanVin)) {
      return { ok: false, error: 'Invalid 17-character VIN' };
    }
    if (simStateRef.current.vehicles.some((v) => v.vin === cleanVin)) {
      handleSwitchVehicle(cleanVin);
      return { ok: true };
    }
    const newEntry: VehicleGarageEntry = {
      vin: cleanVin,
      nickname: nickname.trim() || modelId,
      modelId,
      paintId: 'pearl_white',
      tpmsMinBar: DEFAULT_TPMS_MIN_BAR,
    };
    const nextVehicles = [...simStateRef.current.vehicles, newEntry];
    persistVehicles(nextVehicles);
    setSimState((prev) => ({
      ...prev,
      vehicles: nextVehicles,
      vin: newEntry.vin,
      modelId: newEntry.modelId,
      paintId: newEntry.paintId,
      tpmsMinBar: newEntry.tpmsMinBar,
    }));
    setTelemetry((prev) => ({
      ...prev,
      vin: newEntry.vin,
      updatedAt: Date.now(),
    }));
    void syncRtdbVehicleSettings(simStateRef.current.userKey, newEntry.vin, {
      model: newEntry.modelId,
      paintColor: newEntry.paintId,
      tpmsMinBar: newEntry.tpmsMinBar,
    }).then((res) => appendRtdbLog(res, `added VIN=${newEntry.vin}`));
    return { ok: true };
  };

  // Per-VIN TPMS minimum bar setting (saved STRICTLY under /vehicles/{VIN}/settings)
  const handleUpdateVehicleTpmsMinBar = (tpmsMinBar: number) => {
    const rounded = Math.round(tpmsMinBar * 10) / 10;
    const snap = simStateRef.current;
    const updatedVehicles = snap.vehicles.map((v) =>
      v.vin === snap.vin ? { ...v, tpmsMinBar: rounded } : v
    );
    persistVehicles(updatedVehicles);
    setSimState((prev) => ({
      ...prev,
      tpmsMinBar: rounded,
      vehicles: updatedVehicles,
    }));
    void syncRtdbVehicleSettings(snap.userKey, snap.vin, {
      model: snap.modelId,
      paintColor: snap.paintId,
      tpmsMinBar: rounded,
    }).then((res) => appendRtdbLog(res, `VIN=${snap.vin} tpmsMinBar=${rounded.toFixed(1)}`));
  };

  const handleSetPersonalTheme = (theme: AppThemeMode) => {
    setSimState((prev) => ({ ...prev, personalTheme: theme }));
    try {
      localStorage.setItem(STORAGE_PERSONAL_THEME_KEY, theme);
    } catch {
      // Ignore
    }
    const snap = simStateRef.current;
    void syncRtdbUserSettings(snap.userKey, {
      theme,
      language: locale,
      quickControlsOrder: snap.quickControlsOrder,
    }).then((res) => appendRtdbLog(res, `personalTheme=${theme}`));
  };

  // Admin-only (_globalConfig/defaultTheme) — strictly guarded to userKey === 'sarkmmg'
  const handleSetGlobalDefaultTheme = (theme: AppThemeMode) => {
    if (!isAdminUserKey(simStateRef.current.userKey)) return;
    setSimState((prev) => ({ ...prev, globalDefaultTheme: theme }));
    void writeRtdbGlobalDefaultTheme(theme).then((res) =>
      appendRtdbLog(res, `admin defaultTheme=${theme}`)
    );
  };

  const handleReorderQuickControls = (nextOrder: QuickControlId[]) => {
    const clean = sanitizeQuickControlsOrder(nextOrder);
    setSimState((prev) => ({ ...prev, quickControlsOrder: clean }));
    try {
      localStorage.setItem(STORAGE_QUICK_ORDER_KEY, JSON.stringify(clean));
    } catch {
      // Ignore storage quota errors
    }
    const snap = simStateRef.current;
    void syncRtdbUserSettings(snap.userKey, {
      theme: snap.personalTheme ?? snap.globalDefaultTheme,
      language: locale,
      quickControlsOrder: clean,
    }).then((res) => appendRtdbLog(res, `quickControlsOrder updated (${clean.length})`));
  };

  const handleSaveServerBaseUrl = (rawUrl: string) => {
    const normalized = normalizeServerBaseUrl(rawUrl);
    setSimState((prev) => ({ ...prev, serverBaseUrl: normalized }));
    try {
      localStorage.setItem(STORAGE_SERVER_URL_KEY, normalized);
    } catch {
      // Ignore storage quota errors
    }
  };

  const handleSignInGoogle = async () => {
    setAuthBusy(true);
    try {
      const user = await signInWithGoogleAccount();
      const derivedKey = deriveUserKey(user.email, simStateRef.current.deviceId);
      const accountObj = {
        uid: user.uid,
        email: user.email,
        displayName: user.displayName,
        photoURL: user.photoURL,
      };
      try {
        localStorage.removeItem(STORAGE_LINKED_USER_KEY);
        localStorage.removeItem(STORAGE_SIGNED_OUT_KEY);
      } catch {
        // Ignore
      }
      setSimState((prev) => ({
        ...prev,
        googleAccount: accountObj,
        userKey: derivedKey,
        linkedUserKey: null,
      }));
      await syncUserNamespaceBootstrap(derivedKey, user.email, {
        ...simStateRef.current,
        googleAccount: accountObj,
        userKey: derivedKey,
      });
    } catch (err) {
      console.warn('Google sign-in failed:', err instanceof Error ? err.message : String(err));
    } finally {
      setAuthBusy(false);
    }
  };

  const handleSignOutGoogle = async () => {
    try {
      await signOutGoogleAccount();
    } catch {
      // Ignore
    }
    try {
      localStorage.removeItem(STORAGE_LINKED_USER_KEY);
      localStorage.setItem(STORAGE_SIGNED_OUT_KEY, '1');
    } catch {
      // Ignore
    }
    const guestKey = deriveUserKey(null, simStateRef.current.deviceId);
    setSimState((prev) => ({
      ...prev,
      googleAccount: null,
      linkedUserKey: null,
      userKey: guestKey,
      trustedDevices: [
        {
          deviceId: prev.deviceId,
          label: prev.deviceLabel,
          trusted: true,
          lastSeen: Date.now(),
        },
      ],
    }));
    setTelemetry((prev) => ({ ...prev, account: null }));
  };

  // Guest pairing via permanent ?pairKey={userKey} QR scan OR deterministic 6-digit code (/teslamedia/_pairIndex/{code})
  const handleLinkByQrOrCode = async (rawInput: string): Promise<{ ok: boolean; error?: string }> => {
    const parsed = parsePairingInput(rawInput);
    if (!parsed) {
      return { ok: false, error: t.qrInvalidError };
    }

    let targetKey: string | null = null;
    let resolvedEmail: string | null = null;

    if (parsed.type === 'pairKey') {
      targetKey = parsed.userKey;
    } else {
      const lookup = await lookupRtdbPairCode(parsed.code);
      appendRtdbLog(
        lookup.result,
        lookup.ok && lookup.userKey
          ? `_pairIndex/${parsed.code} -> ${lookup.userKey}`
          : `_pairIndex/${parsed.code} not found`
      );
      if (!lookup.ok || !lookup.userKey) {
        return { ok: false, error: t.qrCodeNotFoundError };
      }
      targetKey = lookup.userKey;
      resolvedEmail = lookup.email ?? null;
    }

    const snap = simStateRef.current;
    const selfDevice: TrustedDevice = {
      deviceId: snap.deviceId,
      label: snap.deviceLabel,
      trusted: true,
      lastSeen: Date.now(),
    };

    try {
      localStorage.setItem(STORAGE_LINKED_USER_KEY, targetKey);
      localStorage.removeItem(STORAGE_SIGNED_OUT_KEY);
    } catch {
      // Ignore
    }

    const devRes = await registerRtdbTrustedDevice(targetKey, selfDevice);
    appendRtdbLog(
      devRes,
      `linked ${selfDevice.deviceId} -> ${targetKey} (code ${computePairCode(targetKey)})`
    );

    setSimState((prev) => {
      const nextDevices = [
        ...prev.trustedDevices.filter((d) => d.deviceId !== selfDevice.deviceId),
        selfDevice,
      ];
      return {
        ...prev,
        userKey: targetKey!,
        linkedUserKey: targetKey!,
        trustedDevices: nextDevices,
      };
    });

    void syncUserNamespaceBootstrap(targetKey, resolvedEmail, {
      ...snap,
      userKey: targetKey,
      linkedUserKey: targetKey,
    });

    return { ok: true };
  };

  // Disconnect trusted device from /teslamedia/{userKey}/devices/{deviceId}
  const handleDisconnectTrustedDevice = (targetDeviceId: string) => {
    const snap = simStateRef.current;
    void removeRtdbTrustedDevice(snap.userKey, targetDeviceId).then((res) =>
      appendRtdbLog(res, `disconnected ${targetDeviceId}`)
    );
    setSimState((prev) => ({
      ...prev,
      trustedDevices: prev.trustedDevices.filter((d) => d.deviceId !== targetDeviceId),
    }));
  };

  const handleAddMediaHistory = (title: string, url: string) => {
    const entry: MediaHistoryItem = {
      id: `hist_${Date.now()}`,
      title,
      url,
      playedAt: Date.now(),
    };
    const nextHistory = [entry, ...simStateRef.current.mediaHistory].slice(0, 20);
    setSimState((prev) => ({ ...prev, mediaHistory: nextHistory }));
  };

  const handleSetGear = (gear: VehicleGear) => {
    setSimState((prev) => ({
      ...prev,
      gear,
      ...(gear === 'P' ? { speedKmh: 0 } : {}),
    }));
    appendBleFrameLog(`DriveState.shiftState(${gear})`, [0x32, 0x04, 0x10, gear.charCodeAt(0)]);
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      gear,
      ...(gear === 'P'
        ? { speed: 0 }
        : {
            charging:
              prev.charging.state === 'Charging'
                ? { ...prev.charging, state: 'Disconnected', powerKw: 0, currentA: 0 }
                : prev.charging,
          }),
    }));
  };

  const handleSetSpeedKmh = (speedKmh: number) => {
    const clamped = Math.max(0, Math.min(200, Math.round(speedKmh)));
    setSimState((prev) => ({ ...prev, speedKmh: clamped }));
    updateTelemetryAndUpload((prev) => ({ ...prev, speed: clamped }));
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
    const next = { ...simStateRef.current, ...patch };
    simStateRef.current = next;
    setSimState(next);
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
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.mirrorsFolded;
    setSimState((prev) => ({ ...prev, mirrorsFolded: next }));
    appendBleFrameLog(
      `CarServer.VehicleControlFoldMirrors(${next ? 'FOLD' : 'UNFOLD'})`,
      [0x32, 0x03, 0x60, 0x02, 0x08, next ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, mirrorsFolded: next }));
  };

  const handleToggleFogLights = () => {
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.fogLightsOn;
    handleSetLighting({ fogLightsOn: next });
    appendBleFrameLog(
      `CarServer.ExteriorLighting.fogLights(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x54, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleToggleBleAppEnabled = (enabled: boolean) => {
    setBleAppEnabled(enabled);
    try {
      localStorage.setItem('s3xy_ble_enabled_v1', enabled ? '1' : '0');
    } catch {
      // Ignore storage quota errors
    }
    if (!enabled) {
      setBleScanning(false);
      setBleConnected(false);
      appendBleFrameLog('BLE_POWER_OFF (disconnected by user)', [0x00, 0x00]);
    } else if (bluetoothEnabled) {
      setBleConnected(true);
      appendBleFrameLog('BLE_POWER_ON (reconnected)', [0x08, 0x02, 0x12, 0x04]);
    }
  };

  const handleStartScan = (useVinFilter = false) => {
    if (!canSendBleCommand()) return;
    setBleScanning(true);
    const hasValidVin = isValidVin(simState.vin);
    const vinTargetName = hasValidVin ? vinToBleLocalName(simState.vin) : 'S8a4f2c19d0e17b3aC';

    if (useVinFilter) {
      setDiscoveredDevices([
        {
          localName: vinTargetName,
          address: 'E4:C8:19:4A:2B:91',
          rssi: -52,
          isVinMatch: hasValidVin,
        },
      ]);
      return;
    }

    // Standard BLE scan (no VIN required): list nearby Tesla BLE vehicles
    setDiscoveredDevices([
      {
        localName: vinTargetName,
        address: 'E4:C8:19:4A:2B:91',
        rssi: -52,
        isVinMatch: false,
      },
      {
        localName: 'S4f19b82e71c03d9aC',
        address: 'D2:91:7B:14:8C:03',
        rssi: -68,
        isVinMatch: false,
      },
    ]);
  };

  const handleConnectDevice = (localName: string) => {
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
    setEnrollmentStep('tap_card');
    setEnrolledFingerprint('EC-P256 · StrongBox · 04:a9:3e:..:7f');
    appendBleFrameLog(
      'WhitelistOperation.addPublicKeyToWhitelist',
      [0x32, 0x02, 0x82, 0x01, 0x41, 0x04, 0xa9, 0x3e, 0x18, 0xd4, 0x7f, 0x91, 0x22, 0x0c]
    );
  };

  const handleConfirmCardTap = () => {
    if (!canSendBleCommand()) return;
    setEnrollmentStep('enrolled');
    appendBleFrameLog('FromVCSEC.whitelistOperationStatus(COMPLETE)', [0x10, 0x01, 0x18, 0x00]);
  };

  const handleLock = () => {
    if (!canSendBleCommand()) return;
    appendBleFrameLog('RKEAction_E.RKE_ACTION_LOCK', [0x32, 0x02, 0x52, 0x02, 0x10, 0x01]);
    setSimState((prev) => ({ ...prev, mirrorsFolded: true }));
    updateTelemetryAndUpload((prev) => ({ ...prev, locked: true, mirrorsFolded: true }));
  };

  const handleExecuteBiometricCommand = (cmd: 'unlock' | 'trunk' | 'frunk') => {
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
    const nextOn = !simStateRef.current.climateOn;
    setSimState((prev) => ({ ...prev, climateOn: nextOn }));
    appendBleFrameLog(
      `CarServer.HvacAutoAction(power=${nextOn})`,
      [0x32, 0x03, 0x5a, 0x04, 0x08, nextOn ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, climateOn: nextOn }));
  };

  const handleCommitTargetTemp = (tempC: number) => {
    if (!canSendBleCommand()) return;
    setSimState((prev) => ({ ...prev, targetTempC: tempC, climateOn: true }));
    const byteTemp = Math.round(tempC * 2);
    appendBleFrameLog(
      `CarServer.HvacTemperatureAdjustmentAction(${tempC.toFixed(1)}°C)`,
      [0x32, 0x03, 0x62, 0x04, 0x0d, byteTemp, 0x15, byteTemp]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, targetTemp: tempC, climateOn: true }));
  };

  const handleCycleSeatHeater = (seat: SeatPosition) => {
    if (!canSendBleCommand()) return;
    const nextLevel = (simStateRef.current.seatHeaters[seat] + 1) % 4;
    setSimState((prev) => ({
      ...prev,
      seatHeaters: { ...prev.seatHeaters, [seat]: nextLevel },
    }));
    appendBleFrameLog(
      `CarServer.HvacSeatHeaterActions(${seat.toUpperCase()}=${nextLevel})`,
      [0x32, 0x03, 0x6a, 0x03, 0x08, nextLevel]
    );
  };

  const handleToggleSteeringWheel = () => {
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.steeringWheelHeat;
    setSimState((prev) => ({ ...prev, steeringWheelHeat: next }));
    appendBleFrameLog(
      `CarServer.HvacSteeringWheelHeaterAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x72, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleToggleDefrost = () => {
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.defrostOn;
    setSimState((prev) => ({ ...prev, defrostOn: next, climateOn: next || prev.climateOn }));
    appendBleFrameLog(
      `CarServer.HvacSetPreconditioningMaxAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x7a, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleToggleBioweapon = () => {
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.bioweaponOn;
    setSimState((prev) => ({ ...prev, bioweaponOn: next }));
    appendBleFrameLog(
      `CarServer.HvacBioweaponModeAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x82, 0x01, next ? 0x01 : 0x00]
    );
  };

  const handleSetKeeperMode = (mode: ClimateKeeperMode) => {
    if (!canSendBleCommand()) return;
    setSimState((prev) => ({ ...prev, climateKeeper: mode, climateOn: mode !== 'off' }));
    appendBleFrameLog(
      `CarServer.HvacClimateKeeperAction(${mode.toUpperCase()})`,
      [0x32, 0x03, 0x8a, 0x01, mode === 'off' ? 0x00 : 0x01]
    );
  };

  const handleSetCabinOverheat = (mode: CabinOverheatMode) => {
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
    setSimState((prev) => ({ ...prev, gear: 'P', speedKmh: 0 }));
    appendBleFrameLog('CarServer.ChargingStartStopAction(START)', [0x32, 0x03, 0x32, 0x02, 0x12, 0x00]);
    updateTelemetryAndUpload((prev) => ({
      ...prev,
      gear: 'P',
      speed: 0,
      charging: {
        ...prev.charging,
        state: 'Charging',
        powerKw: Math.round(((simStateRef.current.chargeAmps * 232) / 1000) * 10) / 10,
        currentA: simStateRef.current.chargeAmps,
        voltage: 232,
      },
    }));
  };

  const handleStopCharging = () => {
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.chargePortOpen;
    setSimState((prev) => ({ ...prev, chargePortOpen: next }));
    appendBleFrameLog(
      `CarServer.ChargePortDoor(${next ? 'OPEN' : 'CLOSE'})`,
      [0x32, 0x03, 0x22, 0x02, 0x08, next ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, chargePortOpen: next }));
  };

  const handleToggleChargePortHeater = () => {
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.chargePortHeaterOn;
    setSimState((prev) => ({ ...prev, chargePortHeaterOn: next }));
    appendBleFrameLog(
      `CarServer.ChargePortHeaterAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x26, 0x02, 0x08, next ? 0x01 : 0x00]
    );
  };

  const handleCommitChargeLimit = (limitPct: number) => {
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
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
    if (!canSendBleCommand()) return;
    const nextOpen = simStateRef.current.windowPositionPct === 0;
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
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.hazardsOn;
    handleSetLighting({ hazardsOn: next });
    appendBleFrameLog(
      `CarServer.VehicleControlFlashLightsAction(hazards=${next})`,
      [0x32, 0x03, 0x52, 0x02, 0x10, next ? 0x01 : 0x00]
    );
  };

  const handleFlashLights = () => {
    if (!canSendBleCommand()) return;
    setSimState((prev) => ({ ...prev, lightsFlashing: true }));
    appendBleFrameLog('CarServer.VehicleControlFlashLightsAction()', [0x32, 0x03, 0x52, 0x02, 0x08, 0x01]);
    if (flashLightsTimerRef.current) clearTimeout(flashLightsTimerRef.current);
    flashLightsTimerRef.current = setTimeout(() => {
      setSimState((prev) => ({ ...prev, lightsFlashing: false }));
    }, 1200);
  };

  const handleWakeVehicle = () => {
    if (!canSendBleCommand()) return;
    appendBleFrameLog('RKEAction_E.RKE_ACTION_WAKE_VEHICLE', [0x32, 0x02, 0x52, 0x02, 0x10, 0x1e]);
    updateTelemetryAndUpload((prev) => ({ ...prev, asleep: false }));
  };

  const handleHonkHorn = () => {
    if (!canSendBleCommand()) return;
    appendBleFrameLog('CarServer.VehicleControlHonkHornAction()', [0x32, 0x03, 0x56, 0x02, 0x08, 0x01]);
  };

  const handleToggleSentry = () => {
    if (!canSendBleCommand()) return;
    const next = !simStateRef.current.sentryOn;
    setSimState((prev) => ({ ...prev, sentryOn: next }));
    appendBleFrameLog(
      `CarServer.VehicleControlSetSentryModeAction(${next ? 'ON' : 'OFF'})`,
      [0x32, 0x03, 0x58, 0x02, 0x08, next ? 0x01 : 0x00]
    );
    updateTelemetryAndUpload((prev) => ({ ...prev, sentry: next }));
  };

  const handleRefreshTelemetry = () => {
    if (!canSendBleCommand()) return;
    appendBleFrameLog(
      'CarServer.GetVehicleData(charge+climate+closures+drive)',
      [0x32, 0x03, 0x12, 0x04, 0x0a, 0x02, 0x08, 0x01]
    );
    updateTelemetryAndUpload((prev) => {
      const nextBattery =
        prev.charging.state === 'Charging'
          ? Math.min(simStateRef.current.chargeLimitPct, (prev.battery ?? 41) + 1)
          : prev.battery ?? 41;
      return {
        ...prev,
        battery: nextBattery,
        rangeKm: Math.round(nextBattery * 3.64),
      };
    });
  };

  const handleSendNow = () => {
    maybeSyncTelemetryToRtdb(telemetryRef.current, true);
  };

  const handleWipeReset = () => {
    void signOutGoogleAccount().catch(() => {
      // Ignore sign-out errors during local wipe
    });
    setBleConnected(false);
    setBleScanning(false);
    setDiscoveredDevices([]);
    setEnrollmentStep('idle');
    setEnrolledFingerprint(null);
    setBleLogs([]);
    setRtdbLogs([]);
    try {
      localStorage.removeItem(STORAGE_QUICK_ORDER_KEY);
      localStorage.removeItem(STORAGE_SERVER_URL_KEY);
      localStorage.removeItem(STORAGE_LINKED_USER_KEY);
      localStorage.removeItem(STORAGE_SIGNED_OUT_KEY);
      localStorage.removeItem(STORAGE_PERSONAL_THEME_KEY);
      localStorage.removeItem(STORAGE_VEHICLES_KEY);
      localStorage.removeItem(STORAGE_DEVICE_ID_KEY);
    } catch {
      // Ignore storage error
    }
    const fresh = createInitialState();
    const nextState: SimulatorState = {
      ...fresh,
      quickControlsOrder: [...DEFAULT_QUICK_CONTROLS_ORDER],
      serverBaseUrl: TESLAMEDIA_BASE_URL,
      lastUploadAt: null,
    };
    simStateRef.current = nextState;
    setSimState(nextState);
    const freshTel = createInitialTelemetry(nextState.vin, Date.now());
    telemetryRef.current = freshTel;
    setTelemetry(freshTel);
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
              <span>Permanent RTDB (/teslamedia)</span>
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
                effectiveTheme={effectiveTheme}
                onUpdateState={handleUpdateSimState}
                onSwitchVehicle={handleSwitchVehicle}
                onAddVehicle={handleAddVehicle}
                onUpdateVehicleTpmsMinBar={handleUpdateVehicleTpmsMinBar}
                onSetPersonalTheme={handleSetPersonalTheme}
                onSetGlobalDefaultTheme={handleSetGlobalDefaultTheme}
                onAddMediaHistory={handleAddMediaHistory}
                bluetoothEnabled={bluetoothEnabled}
                bleAppEnabled={bleAppEnabled}
                permissionsGranted={permissionsGranted}
                showOnboarding={showOnboarding}
                onCloseOnboarding={() => setShowOnboarding(false)}
                onToggleBluetooth={setBluetoothEnabled}
                onToggleBleAppEnabled={handleToggleBleAppEnabled}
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
                onLinkByQrOrCode={handleLinkByQrOrCode}
                onDisconnectTrustedDevice={handleDisconnectTrustedDevice}
                onSendNow={handleSendNow}
                onWipeReset={handleWipeReset}
              />
            </div>

            <div className="lg:col-span-7 space-y-6">
              {/* Live Vehicle Telemetry Simulator Workbench (Lighting, Gear, Speed, Mechanical Animations) */}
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
                        ? 'გამოსცადეთ ფარები, სტოპები, გადაცემა (P/R/N/D), სიჩქარე (≥3 კმ/სთ), შუშები, სარკეები და კაპოტი/საბარგული'
                        : 'Drive live lighting, gear (P/R/N/D), speed (≥3 km/h safety alert), window %, mirror fold & steering animations'}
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

                {/* Lighting & Closure Telemetry Toggles */}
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
                    {
                      id: 'port_sim',
                      label: locale === 'ka' ? 'დამტენის პორტი' : 'Charge Port',
                      active: Boolean(telemetry.chargePortOpen),
                      onClick: handleToggleChargePort,
                      tone: 'amber',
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

                {/* Sliders: Speed (km/h), Window Position % & Steering Angle */}
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 pt-1">
                  <div className="rounded-xl border border-zinc-800/90 bg-[#09090B] p-3 space-y-1.5">
                    <div className="flex items-center justify-between text-xs">
                      <label htmlFor="sim-speed-kmh" className="text-zinc-400 font-medium">
                        {locale === 'ka' ? 'სიჩქარე (კმ/სთ)' : 'Speed (km/h)'}
                      </label>
                      <span className="font-mono font-bold text-emerald-300 tabular-nums">
                        {simState.speedKmh} km/h
                      </span>
                    </div>
                    <input
                      id="sim-speed-kmh"
                      type="range"
                      min={0}
                      max={140}
                      step={1}
                      value={simState.speedKmh}
                      onChange={(e) => handleSetSpeedKmh(Number(e.target.value))}
                      className="w-full accent-emerald-400 cursor-pointer"
                    />
                  </div>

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
                        {locale === 'ka' ? 'საჭის კუთხე' : 'Steering Angle'}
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
                userKey={simState.userKey}
                deviceId={simState.deviceId}
                vin={simState.vin}
                tpmsMinBar={simState.tpmsMinBar}
                effectiveTheme={effectiveTheme}
                globalDefaultTheme={simState.globalDefaultTheme}
                trustedDeviceCount={simState.trustedDevices.length}
                bleLogs={bleLogs}
                rtdbLogs={rtdbLogs}
                telemetryPayload={telemetry}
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
