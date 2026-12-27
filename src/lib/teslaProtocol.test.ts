import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import {
  buildPermanentPairQrUrl,
  buildRtdbJsonUrl,
  buildRtdbPaths,
  buildShareIntentUrl,
  computePairCode,
  DEFAULT_QUICK_CONTROLS_ORDER,
  deriveUserKey,
  detectGeorgianEvNetwork,
  encodeBleFrame,
  formatChargeEta,
  formatConnectorShortLabel,
  formatDistanceLabel,
  formatRelativeSeconds,
  fragmentForMtu,
  GEORGIA_CHARGER_REGIONS,
  getDriveSafetyWarnings,
  haversineDistanceKm,
  isAdminUserKey,
  isLowBatteryWarning,
  isTeslaBleName,
  isTirePressureLow,
  isValidVin,
  mapTeslemetryToFirebase,
  matchesEvChargerFilter,
  normalizeGoogleEvConnector,
  normalizeServerBaseUrl,
  parsePairingInput,
  reorderQuickControls,
  RTDB_BASE_URL,
  sanitizeQuickControlsOrder,
  vinToBleLocalName,
} from './teslaProtocol.ts';
import { shadeAutomotivePaintPixel } from './vehiclePaintEngine.ts';

test('vinToBleLocalName matches Node crypto SHA-1 first 8 bytes', () => {
  const vin = '5YJ3E1EA1NF000001';
  const expectedHex = crypto
    .createHash('sha1')
    .update(vin, 'ascii')
    .digest('hex')
    .slice(0, 16);
  const bleName = vinToBleLocalName(' 5yj3e1ea1nf000001 ');

  assert.equal(bleName, `S${expectedHex}C`);
  assert.equal(bleName.length, 18);
  assert.equal(isTeslaBleName(bleName), true);
});

test('vinToBleLocalName rejects invalid VINs', () => {
  assert.equal(isValidVin('5YJ3E1EA1NF000001'), true);
  assert.equal(isValidVin('INVALIDVIN123'), false);
  assert.throws(() => vinToBleLocalName('TOO_SHORT'));
});

test('BLE 2-byte big-endian frame encoding and MTU fragmentation', () => {
  const payload = new Uint8Array(50).fill(0xab);
  const framed = encodeBleFrame(payload);

  assert.equal(framed.length, 52);
  assert.equal(framed[0], 0x00);
  assert.equal(framed[1], 50);

  const chunks = fragmentForMtu(framed, 23); // 20-byte ATT payload chunks
  assert.equal(chunks.length, 3);
  assert.equal(chunks[0].length, 20);
  assert.equal(chunks[1].length, 20);
  assert.equal(chunks[2].length, 12);
});

test('buildShareIntentUrl encodes ACTION_SEND parameters onto teslamedia URL', () => {
  const result = buildShareIntentUrl({
    title: 'Tesla News',
    text: 'Check video',
    url: 'https://example.com/watch?v=1',
  });
  assert.equal(
    result,
    'https://teslamedia.onrender.com/?title=Tesla+News&text=Check+video&url=https%3A%2F%2Fexample.com%2Fwatch%3Fv%3D1'
  );
});

test('deriveUserKey, isAdminUserKey, and buildRtdbPaths enforce permanent /teslamedia/{userKey} namespace', () => {
  assert.equal(deriveUserKey(null, 'dev-91AB'), 'guest_dev_91ab');
  assert.equal(deriveUserKey('sarkmmg@gmail.com', 'dev-91AB'), 'sarkmmg');
  assert.equal(deriveUserKey('Sark.MMG+test@gmail.com', 'dev-1'), 'sark_mmg_test');

  assert.equal(isAdminUserKey('sarkmmg'), true);
  assert.equal(isAdminUserKey('guest_dev_91ab'), false);
  assert.equal(isAdminUserKey('other_user'), false);

  const paths = buildRtdbPaths('sarkmmg', '5YJ3E1EA1NF000001', 'pixel_9');
  assert.equal(
    RTDB_BASE_URL,
    'https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia'
  );
  assert.equal(paths.full.profile, `${RTDB_BASE_URL}/sarkmmg/profile`);
  assert.equal(paths.full.settings, `${RTDB_BASE_URL}/sarkmmg/settings`);
  assert.equal(paths.full.history, `${RTDB_BASE_URL}/sarkmmg/history`);
  assert.equal(paths.full.device, `${RTDB_BASE_URL}/sarkmmg/devices/pixel_9`);
  assert.equal(
    paths.full.vehicleTelemetry,
    `${RTDB_BASE_URL}/sarkmmg/vehicles/5YJ3E1EA1NF000001/telemetry`
  );
  assert.equal(
    paths.full.vehicleSettings,
    `${RTDB_BASE_URL}/sarkmmg/vehicles/5YJ3E1EA1NF000001/settings`
  );
  assert.equal(
    paths.full.vehicleCommands,
    `${RTDB_BASE_URL}/sarkmmg/vehicles/5YJ3E1EA1NF000001/commands`
  );
  assert.equal(paths.full.accountPairCode, `${RTDB_BASE_URL}/sarkmmg/account/pairCode`);
  assert.equal(paths.full.globalDefaultTheme, `${RTDB_BASE_URL}/_globalConfig/defaultTheme`);
  assert.equal(paths.pairIndexUrl('731942'), `${RTDB_BASE_URL}/_pairIndex/731942`);
});

test('computePairCode matches exact 32-bit unsigned FNV-1a (Kotlin Long parity), and ?pairKey QR / 6-digit parser work cleanly', () => {
  const referenceKotlinFnv1a = (key: string): string => {
    let h = 0x811c9dc5n;
    for (let i = 0; i < key.length; i++) {
      h = h ^ BigInt(key.charCodeAt(i));
      h = (h * 0x01000193n) & 0xffffffffn;
    }
    return String(100000n + (h % 900000n));
  };

  for (const key of ['sarkmmg', 'john_doe', 'tesla_driver_01', 'a', 'model_y_owner']) {
    const code = computePairCode(key);
    assert.match(code, /^\d{6}$/);
    assert.equal(code, referenceKotlinFnv1a(key));
  }

  const qrUrl = buildPermanentPairQrUrl('sarkmmg');
  assert.equal(qrUrl, 'https://teslamedia.onrender.com/?pairKey=sarkmmg');
  assert.deepEqual(parsePairingInput(qrUrl), { type: 'pairKey', userKey: 'sarkmmg' });
  assert.deepEqual(parsePairingInput('?pairKey=SarkMMG'), { type: 'pairKey', userKey: 'sarkmmg' });
  assert.deepEqual(parsePairingInput('731942'), { type: 'sixDigitCode', code: '731942' });
  assert.deepEqual(parsePairingInput('731 942'), { type: 'sixDigitCode', code: '731942' });

  // Reject invalid inputs, short codes, guest_* keys, and internal _* keys
  assert.equal(parsePairingInput(''), null);
  assert.equal(parsePairingInput('1234'), null);
  assert.equal(parsePairingInput('https://teslamedia.onrender.com/?pairKey=guest_dev123'), null);
  assert.equal(parsePairingInput('https://teslamedia.onrender.com/?pairKey=_pairIndex'), null);
  assert.equal(parsePairingInput('https://example.com'), null);
});

test('formatRelativeSeconds formats Georgian and English elapsed intervals', () => {
  const now = 1_750_000_100_000;
  assert.equal(formatRelativeSeconds(now - 1000, now, 'en'), 'Updated just now');
  assert.equal(formatRelativeSeconds(now - 12_000, now, 'en'), 'Updated 12s ago');
  assert.equal(formatRelativeSeconds(now - 12_000, now, 'ka'), 'განახლდა 12 წამის წინ');
  assert.equal(formatRelativeSeconds(now - 125_000, now, 'en'), 'Updated 2m ago');
});

test('mapTeslemetryToFirebase produces exact RTDB JSON shape and respects sleep state', () => {
  const asleep = mapTeslemetryToFirebase({ response: { state: 'asleep' } }, 1733400000000);
  assert.equal(asleep.isAsleep, true);
  assert.equal(asleep.payload, null);

  const awake = mapTeslemetryToFirebase(
    {
      response: {
        state: 'online',
        charge_state: {
          battery_level: 78,
          battery_range: 236.12,
          charging_state: 'Charging',
          charger_power: 11,
          minutes_to_full_charge: 42,
          charge_limit_soc: 90,
        },
        vehicle_state: {
          odometer: 7736.09,
          locked: true,
          sentry_mode: false,
          tpms_pressure_fl: 2.91,
          tpms_pressure_fr: 2.89,
          tpms_pressure_rl: 2.84,
          tpms_pressure_rr: 2.92,
          car_version: '2025.2.6 deadbeef',
        },
        climate_state: {
          inside_temp: 21.2,
          outside_temp: 4.8,
        },
      },
    },
    1733400000000
  );

  assert.equal(awake.isAsleep, false);
  assert.deepEqual(awake.payload, {
    battery: 78,
    rangeKm: 380,
    odometerKm: 12450,
    charging: {
      state: 'Charging',
      powerKw: 11,
      minutesToFull: 42,
      limit: 90,
    },
    insideTemp: 21,
    outsideTemp: 5,
    locked: true,
    sentry: false,
    tires: { fl: 2.9, fr: 2.9, rl: 2.8, rr: 2.9 },
    software: '2025.2.6',
    updatedAt: 1733400000000,
  });
});

test('isLowBatteryWarning triggers at or below 20% and ignores null/higher values', () => {
  assert.equal(isLowBatteryWarning(20), true);
  assert.equal(isLowBatteryWarning(16), true);
  assert.equal(isLowBatteryWarning(0), true);
  assert.equal(isLowBatteryWarning(21), false);
  assert.equal(isLowBatteryWarning(78), false);
  assert.equal(isLowBatteryWarning(null), false);
  assert.equal(isLowBatteryWarning(undefined), false);
});

test('haversineDistanceKm and formatDistanceLabel compute accurate Georgia distances', () => {
  const tbilisi = GEORGIA_CHARGER_REGIONS.find((r) => r.id === 'tbilisi')!;
  const batumi = GEORGIA_CHARGER_REGIONS.find((r) => r.id === 'batumi')!;
  const distKm = haversineDistanceKm(tbilisi.center, batumi.center);

  assert.ok(distKm > 255 && distKm < 275, `Expected ~265 km Tbilisi-Batumi, got ${distKm}`);
  assert.equal(haversineDistanceKm(tbilisi.center, tbilisi.center), 0);
  assert.equal(formatDistanceLabel(0.42, 'ka'), '420 მ');
  assert.equal(formatDistanceLabel(0.42, 'en'), '420 m');
  assert.equal(formatDistanceLabel(3.64, 'ka'), '3.6 კმ');
  assert.equal(formatDistanceLabel(265.2, 'en'), '265 km');
});

test('normalizeGoogleEvConnector, detectGeorgianEvNetwork, and matchesEvChargerFilter filter EV stations accurately', () => {
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_CCS_COMBO_2'), 'ccs2');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_CCS_COMBO_1'), 'ccs1');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_UNSPECIFIED_GB_T'), 'gbt');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_TYPE_2'), 'type2');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_J1772'), 'type1');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_TESLA'), 'tesla');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_NACS'), 'tesla');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_CHADEMO'), 'chademo');
  assert.equal(normalizeGoogleEvConnector('EV_CONNECTOR_TYPE_UNSPECIFIED'), null);

  assert.equal(formatConnectorShortLabel('ccs2'), 'CCS2');
  assert.equal(formatConnectorShortLabel('ccs1'), 'CCS1');
  assert.equal(formatConnectorShortLabel('gbt'), 'GB/T');
  assert.equal(formatConnectorShortLabel('type2'), 'Type 2');
  assert.equal(formatConnectorShortLabel('type1'), 'Type 1');

  // Verify Tskneti region exists in Georgia regions
  const tskneti = GEORGIA_CHARGER_REGIONS.find((r) => r.id === 'tskneti');
  assert.ok(tskneti, 'Expected Tskneti region to be configured');

  // Verify Georgian EV network detection
  assert.equal(detectGeorgianEvNetwork('E-Space Charging Station Vake'), 'espace');
  assert.equal(detectGeorgianEvNetwork('Da-tene Tskneti Fast Charger'), 'datene');
  assert.equal(detectGeorgianEvNetwork('დატენე წყნეთი'), 'datene');
  assert.equal(detectGeorgianEvNetwork('Martev EV Station'), 'martev');
  assert.equal(detectGeorgianEvNetwork('Mart EV-ის დასატენი სადგური'), 'martev');
  assert.equal(detectGeorgianEvNetwork('Charger+ Saburtalo'), 'chargerplus');
  assert.equal(detectGeorgianEvNetwork('EcoCars Charging Hub'), 'ecocars');
  assert.equal(detectGeorgianEvNetwork('Electrify Georgia DC 120kW'), 'electrify');
  assert.equal(detectGeorgianEvNetwork('Porsche Destination Charging'), null);

  const ultraCcs = {
    connectorTypes: ['ccs2', 'ccs1', 'gbt', 'type2'] as ('ccs2' | 'ccs1' | 'gbt' | 'type2')[],
    maxKw: 150,
    network: 'datene' as const,
  };
  const acOnly = {
    connectorTypes: ['type2', 'type1'] as ('type2' | 'type1')[],
    maxKw: 22,
    network: 'espace' as const,
  };
  const unknownPower = {
    connectorTypes: ['tesla'] as ('tesla')[],
    maxKw: null,
    network: null,
  };

  assert.equal(matchesEvChargerFilter(ultraCcs, 'all', 'all', 'all'), true);
  assert.equal(matchesEvChargerFilter(ultraCcs, 'ccs1', 'ultra100', 'datene'), true);
  assert.equal(matchesEvChargerFilter(ultraCcs, 'gbt', 'ultra100', 'all'), true);
  assert.equal(matchesEvChargerFilter(ultraCcs, 'ccs1', 'all', 'espace'), false);
  assert.equal(matchesEvChargerFilter(ultraCcs, 'chademo', 'all', 'all'), false);
  assert.equal(matchesEvChargerFilter(acOnly, 'type1', 'ac', 'espace'), true);
  assert.equal(matchesEvChargerFilter(acOnly, 'type2', 'fast50', 'all'), false);
  assert.equal(matchesEvChargerFilter(unknownPower, 'tesla', 'all', 'all'), true);
  assert.equal(matchesEvChargerFilter(unknownPower, 'tesla', 'fast50', 'all'), false);
});

test('shadeAutomotivePaintPixel repaints metallic body panels only and protects obsidian, tires, glass, LEDs, and wheel wells', () => {
  // 1. Pure obsidian studio background stays pure black
  assert.deepEqual(
    shadeAutomotivePaintPixel(8, 8, 10, 0.5, 0.5, 'ultra_red', 'cybertruck', 'hero_34'),
    [8, 8, 10]
  );

  // 2. Quicksilver passes through untouched
  assert.deepEqual(
    shadeAutomotivePaintPixel(150, 152, 158, 0.55, 0.50, 'quicksilver', 'model_y', 'hero_34'),
    [150, 152, 158]
  );

  // 3. Neutral silver metallic body panel on Cybertruck transforms cleanly into Ultra Red
  const [redR, redG, redB] = shadeAutomotivePaintPixel(
    160,
    162,
    166,
    0.58,
    0.52,
    'ultra_red',
    'cybertruck',
    'hero_34'
  );
  assert.ok(redR > 165 && redG < 50 && redB < 65, `Expected glossy Ultra Red body, got [${redR}, ${redG}, ${redB}]`);

  // 4. Neutral silver body panel transforms cleanly into Deep Blue
  const [blueR, blueG, blueB] = shadeAutomotivePaintPixel(
    160,
    162,
    166,
    0.58,
    0.52,
    'deep_blue',
    'model_y',
    'hero_34'
  );
  assert.ok(blueB > 130 && blueR < 55, `Expected Deep Blue body, got [${blueR}, ${blueG}, ${blueB}]`);

  // 5. Cybertruck front wheel center is protected (stays neutral grey metallic alloy, NOT red)
  const [wheelR, wheelG, wheelB] = shadeAutomotivePaintPixel(
    140,
    140,
    142,
    0.438,
    0.675,
    'ultra_red',
    'cybertruck',
    'hero_34'
  );
  assert.ok(Math.abs(wheelR - wheelG) < 8 && Math.abs(wheelG - wheelB) < 8, `Expected neutral wheel, got [${wheelR}, ${wheelG}, ${wheelB}]`);

  // 6. Cybertruck white LED lightbar is protected (stays pure crisp white, NOT tinted red)
  const [ledR, ledG, ledB] = shadeAutomotivePaintPixel(
    252,
    252,
    252,
    0.248,
    0.475,
    'ultra_red',
    'cybertruck',
    'hero_34'
  );
  assert.deepEqual([ledR, ledG, ledB], [252, 252, 252]);

  // 7. Saturated emerald green charging cable is untouched by red paint shader
  const [cableR, cableG, cableB] = shadeAutomotivePaintPixel(
    30,
    220,
    130,
    0.35,
    0.60,
    'ultra_red',
    'model_y',
    'charging_rear34'
  );
  assert.deepEqual([cableR, cableG, cableB], [30, 220, 130]);
});

test('formatChargeEta converts minutes to human-readable Georgian and English hours+minutes', () => {
  assert.equal(formatChargeEta(465, 'ka'), '7სთ 45წთ');
  assert.equal(formatChargeEta(465, 'en'), '7h 45m');
  assert.equal(formatChargeEta(120, 'ka'), '2სთ');
  assert.equal(formatChargeEta(120, 'en'), '2h');
  assert.equal(formatChargeEta(35, 'ka'), '35წთ');
  assert.equal(formatChargeEta(35, 'en'), '35m');
  assert.equal(formatChargeEta(0, 'ka'), '—');
  assert.equal(formatChargeEta(null, 'en'), '—');
});

test('sanitizeQuickControlsOrder & reorderQuickControls preserve all controls without duplicates', () => {
  const sanitized = sanitizeQuickControlsOrder(['lights', 'doors', 'unknown_cmd', 'lights']);
  assert.equal(sanitized.length, DEFAULT_QUICK_CONTROLS_ORDER.length);
  assert.equal(sanitized[0], 'lights');
  assert.equal(sanitized[1], 'doors');
  assert.equal(new Set(sanitized).size, DEFAULT_QUICK_CONTROLS_ORDER.length);

  const hazardsIndex = DEFAULT_QUICK_CONTROLS_ORDER.indexOf('hazards');
  const moved = reorderQuickControls(DEFAULT_QUICK_CONTROLS_ORDER, hazardsIndex, 0);
  assert.equal(moved[0], 'hazards');
  assert.equal(moved[1], 'doors');
  assert.equal(moved.length, DEFAULT_QUICK_CONTROLS_ORDER.length);
});

test('normalizeServerBaseUrl validates HTTPS/localhost and falls back to default', () => {
  assert.equal(normalizeServerBaseUrl(''), 'https://teslamedia.onrender.com');
  assert.equal(normalizeServerBaseUrl('https://my-drive.example.com/'), 'https://my-drive.example.com');
  assert.equal(normalizeServerBaseUrl('my-drive.example.com'), 'https://my-drive.example.com');
  assert.equal(normalizeServerBaseUrl('http://localhost:8080/'), 'http://localhost:8080');
  assert.equal(normalizeServerBaseUrl('javascript:alert(1)'), 'https://teslamedia.onrender.com');
});

test('getDriveSafetyWarnings flags frunk/trunk/chargePort only when gear === D or speed >= 3 and ignores windowsOpen', () => {
  // Parked & speed 0 -> no warning even if everything is open
  assert.deepEqual(
    getDriveSafetyWarnings({
      gear: 'P',
      speed: 0,
      frunkOpen: true,
      trunkOpen: true,
      chargePortOpen: true,
      windowsOpen: true,
    }),
    []
  );
  // Reverse at 0-2 km/h -> no warning
  assert.deepEqual(
    getDriveSafetyWarnings({
      gear: 'R',
      speed: 2,
      frunkOpen: true,
      trunkOpen: true,
      chargePortOpen: false,
      windowsOpen: true,
    }),
    []
  );
  // Drive with ONLY windowsOpen -> strictly ignored (no warning)
  assert.deepEqual(
    getDriveSafetyWarnings({
      gear: 'D',
      speed: 45,
      frunkOpen: false,
      trunkOpen: false,
      chargePortOpen: false,
      windowsOpen: true,
    }),
    []
  );
  // Drive at 0 km/h with frunk + chargePort open -> flags both
  assert.deepEqual(
    getDriveSafetyWarnings({
      gear: 'D',
      speed: 0,
      frunkOpen: true,
      trunkOpen: false,
      chargePortOpen: true,
      windowsOpen: true,
    }),
    ['frunk', 'chargePort']
  );
  // Any gear (e.g. N or R) moving >= 3 km/h with trunk open -> flags trunk
  assert.deepEqual(
    getDriveSafetyWarnings({
      gear: 'N',
      speed: 3,
      frunkOpen: false,
      trunkOpen: true,
      chargePortOpen: false,
      windowsOpen: true,
    }),
    ['trunk']
  );
  // Actively charging -> NEVER triggers Drive safety alert (even if stale gear was 'D' and charge port is open)
  assert.deepEqual(
    getDriveSafetyWarnings({
      gear: 'D',
      speed: 0,
      frunkOpen: false,
      trunkOpen: false,
      chargePortOpen: true,
      windowsOpen: false,
      charging: { state: 'Charging', powerKw: 4.0 },
    }),
    []
  );
});

test('isTirePressureLow respects per-VIN tpmsMinBar setting', () => {
  assert.equal(isTirePressureLow(2.5, 2.6), true);
  assert.equal(isTirePressureLow(2.6, 2.6), false);
  assert.equal(isTirePressureLow(2.8, 3.0), true);
  assert.equal(isTirePressureLow(2.8, 2.5), false);
  assert.equal(isTirePressureLow(null, 2.6), false);
});

test('buildRtdbJsonUrl appends ?auth={idToken} only when a Firebase Auth ID token is present', () => {
  assert.equal(
    buildRtdbJsonUrl('/sarkmmg/profile'),
    'https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia/sarkmmg/profile.json'
  );
  assert.equal(
    buildRtdbJsonUrl('sarkmmg/profile', null),
    'https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia/sarkmmg/profile.json'
  );
  assert.equal(
    buildRtdbJsonUrl('sarkmmg/profile', '   '),
    'https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia/sarkmmg/profile.json'
  );
  assert.equal(
    buildRtdbJsonUrl('/sarkmmg/vehicles/5YJ3E1EA1NF000001/telemetry', 'eyJhbGciOiJSUzI1NiJ9.abc+1/2='),
    'https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia/sarkmmg/vehicles/5YJ3E1EA1NF000001/telemetry.json?auth=eyJhbGciOiJSUzI1NiJ9.abc%2B1%2F2%3D'
  );
});

test('Web Preview rtdbClient never performs live network PUT/PATCH/DELETE calls to Firebase', async () => {
  const rtdb = await import('./rtdbClient.ts');
  let fetchCalls = 0;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = (async () => {
    fetchCalls += 1;
    throw new Error('Web Preview must never send live network requests to Firebase RTDB');
  }) as typeof fetch;

  try {
    const profileRes = await rtdb.syncRtdbProfile('sarkmmg', 'sarkmmg@gmail.com');
    assert.equal(profileRes.ok, true);
    assert.equal(profileRes.note, 'local-preview');

    const telemetryRes = await rtdb.syncRtdbVehicleTelemetry('sarkmmg', '5YJYGDEF1LF009721', {
      vin: '5YJYGDEF1LF009721',
      battery: 67,
      rangeKm: 246,
      odometerKm: 28410,
      insideTemp: 22.5,
      outsideTemp: 2.0,
      targetTemp: 22.0,
      climateOn: true,
      locked: false,
      sentry: false,
      frunkOpen: false,
      trunkOpen: false,
      chargePortOpen: false,
      windowsOpen: false,
      gear: 'P',
      speed: 0,
      charging: {
        state: 'Disconnected',
        powerKw: 0,
        minutesToFull: null,
        limit: 80,
        voltage: null,
        currentA: null,
        addedKwh: null,
      },
      tires: { fl: 2.9, fr: 2.9, rl: 2.9, rr: 2.9 },
      software: '2025.2.6',
      asleep: false,
      updatedAt: Date.now(),
    });
    assert.equal(telemetryRes.ok, true);
    assert.equal(telemetryRes.method, 'PATCH');

    const guestDel = await rtdb.deleteRtdbGuestNamespace('guest_test123');
    assert.equal(guestDel.ok, true);
    assert.equal(guestDel.method, 'DELETE');

    const nonGuestDel = await rtdb.deleteRtdbGuestNamespace('sarkmmg');
    assert.equal(nonGuestDel.ok, false);

    assert.equal(fetchCalls, 0);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('mapTeslemetryToFirebase prefers usable_battery_level and floors fractional battery levels to match Tesla UI', () => {
  const res = mapTeslemetryToFirebase(
    {
      response: {
        state: 'online',
        charge_state: {
          battery_level: 24,
          usable_battery_level: 23,
        },
      },
    },
    1733400000000
  );
  assert.equal(res.payload?.battery, 23);

  const fractional = mapTeslemetryToFirebase(
    {
      response: {
        state: 'online',
        charge_state: {
          battery_level: 23.9,
        },
      },
    },
    1733400000000
  );
  assert.equal(fractional.payload?.battery, 23);
});



