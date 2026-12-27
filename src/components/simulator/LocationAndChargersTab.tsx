import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  APIProvider,
  APILoadingStatus,
  AdvancedMarker,
  Map as GoogleMap,
  useApiLoadingStatus,
  useMap,
  useMapsLibrary,
} from '@vis.gl/react-google-maps';
import {
  AlertTriangle,
  CarFront,
  Check,
  Compass,
  ExternalLink,
  Flame,
  Loader2,
  LocateFixed,
  MapPin,
  Navigation,
  RefreshCw,
  Search,
  Star,
  User,
  Zap,
} from 'lucide-react';
import { AppLocale, STRINGS } from '../../lib/i18n';
import {
  detectGeorgianEvNetwork,
  EvConnectorCategory,
  EvNetworkId,
  EvPowerTier,
  formatConnectorShortLabel,
  formatDistanceLabel,
  GEORGIA_CHARGER_REGIONS,
  GEORGIAN_EV_NETWORKS,
  GeorgiaChargerRegion,
  haversineDistanceKm,
  isLowBatteryWarning,
  LatLngPoint,
  matchesEvChargerFilter,
  normalizeGoogleEvConnector,
  VehicleTelemetryPayload,
} from '../../lib/teslaProtocol';
import { SimulatorState } from './types';

interface LocationAndChargersTabProps {
  locale: AppLocale;
  initialMode: 'location' | 'chargers';
  telemetry: VehicleTelemetryPayload;
  simState: SimulatorState;
  onUpdateUserLocation: (point: LatLngPoint) => void;
  onToggleChargePortHeater: () => void;
}

interface EvStationItem {
  id: string;
  name: string;
  address: string;
  location: LatLngPoint;
  rating: number | null;
  ratingCount: number | null;
  connectorCount: number | null;
  connectorTypes: Exclude<EvConnectorCategory, 'all'>[];
  network: Exclude<EvNetworkId, 'all'> | null;
  maxKw: number | null;
  openNow: boolean | null;
  googleMapsURI: string | null;
  distanceFromCarKm: number;
}

interface RouteSummary {
  distanceMeters: number;
  durationMillis: number;
  mode: 'WALKING' | 'DRIVING';
  targetLabel: string;
}

const MAPS_API_KEY = (import.meta.env.VITE_GOOGLE_MAPS_API_KEY as string | undefined) ?? '';

const PLACES_EV_FIELDS = [
  'id',
  'displayName',
  'formattedAddress',
  'location',
  'rating',
  'userRatingCount',
  'evChargeOptions',
  'googleMapsURI',
  'regularOpeningHours',
];

function extractLatLng(
  loc: google.maps.LatLng | google.maps.LatLngLiteral | null | undefined
): LatLngPoint | null {
  if (!loc) return null;
  if (typeof (loc as google.maps.LatLng).lat === 'function') {
    const ll = loc as google.maps.LatLng;
    return { lat: ll.lat(), lng: ll.lng() };
  }
  const lit = loc as google.maps.LatLngLiteral;
  if (typeof lit.lat === 'number' && typeof lit.lng === 'number') {
    return { lat: lit.lat, lng: lit.lng };
  }
  return null;
}

function mapPlaceToStation(
  place: google.maps.places.Place,
  fallbackCity: string,
  vehicleLoc: LatLngPoint
): EvStationItem | null {
  const loc = extractLatLng(place.location);
  if (!loc || !place.id) return null;

  const evOpts = place.evChargeOptions;
  let maxKw: number | null = null;
  const connectorSet = new Set<Exclude<EvConnectorCategory, 'all'>>();

  if (evOpts?.connectorAggregations && evOpts.connectorAggregations.length > 0) {
    for (const agg of evOpts.connectorAggregations) {
      if (typeof agg.maxChargeRateKw === 'number') {
        maxKw = maxKw === null ? agg.maxChargeRateKw : Math.max(maxKw, agg.maxChargeRateKw);
      }
      const rawType = (agg as { type?: string }).type;
      const cat = normalizeGoogleEvConnector(rawType);
      if (cat) connectorSet.add(cat);
    }
  }

  let openNow: boolean | null = null;
  try {
    const hours = place.regularOpeningHours as
      | { isOpen?: () => boolean | undefined }
      | null
      | undefined;
    if (hours && typeof hours.isOpen === 'function') {
      const state = hours.isOpen();
      if (typeof state === 'boolean') openNow = state;
    }
  } catch {
    openNow = null;
  }

  const name = place.displayName || 'EV Charging Station';
  const address = place.formattedAddress || fallbackCity;

  return {
    id: place.id,
    name,
    address,
    location: loc,
    rating: typeof place.rating === 'number' ? place.rating : null,
    ratingCount: typeof place.userRatingCount === 'number' ? place.userRatingCount : null,
    connectorCount: typeof evOpts?.connectorCount === 'number' ? evOpts.connectorCount : null,
    connectorTypes: Array.from(connectorSet),
    network: detectGeorgianEvNetwork(name, address),
    maxKw: maxKw !== null ? Math.round(maxKw) : null,
    openNow,
    googleMapsURI: place.googleMapsURI ?? null,
    distanceFromCarKm: haversineDistanceKm(vehicleLoc, loc),
  };
}

interface MapInnerProps {
  locale: AppLocale;
  mode: 'location' | 'chargers';
  region: GeorgiaChargerRegion;
  customSearchCenter: LatLngPoint | null;
  customSearchSeq: number;
  searchKeyword: string;
  networkFilter: EvNetworkId;
  vehicleLocation: LatLngPoint;
  userLocation: LatLngPoint;
  stations: EvStationItem[];
  selectedStationId: string | null;
  routeTarget: {
    origin: LatLngPoint;
    destination: LatLngPoint;
    travelMode: 'WALKING' | 'DRIVING';
    label: string;
  } | null;
  focusTrigger: { center: LatLngPoint; zoom: number; seq: number } | null;
  retrySeq: number;
  onSelectStation: (station: EvStationItem) => void;
  onPlacesLoaded: (items: EvStationItem[], error: string | null, loading: boolean) => void;
  onRouteComputed: (summary: RouteSummary | null, loading: boolean, error: string | null) => void;
  onRequestAreaSearch: (center: LatLngPoint) => void;
}

const InnerMapController: React.FC<MapInnerProps> = ({
  locale,
  mode,
  region,
  customSearchCenter,
  customSearchSeq,
  searchKeyword,
  networkFilter,
  vehicleLocation,
  userLocation,
  stations,
  selectedStationId,
  routeTarget,
  focusTrigger,
  retrySeq,
  onSelectStation,
  onPlacesLoaded,
  onRouteComputed,
  onRequestAreaSearch,
}) => {
  const t = STRINGS[locale];
  const map = useMap();
  const placesLib = useMapsLibrary('places');
  const routesLib = useMapsLibrary('routes');
  const loadingStatus = useApiLoadingStatus();

  const [pendingAreaCenter, setPendingAreaCenter] = useState<LatLngPoint | null>(null);
  const lastSearchCenterRef = useRef<LatLngPoint>(region.center);

  // Store callback props in refs so useEffect depends strictly on primitives
  const onPlacesLoadedRef = useRef(onPlacesLoaded);
  const onRouteComputedRef = useRef(onRouteComputed);
  const vehicleLocRef = useRef(vehicleLocation);
  const regionRef = useRef(region);
  const customCenterRef = useRef(customSearchCenter);

  useEffect(() => {
    onPlacesLoadedRef.current = onPlacesLoaded;
    onRouteComputedRef.current = onRouteComputed;
    vehicleLocRef.current = vehicleLocation;
    regionRef.current = region;
    customCenterRef.current = customSearchCenter;
  });

  // Imperative polyline storage + deduplication refs
  const polylinesRef = useRef<google.maps.Polyline[]>([]);
  const lastPlacesKeyRef = useRef<string | null>(null);
  const inFlightPlacesRef = useRef<{ key: string; promise: Promise<EvStationItem[]> } | null>(null);
  const lastRouteKeyRef = useRef<string | null>(null);
  const inFlightRouteRef = useRef<{
    key: string;
    promise: ReturnType<typeof google.maps.routes.Route.computeRoutes>;
  } | null>(null);

  // Focus camera imperatively when requested
  const focusSeq = focusTrigger?.seq ?? 0;
  const focusLat = focusTrigger?.center.lat ?? region.center.lat;
  const focusLng = focusTrigger?.center.lng ?? region.center.lng;
  const focusZoom = focusTrigger?.zoom ?? region.zoom;

  useEffect(() => {
    if (!map || focusSeq === 0) return;
    map.panTo({ lat: focusLat, lng: focusLng });
    map.setZoom(focusZoom);
  }, [map, focusSeq, focusLat, focusLng, focusZoom]);

  const didFitLocationRef = useRef(false);
  // Fit both Car and User when switching into Location mode (do not override subsequent GPS focus)
  useEffect(() => {
    if (!map || mode !== 'location') {
      didFitLocationRef.current = false;
      return;
    }
    if (didFitLocationRef.current) return;
    didFitLocationRef.current = true;
    const bounds = new google.maps.LatLngBounds();
    bounds.extend(vehicleLocation);
    bounds.extend(userLocation);
    map.fitBounds(bounds, { top: 44, bottom: 44, left: 44, right: 44 });
  }, [map, mode, vehicleLocation.lat, vehicleLocation.lng, userLocation.lat, userLocation.lng]);

  // Show "Search this area" button when user pans the map away in Chargers mode
  useEffect(() => {
    if (!map || mode !== 'chargers') {
      setPendingAreaCenter(null);
      return;
    }
    const listener = map.addListener('dragend', () => {
      const center = map.getCenter();
      if (!center) return;
      const nextPt = { lat: center.lat(), lng: center.lng() };
      const driftKm = haversineDistanceKm(lastSearchCenterRef.current, nextPt);
      if (driftKm >= 1.5) {
        setPendingAreaCenter(nextPt);
      }
    });
    return () => {
      listener.remove();
    };
  }, [map, mode]);

  // Fetch comprehensive live EV charging stations in Georgia via Places API (New):
  // Runs parallel multi-zone searchNearby (covering Tbilisi + Tskneti / Tskneti Highway / suburbs)
  // plus Georgian EV network & keyword searchByText queries, deduplicated by place.id.
  const regionId = region.id;
  const customCenterKey = customSearchCenter
    ? `${customSearchCenter.lat.toFixed(3)},${customSearchCenter.lng.toFixed(3)}:${customSearchSeq}`
    : 'region';
  const normalizedKeyword = searchKeyword.trim().toLowerCase();

  useEffect(() => {
    if (mode !== 'chargers' || !placesLib) return;

    const requestKey = `ev-chargers-v3:${regionId}:${customCenterKey}:${normalizedKeyword}:${networkFilter}:${retrySeq}`;
    if (lastPlacesKeyRef.current === requestKey) return;

    let cancelled = false;
    const activeRegion = regionRef.current;
    const activeCenter = customCenterRef.current ?? activeRegion.center;
    lastSearchCenterRef.current = activeCenter;
    setPendingAreaCenter(null);

    if (map && !customCenterRef.current && !normalizedKeyword) {
      map.panTo(activeRegion.center);
      map.setZoom(activeRegion.zoom);
    }

    onPlacesLoadedRef.current([], null, true);

    const runMultiQuerySearch = async (): Promise<EvStationItem[]> => {
      const tasks: Promise<{ places?: google.maps.places.Place[] }>[] = [];
      const activeNetworkInfo =
        networkFilter !== 'all'
          ? GEORGIAN_EV_NETWORKS.find((n) => n.id === networkFilter) ?? null
          : null;

      if (normalizedKeyword) {
        // Explicit user keyword search (e.g. "Da-tene", "წყნეთი", "E-Space", "Martev", "GB/T")
        tasks.push(
          placesLib.Place.searchByText({
            textQuery: `${searchKeyword.trim()} EV charging station Georgia`,
            fields: PLACES_EV_FIELDS,
            locationBias: { center: activeCenter, radius: 50000 },
            maxResultCount: 20,
          }),
          placesLib.Place.searchByText({
            textQuery: `${searchKeyword.trim()} დამტენი საქართველო`,
            fields: PLACES_EV_FIELDS,
            locationBias: { center: activeCenter, radius: 50000 },
            maxResultCount: 20,
          })
        );
      } else if (activeNetworkInfo) {
        // Targeted live query for selected Georgian EV network across the active region
        tasks.push(
          placesLib.Place.searchByText({
            textQuery: `${activeNetworkInfo.searchQuery} ${activeRegion.queryCity}`,
            fields: PLACES_EV_FIELDS,
            locationBias: { center: activeCenter, radius: 50000 },
            maxResultCount: 20,
          }),
          placesLib.Place.searchByText({
            textQuery: activeNetworkInfo.searchQuery,
            fields: PLACES_EV_FIELDS,
            locationBias: { center: activeCenter, radius: 50000 },
            maxResultCount: 20,
          })
        );
      } else {
        // Primary region text + nearby search
        const textQuery = customCenterRef.current
          ? 'EV charging station Georgia'
          : `EV charging station ${activeRegion.queryCity}`;

        tasks.push(
          placesLib.Place.searchByText({
            textQuery,
            includedType: 'electric_vehicle_charging_station',
            fields: PLACES_EV_FIELDS,
            locationBias: { center: activeCenter, radius: 40000 },
            maxResultCount: 20,
          })
        );

        // Broad Georgian network query WITHOUT strict includedType so Da-tene, E-Space, Martev,
        // Charger+, EcoCars, Electrify indexed under parking/gas/establishment are captured live
        tasks.push(
          placesLib.Place.searchByText({
            textQuery: `E-Space Da-tene Martev EcoCars Charger+ EV charger ${activeRegion.queryCity}`,
            fields: PLACES_EV_FIELDS,
            locationBias: { center: activeCenter, radius: 35000 },
            maxResultCount: 20,
          })
        );

        if (typeof placesLib.Place.searchNearby === 'function') {
          tasks.push(
            placesLib.Place.searchNearby({
              includedTypes: ['electric_vehicle_charging_station'],
              fields: PLACES_EV_FIELDS,
              locationRestriction: { center: activeCenter, radius: 22000 },
              maxResultCount: 20,
            })
          );

          // Multi-zone nearby coverage (Tskneti / Tskneti Highway / Bagebi, Saburtalo / Dighomi, East Tbilisi)
          if (!customCenterRef.current && activeRegion.extraCenters?.length) {
            for (const subCenter of activeRegion.extraCenters) {
              tasks.push(
                placesLib.Place.searchNearby({
                  includedTypes: ['electric_vehicle_charging_station'],
                  fields: PLACES_EV_FIELDS,
                  locationRestriction: { center: subCenter, radius: 12000 },
                  maxResultCount: 20,
                })
              );
            }
          }
        }

        // Dedicated Tskneti & Tskneti Highway + Da-tene live text discovery for Tbilisi / Tskneti
        if (!customCenterRef.current && (activeRegion.id === 'tbilisi' || activeRegion.id === 'tskneti')) {
          tasks.push(
            placesLib.Place.searchByText({
              textQuery: 'Da-tene EV charging station Tskneti Bagebi Tbilisi Georgia',
              fields: PLACES_EV_FIELDS,
              locationBias: { center: { lat: 41.6945, lng: 44.7145 }, radius: 18000 },
              maxResultCount: 20,
            })
          );
        }
      }

      const settled = await Promise.allSettled(tasks);
      const mergedById = new Map<string, EvStationItem>();
      let firstError: unknown = null;

      for (const result of settled) {
        if (result.status === 'fulfilled') {
          const list = result.value?.places ?? [];
          for (const place of list) {
            const mapped = mapPlaceToStation(place, activeRegion.queryCity, vehicleLocRef.current);
            if (mapped && !mergedById.has(mapped.id)) {
              mergedById.set(mapped.id, mapped);
            }
          }
        } else if (!firstError) {
          firstError = result.reason;
        }
      }

      if (mergedById.size === 0 && firstError) {
        throw firstError;
      }

      // Sort by proximity to the actively selected city/suburb or panned map center
      // (so selecting Tskneti puts Tskneti & Tskneti Highway chargers right at the top!)
      const sortAnchor = activeRegion.id === 'tbilisi' && !customCenterRef.current
        ? vehicleLocRef.current
        : activeCenter;
      return Array.from(mergedById.values()).sort(
        (a, b) =>
          haversineDistanceKm(sortAnchor, a.location) -
          haversineDistanceKm(sortAnchor, b.location)
      );
    };

    const reusesInFlight = inFlightPlacesRef.current?.key === requestKey;
    const promise = reusesInFlight ? inFlightPlacesRef.current!.promise : runMultiQuerySearch();

    if (!reusesInFlight) {
      inFlightPlacesRef.current = { key: requestKey, promise };
    }

    promise
      .then((mapped) => {
        if (cancelled) return;
        if (inFlightPlacesRef.current?.key === requestKey) {
          inFlightPlacesRef.current = null;
        }
        lastPlacesKeyRef.current = requestKey;
        onPlacesLoadedRef.current(mapped, null, false);

        if (map && mapped.length > 0 && !customCenterRef.current) {
          const bounds = new google.maps.LatLngBounds();
          mapped.slice(0, 12).forEach((s) => bounds.extend(s.location));
          map.fitBounds(bounds, { top: 36, bottom: 36, left: 36, right: 36 });
        }
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        if (inFlightPlacesRef.current?.key === requestKey) {
          inFlightPlacesRef.current = null;
        }
        // Latch request key on failure so we never auto-retry failed Places SDK requests
        lastPlacesKeyRef.current = requestKey;
        const msg = err instanceof Error ? err.message : 'Unable to query Places API.';
        onPlacesLoadedRef.current([], msg, false);
      });

    return () => {
      cancelled = true;
    };
  }, [mode, regionId, customCenterKey, normalizedKeyword, networkFilter, retrySeq, placesLib, map]);

  // Modern Routes API computation using routesLib.Route.computeRoutes
  const routeOriginKey = routeTarget
    ? `${routeTarget.origin.lat.toFixed(5)},${routeTarget.origin.lng.toFixed(5)}`
    : '';
  const routeDestKey = routeTarget
    ? `${routeTarget.destination.lat.toFixed(5)},${routeTarget.destination.lng.toFixed(5)}`
    : '';
  const routeTravelMode = routeTarget?.travelMode ?? 'DRIVING';
  const routeLabel = routeTarget?.label ?? '';

  const routeTargetRef = useRef(routeTarget);
  useEffect(() => {
    routeTargetRef.current = routeTarget;
  });

  useEffect(() => {
    if (!routeOriginKey || !routeDestKey) {
      polylinesRef.current.forEach((p) => p.setMap(null));
      polylinesRef.current = [];
      lastRouteKeyRef.current = null;
      inFlightRouteRef.current = null;
      onRouteComputedRef.current(null, false, null);
      return;
    }

    if (!routesLib || !map || !routeTargetRef.current) return;

    const requestKey = `${routeOriginKey}->${routeDestKey}:${routeTravelMode}`;
    if (lastRouteKeyRef.current === requestKey) {
      polylinesRef.current.forEach((p) => {
        if (p.getMap() !== map) p.setMap(map);
      });
      return;
    }

    let cancelled = false;
    const reusesInFlight = inFlightRouteRef.current?.key === requestKey;
    let activePromise: ReturnType<typeof google.maps.routes.Route.computeRoutes>;

    if (reusesInFlight && inFlightRouteRef.current) {
      activePromise = inFlightRouteRef.current.promise;
    } else {
      polylinesRef.current.forEach((p) => p.setMap(null));
      polylinesRef.current = [];
      lastRouteKeyRef.current = null;

      const req: google.maps.routes.ComputeRoutesRequest = {
        origin: {
          lat: routeTargetRef.current.origin.lat,
          lng: routeTargetRef.current.origin.lng,
        },
        destination: {
          lat: routeTargetRef.current.destination.lat,
          lng: routeTargetRef.current.destination.lng,
        },
        travelMode: routeTravelMode,
        fields: ['path', 'distanceMeters', 'durationMillis', 'viewport'],
      };
      activePromise = routesLib.Route.computeRoutes(req);
      inFlightRouteRef.current = { key: requestKey, promise: activePromise };
    }

    onRouteComputedRef.current(null, true, null);

    activePromise
      .then(({ routes }) => {
        if (cancelled) return;
        if (inFlightRouteRef.current?.key === requestKey) {
          inFlightRouteRef.current = null;
        }
        lastRouteKeyRef.current = requestKey;

        if (!routes || routes.length === 0) {
          onRouteComputedRef.current(null, false, 'No route found.');
          return;
        }

        const primary = routes[0];
        const polylines = primary.createPolylines();
        polylines.forEach((pl: google.maps.Polyline) => {
          pl.setOptions({
            strokeColor: routeTravelMode === 'WALKING' ? '#38bdf8' : '#10b981',
            strokeWeight: 5,
            strokeOpacity: 0.92,
          });
          pl.setMap(map);
        });
        polylinesRef.current = polylines;

        if (primary.viewport) {
          map.fitBounds(primary.viewport, { top: 36, bottom: 36, left: 36, right: 36 });
        }

        onRouteComputedRef.current(
          {
            distanceMeters: primary.distanceMeters ?? 0,
            durationMillis: primary.durationMillis ?? 0,
            mode: routeTravelMode,
            targetLabel: routeLabel,
          },
          false,
          null
        );
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        if (inFlightRouteRef.current?.key === requestKey) {
          inFlightRouteRef.current = null;
        }
        lastRouteKeyRef.current = requestKey;
        onRouteComputedRef.current(
          null,
          false,
          err instanceof Error ? err.message : 'Failed to compute route.'
        );
      });

    return () => {
      cancelled = true;
    };
  }, [routesLib, map, routeOriginKey, routeDestKey, routeTravelMode, routeLabel]);

  // Clean up polylines on unmount
  useEffect(() => {
    return () => {
      polylinesRef.current.forEach((p) => p.setMap(null));
      polylinesRef.current = [];
    };
  }, []);

  if (loadingStatus === APILoadingStatus.FAILED || loadingStatus === APILoadingStatus.AUTH_FAILURE) {
    return (
      <div className="h-[256px] w-full flex flex-col items-center justify-center bg-[#0d0d11] p-4 text-center space-y-2">
        <AlertTriangle className="w-6 h-6 text-amber-400" />
        <p className="text-xs font-semibold text-zinc-200">Google Maps SDK error</p>
      </div>
    );
  }

  return (
    <div className="relative h-[256px] w-full bg-[#0d0d11]">
      <GoogleMap
        defaultCenter={region.center}
        defaultZoom={region.zoom}
        mapId="DEMO_MAP_ID"
        colorScheme="DARK"
        internalUsageAttributionIds={['gmp_mcp_codeassist_v1_aistudio']}
        gestureHandling="greedy"
        disableDefaultUI={true}
        style={{ width: '100%', height: '100%' }}
      >
        {/* Vehicle Parked AdvancedMarker */}
        <AdvancedMarker position={vehicleLocation} title={t.vehiclePinLabel} zIndex={30}>
          <div className="relative flex flex-col items-center">
            <span className="h-9 w-9 rounded-full border-2 border-red-300 bg-red-600 text-white shadow-[0_0_18px_rgba(220,38,38,0.75)] flex items-center justify-center">
              <CarFront className="w-4 h-4" />
            </span>
            <span className="mt-0.5 rounded-md bg-black/85 border border-red-500/60 px-1.5 py-0.5 text-[9px] font-bold text-white whitespace-nowrap shadow">
              {t.vehiclePinLabel}
            </span>
          </div>
        </AdvancedMarker>

        {/* User GPS Location AdvancedMarker */}
        <AdvancedMarker position={userLocation} title={t.userPinLabel} zIndex={25}>
          <div className="relative flex flex-col items-center">
            <span className="relative flex h-8 w-8 items-center justify-center">
              <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-sky-400 opacity-50" />
              <span className="relative h-7 w-7 rounded-full border-2 border-white bg-sky-500 text-white shadow-[0_0_14px_rgba(56,189,248,0.8)] flex items-center justify-center">
                <User className="w-3.5 h-3.5" />
              </span>
            </span>
          </div>
        </AdvancedMarker>

        {/* Live Filtered Georgia EV Charger AdvancedMarkers */}
        {mode === 'chargers' &&
          stations.map((station) => {
            const selected = station.id === selectedStationId;
            return (
              <AdvancedMarker
                key={station.id}
                position={station.location}
                title={station.name}
                zIndex={selected ? 40 : 15}
                onClick={() => onSelectStation(station)}
              >
                <div
                  className={`flex items-center gap-1 rounded-full border px-2 py-1 shadow-lg transition-transform ${
                    selected
                      ? 'scale-110 border-white bg-emerald-500 text-zinc-950 font-bold shadow-[0_0_18px_rgba(16,185,129,0.75)]'
                      : 'border-emerald-400/80 bg-[#0d1614]/95 text-emerald-300 hover:scale-105'
                  }`}
                >
                  <Zap className="w-3 h-3 shrink-0" />
                  <span className="text-[10px] font-mono tabular-nums">
                    {station.maxKw ? `${station.maxKw}kW` : 'EV'}
                  </span>
                </div>
              </AdvancedMarker>
            );
          })}
      </GoogleMap>

      {/* Floating "Search this area" button when user pans the map */}
      {mode === 'chargers' && pendingAreaCenter && (
        <button
          type="button"
          onClick={() => {
            const target = pendingAreaCenter;
            setPendingAreaCenter(null);
            onRequestAreaSearch(target);
          }}
          className="absolute top-2.5 left-1/2 -translate-x-1/2 z-20 inline-flex items-center gap-1.5 rounded-full border border-emerald-400/70 bg-black/85 px-3 py-1.5 text-[11px] font-semibold text-emerald-200 shadow-xl backdrop-blur-md hover:bg-emerald-950/90 transition-all"
        >
          <Search className="w-3 h-3 text-emerald-400" />
          <span>{t.searchThisArea}</span>
        </button>
      )}
    </div>
  );
};

export const LocationAndChargersTab: React.FC<LocationAndChargersTabProps> = ({
  locale,
  initialMode,
  telemetry,
  simState,
  onUpdateUserLocation,
  onToggleChargePortHeater,
}) => {
  const t = STRINGS[locale];
  const [mode, setMode] = useState<'location' | 'chargers'>(initialMode);
  const [regionId, setRegionId] = useState<string>('tbilisi');
  const [customSearchCenter, setCustomSearchCenter] = useState<LatLngPoint | null>(null);
  const [customSearchSeq, setCustomSearchSeq] = useState(0);

  const [connectorFilter, setConnectorFilter] = useState<EvConnectorCategory>('all');
  const [powerFilter, setPowerFilter] = useState<EvPowerTier>('all');
  const [networkFilter, setNetworkFilter] = useState<EvNetworkId>('all');
  const [searchInput, setSearchInput] = useState('');
  const [submittedSearch, setSubmittedSearch] = useState('');

  const [stations, setStations] = useState<EvStationItem[]>([]);
  const [placesLoading, setPlacesLoading] = useState(false);
  const [placesError, setPlacesError] = useState<string | null>(null);
  const [selectedStationId, setSelectedStationId] = useState<string | null>(null);
  const [gpsLoading, setGpsLoading] = useState(false);
  const [gpsStatus, setGpsStatus] = useState<string | null>(null);
  const [retrySeq, setRetrySeq] = useState(0);

  const [focusTrigger, setFocusTrigger] = useState<{
    center: LatLngPoint;
    zoom: number;
    seq: number;
  } | null>(null);

  const [routeTarget, setRouteTarget] = useState<{
    origin: LatLngPoint;
    destination: LatLngPoint;
    travelMode: 'WALKING' | 'DRIVING';
    label: string;
  } | null>(null);
  const [routeSummary, setRouteSummary] = useState<RouteSummary | null>(null);
  const [routeLoading, setRouteLoading] = useState(false);
  const [routeError, setRouteError] = useState<string | null>(null);

  useEffect(() => {
    setMode(initialMode);
  }, [initialMode]);

  const activeRegion = useMemo(
    () => GEORGIA_CHARGER_REGIONS.find((r) => r.id === regionId) ?? GEORGIA_CHARGER_REGIONS[0],
    [regionId]
  );

  const filteredStations = useMemo(
    () =>
      stations.filter((s) =>
        matchesEvChargerFilter(
          s,
          connectorFilter,
          powerFilter,
          // When a network chip triggered a dedicated live network search, show all returned results for that network
          submittedSearch ? 'all' : networkFilter
        )
      ),
    [stations, connectorFilter, powerFilter, networkFilter, submittedSearch]
  );

  const distanceBetweenUserAndCar = useMemo(
    () => haversineDistanceKm(simState.userLocation, simState.vehicleLocation),
    [simState.userLocation, simState.vehicleLocation]
  );

  const lowBattery = isLowBatteryWarning(telemetry.battery);

  const handlePlacesLoaded = useCallback(
    (items: EvStationItem[], error: string | null, loading: boolean) => {
      setStations(items);
      setPlacesError(error);
      setPlacesLoading(loading);
    },
    []
  );

  const handleRouteComputed = useCallback(
    (summary: RouteSummary | null, loading: boolean, error: string | null) => {
      setRouteSummary(summary);
      setRouteLoading(loading);
      setRouteError(error);
    },
    []
  );

  const handleSelectStation = useCallback((station: EvStationItem) => {
    setSelectedStationId(station.id);
    setFocusTrigger((prev) => ({
      center: station.location,
      zoom: 14,
      seq: (prev?.seq ?? 0) + 1,
    }));
  }, []);

  const handleRequestAreaSearch = useCallback((center: LatLngPoint) => {
    setCustomSearchCenter(center);
    setCustomSearchSeq((n) => n + 1);
    setSelectedStationId(null);
  }, []);

  const handleRequestBrowserGps = () => {
    if (!navigator.geolocation) {
      setGpsStatus(locale === 'ka' ? 'ბრაუზერს არ აქვს GPS წვდომა' : 'Geolocation unavailable');
      return;
    }
    setGpsLoading(true);
    setGpsStatus(null);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const nextPt = { lat: pos.coords.latitude, lng: pos.coords.longitude };
        onUpdateUserLocation(nextPt);
        setFocusTrigger((prev) => ({
          center: nextPt,
          zoom: 15,
          seq: (prev?.seq ?? 0) + 1,
        }));
        setGpsLoading(false);
      },
      () => {
        setGpsStatus(
          locale === 'ka'
            ? 'GPS წვდომა უარყოფილია — ნაჩვენებია თბილისის სიმულაცია'
            : 'GPS permission declined — showing Tbilisi simulator pin'
        );
        setGpsLoading(false);
      },
      { enableHighAccuracy: true, timeout: 6000 }
    );
  };

  const connectorOptions: { id: EvConnectorCategory; label: string }[] = [
    { id: 'all', label: t.filterAll },
    { id: 'ccs2', label: 'CCS2' },
    { id: 'ccs1', label: 'CCS1' },
    { id: 'gbt', label: 'GB/T' },
    { id: 'type2', label: 'Type 2' },
    { id: 'type1', label: 'Type 1' },
    { id: 'tesla', label: 'Tesla' },
    { id: 'chademo', label: 'CHAdeMO' },
  ];

  const powerOptions: { id: EvPowerTier; label: string }[] = [
    { id: 'all', label: t.filterAll },
    { id: 'ac', label: t.filterAc22 },
    { id: 'fast50', label: t.filterFast50 },
    { id: 'ultra100', label: t.filterUltra100 },
  ];

  const isRoutingToCharger = routeTarget?.travelMode === 'DRIVING';

  return (
    <div className="space-y-3">
      {/* Mode Switcher: Live Location (Car & Me) vs Georgia EV Chargers */}
      <div className="grid grid-cols-2 gap-1 rounded-2xl border border-zinc-800 bg-[#121216] p-1">
        <button
          type="button"
          onClick={() => {
            setMode('location');
            setRouteTarget(null);
          }}
          className={`min-h-[38px] rounded-xl px-2.5 py-1.5 text-xs font-semibold flex items-center justify-center gap-1.5 transition-all ${
            mode === 'location'
              ? 'bg-red-600 text-white shadow'
              : 'text-zinc-400 hover:text-zinc-200'
          }`}
        >
          <Compass className="w-3.5 h-3.5" />
          <span className="truncate">{t.modeLocation}</span>
        </button>

        <button
          type="button"
          onClick={() => {
            setMode('chargers');
            setRouteTarget(null);
          }}
          className={`min-h-[38px] rounded-xl px-2.5 py-1.5 text-xs font-semibold flex items-center justify-center gap-1.5 transition-all ${
            mode === 'chargers'
              ? 'bg-emerald-600 text-white shadow'
              : 'text-zinc-400 hover:text-zinc-200'
          }`}
        >
          <Zap className="w-3.5 h-3.5" />
          <span className="truncate">{t.modeChargers}</span>
        </button>
      </div>

      {/* Low Battery Reminder Banner inside Map Screen */}
      {lowBattery && mode === 'location' && (
        <button
          type="button"
          onClick={() => setMode('chargers')}
          className="w-full rounded-xl border border-red-500/60 bg-red-950/50 px-3 py-2 flex items-center justify-between gap-2 text-left hover:bg-red-950/70 transition-colors"
        >
          <div className="flex items-center gap-2 min-w-0">
            <AlertTriangle className="w-4 h-4 text-red-400 shrink-0" />
            <span className="text-[11px] font-semibold text-red-200 truncate">
              {t.lowBatteryTitle} · {t.findChargersBtn}
            </span>
          </div>
          <Zap className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
        </button>
      )}

      {/* Live Search Input + Georgia City Filter Chips when in Chargers Mode */}
      {mode === 'chargers' && (
        <div className="space-y-2">
          <form
            onSubmit={(e) => {
              e.preventDefault();
              setSubmittedSearch(searchInput.trim());
              setNetworkFilter('all');
              setSelectedStationId(null);
            }}
            className="flex items-center gap-1.5 rounded-2xl border border-zinc-800 bg-[#121216] px-2.5 py-1.5 focus-within:border-emerald-500/70 transition-colors"
          >
            <Search className="w-3.5 h-3.5 text-zinc-400 shrink-0" />
            <input
              type="text"
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              placeholder={t.chargerSearchPlaceholder}
              aria-label={t.chargerSearchPlaceholder}
              className="flex-1 min-w-0 bg-transparent text-[11.5px] text-zinc-100 placeholder:text-zinc-500 outline-none"
            />
            {(searchInput || submittedSearch) && (
              <button
                type="button"
                onClick={() => {
                  setSearchInput('');
                  setSubmittedSearch('');
                }}
                className="rounded-md px-1.5 py-0.5 text-[10px] font-semibold text-zinc-400 hover:text-zinc-200"
              >
                ✕
              </button>
            )}
            <button
              type="submit"
              className="shrink-0 rounded-xl bg-emerald-600 hover:bg-emerald-700 px-2.5 py-1 text-[10.5px] font-semibold text-white transition-colors"
            >
              {locale === 'ka' ? 'ძებნა' : 'Go'}
            </button>
          </form>

          <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5 no-scrollbar">
            {GEORGIA_CHARGER_REGIONS.map((reg) => {
              const active = reg.id === regionId && !customSearchCenter && !submittedSearch;
              return (
                <button
                  key={reg.id}
                  type="button"
                  onClick={() => {
                    setRegionId(reg.id);
                    setCustomSearchCenter(null);
                    setSubmittedSearch('');
                    setSearchInput('');
                    setSelectedStationId(null);
                    setRouteTarget(null);
                  }}
                  className={`shrink-0 rounded-full border px-3 py-1.5 text-[11px] font-semibold transition-all ${
                    active
                      ? 'border-emerald-400 bg-emerald-600/25 text-emerald-200'
                      : 'border-zinc-800 bg-[#121216] text-zinc-400 hover:border-zinc-600 hover:text-zinc-200'
                  }`}
                >
                  {locale === 'ka' ? reg.nameKa : reg.nameEn}
                </button>
              );
            })}
          </div>
        </div>
      )}

      {/* Live Google Map Stage */}
      <div className="overflow-hidden rounded-[22px] border border-zinc-800/90 bg-[#0d0d11] shadow-xl">
        {MAPS_API_KEY ? (
          <APIProvider apiKey={MAPS_API_KEY} language={locale} region="GE">
            <InnerMapController
              locale={locale}
              mode={mode}
              region={activeRegion}
              customSearchCenter={customSearchCenter}
              customSearchSeq={customSearchSeq}
              searchKeyword={submittedSearch}
              networkFilter={networkFilter}
              vehicleLocation={simState.vehicleLocation}
              userLocation={simState.userLocation}
              stations={filteredStations}
              selectedStationId={selectedStationId}
              routeTarget={routeTarget}
              focusTrigger={focusTrigger}
              retrySeq={retrySeq}
              onSelectStation={handleSelectStation}
              onPlacesLoaded={handlePlacesLoaded}
              onRouteComputed={handleRouteComputed}
              onRequestAreaSearch={handleRequestAreaSearch}
            />
          </APIProvider>
        ) : (
          <div className="h-[256px] w-full flex flex-col items-center justify-center p-4 text-center space-y-2">
            <MapPin className="w-6 h-6 text-zinc-500" />
            <p className="text-xs text-zinc-400">
              VITE_GOOGLE_MAPS_API_KEY is not configured.
            </p>
          </div>
        )}

        {/* Active Route ETA Bar + Proactive Charge Port Heater Prompt when routing to a charger */}
        {(routeLoading || routeSummary || routeError || isRoutingToCharger) && (
          <div className="border-t border-zinc-800 bg-[#121216] px-3 py-2.5 space-y-2 text-[11px]">
            <div className="flex items-center justify-between gap-2">
              {routeLoading ? (
                <span className="inline-flex items-center gap-1.5 text-zinc-300">
                  <Loader2 className="w-3.5 h-3.5 animate-spin text-emerald-400" />
                  <span>{locale === 'ka' ? 'მარშრუტის გამოთვლა...' : 'Computing route...'}</span>
                </span>
              ) : routeError ? (
                <span role="alert" className="text-amber-300 truncate">{routeError}</span>
              ) : routeSummary ? (
                <div className="min-w-0">
                  <p className="font-semibold text-zinc-100 truncate">{routeSummary.targetLabel}</p>
                  <p className="text-[10px] font-mono text-emerald-400 tabular-nums">
                    {routeSummary.mode === 'WALKING' ? t.etaWalk : t.etaDrive} ·{' '}
                    {formatDistanceLabel(routeSummary.distanceMeters / 1000, locale)} ·{' '}
                    {Math.max(1, Math.round(routeSummary.durationMillis / 60000))} min
                  </p>
                </div>
              ) : routeTarget ? (
                <p className="font-semibold text-zinc-100 truncate">{routeTarget.label}</p>
              ) : null}

              {routeTarget && (
                <button
                  type="button"
                  aria-label="Clear route"
                  onClick={() => setRouteTarget(null)}
                  className="h-6 w-6 rounded-lg bg-zinc-800/80 text-zinc-400 hover:text-zinc-100 flex items-center justify-center shrink-0"
                >
                  ×
                </button>
              )}
            </div>

            {/* Smart Charge Port Heater Preconditioning Prompt when driving to an EV charger */}
            {isRoutingToCharger && (
              <div
                className={`rounded-xl border p-2.5 flex items-center justify-between gap-2.5 transition-all ${
                  simState.chargePortHeaterOn
                    ? 'border-orange-500/60 bg-orange-950/35'
                    : 'border-amber-500/45 bg-amber-950/25'
                }`}
              >
                <div className="flex items-start gap-2 min-w-0">
                  <span
                    className={`mt-0.5 h-7 w-7 rounded-lg flex items-center justify-center shrink-0 ${
                      simState.chargePortHeaterOn
                        ? 'bg-orange-500/25 text-orange-300'
                        : 'bg-amber-500/20 text-amber-300'
                    }`}
                  >
                    <Flame className="w-3.5 h-3.5" />
                  </span>
                  <div className="min-w-0">
                    <p className="text-[11px] font-semibold text-zinc-100 leading-tight">
                      {simState.chargePortHeaterOn
                        ? t.portHeaterActiveBadge
                        : t.portHeaterPromptTitle}
                    </p>
                    <p className="text-[10px] text-zinc-400 leading-snug mt-0.5">
                      {t.portHeaterPromptDesc}
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={onToggleChargePortHeater}
                  className={`shrink-0 min-h-[32px] rounded-lg px-2.5 py-1 text-[10.5px] font-semibold flex items-center gap-1 transition-all active:scale-95 ${
                    simState.chargePortHeaterOn
                      ? 'border border-orange-400/60 bg-orange-500/20 text-orange-200'
                      : 'bg-orange-500 hover:bg-orange-600 text-zinc-950'
                  }`}
                >
                  {simState.chargePortHeaterOn && <Check className="w-3 h-3" />}
                  <span>
                    {simState.chargePortHeaterOn ? t.overheatOn : t.portHeaterEnableNow}
                  </span>
                </button>
              </div>
            )}
          </div>
        )}
      </div>

      {/* Mode 1: Vehicle & User Location Panel */}
      {mode === 'location' && (
        <div className="space-y-2.5">
          <div className="grid grid-cols-2 gap-2">
            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-1">
              <div className="flex items-center gap-1.5 text-[10px] text-zinc-400">
                <span className="h-2 w-2 rounded-full bg-red-500" />
                <span className="truncate">{t.vehiclePinLabel}</span>
              </div>
              <p className="text-xs font-mono font-bold text-zinc-100 tabular-nums">
                {simState.vehicleLocation.lat.toFixed(4)}, {simState.vehicleLocation.lng.toFixed(4)}
              </p>
              <p className="text-[10px] text-zinc-500 truncate">{t.parkedAt}</p>
            </div>

            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-3 space-y-1">
              <div className="flex items-center gap-1.5 text-[10px] text-zinc-400">
                <span className="h-2 w-2 rounded-full bg-sky-400" />
                <span className="truncate">{t.distanceToCar}</span>
              </div>
              <p className="text-base font-mono font-bold text-sky-300 tabular-nums">
                {formatDistanceLabel(distanceBetweenUserAndCar, locale)}
              </p>
              <p className="text-[10px] text-zinc-500 truncate">{t.userPinLabel}</p>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-1.5">
            <button
              type="button"
              onClick={() =>
                setFocusTrigger((prev) => ({
                  center: simState.vehicleLocation,
                  zoom: 16,
                  seq: (prev?.seq ?? 0) + 1,
                }))
              }
              className="min-h-[40px] rounded-xl border border-zinc-800 bg-[#141418] px-2 text-[11px] font-semibold text-zinc-200 hover:border-red-500/70 flex items-center justify-center gap-1 transition-colors"
            >
              <CarFront className="w-3.5 h-3.5 text-red-400" />
              <span className="truncate">{t.recenterCar}</span>
            </button>

            <button
              type="button"
              onClick={handleRequestBrowserGps}
              disabled={gpsLoading}
              className="min-h-[40px] rounded-xl border border-zinc-800 bg-[#141418] px-2 text-[11px] font-semibold text-zinc-200 hover:border-sky-500/70 flex items-center justify-center gap-1 transition-colors"
            >
              {gpsLoading ? (
                <Loader2 className="w-3.5 h-3.5 animate-spin text-sky-400" />
              ) : (
                <LocateFixed className="w-3.5 h-3.5 text-sky-400" />
              )}
              <span className="truncate">{t.recenterMe}</span>
            </button>

            <button
              type="button"
              onClick={() =>
                setRouteTarget({
                  origin: simState.userLocation,
                  destination: simState.vehicleLocation,
                  travelMode: 'WALKING',
                  label: t.routeToCar,
                })
              }
              className="min-h-[40px] rounded-xl bg-red-600 hover:bg-red-700 px-2 text-[11px] font-semibold text-white flex items-center justify-center gap-1 transition-colors"
            >
              <Navigation className="w-3.5 h-3.5" />
              <span className="truncate">{t.routeToCharger}</span>
            </button>
          </div>

          {gpsStatus && <p className="text-[10px] text-zinc-400 px-1">{gpsStatus}</p>}

          {/* Quick jump to Georgia EV Chargers */}
          <button
            type="button"
            onClick={() => setMode('chargers')}
            className="w-full min-h-[44px] rounded-2xl border border-emerald-500/40 bg-emerald-950/30 px-3.5 py-2.5 flex items-center justify-between text-xs font-semibold text-emerald-200 hover:border-emerald-400/70 transition-colors"
          >
            <span className="flex items-center gap-2">
              <Zap className="w-4 h-4 text-emerald-400" />
              <span>{t.georgiaChargersTitle}</span>
            </span>
            <span className="text-[10px] font-mono text-emerald-400">GE →</span>
          </button>
        </div>
      )}

      {/* Mode 2: Live Georgia EV Charging Stations List + Connector & kW Filters */}
      {mode === 'chargers' && (
        <div className="space-y-2.5">
          {/* Georgian EV Networks + Connector Types (CCS2/CCS1/GB/T/Type 2/Type 1/Tesla/CHAdeMO) + Power (kW) Filter Bars */}
          <div className="rounded-2xl border border-zinc-800/90 bg-[#121216] p-2.5 space-y-2">
            {/* Georgian EV Network chips (E-Space, Da-tene, Martev, Charger+, EcoCars, Electrify) */}
            <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
              <button
                type="button"
                onClick={() => {
                  setNetworkFilter('all');
                  setSubmittedSearch('');
                }}
                className={`shrink-0 rounded-lg border px-2.5 py-1 text-[10.5px] font-semibold transition-all ${
                  networkFilter === 'all' && !submittedSearch
                    ? 'border-red-400/80 bg-red-500/20 text-red-200'
                    : 'border-zinc-800 bg-[#18181d] text-zinc-400 hover:text-zinc-200'
                }`}
              >
                {t.filterAllNetworks}
              </button>
              {GEORGIAN_EV_NETWORKS.map((net) => {
                const active = networkFilter === net.id;
                return (
                  <button
                    key={net.id}
                    type="button"
                    onClick={() => {
                      setNetworkFilter(active ? 'all' : net.id);
                      setSubmittedSearch('');
                    }}
                    className={`shrink-0 rounded-lg border px-2.5 py-1 text-[10.5px] font-semibold transition-all ${
                      active
                        ? net.accentClass
                        : 'border-zinc-800 bg-[#18181d] text-zinc-400 hover:text-zinc-200'
                    }`}
                  >
                    {net.label}
                  </button>
                );
              })}
            </div>

            {/* Connector chips: CCS2, CCS1, GB/T, Type 2, Type 1, Tesla, CHAdeMO */}
            <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
              {connectorOptions.map((opt) => {
                const active = connectorFilter === opt.id;
                return (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => setConnectorFilter(opt.id)}
                    className={`shrink-0 rounded-lg border px-2.5 py-1 text-[10.5px] font-semibold transition-all ${
                      active
                        ? 'border-emerald-400/80 bg-emerald-500/20 text-emerald-200'
                        : 'border-zinc-800 bg-[#18181d] text-zinc-400 hover:text-zinc-200'
                    }`}
                  >
                    {opt.label}
                  </button>
                );
              })}
            </div>

            {/* Power kW chips */}
            <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
              {powerOptions.map((opt) => {
                const active = powerFilter === opt.id;
                return (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => setPowerFilter(opt.id)}
                    className={`shrink-0 rounded-lg border px-2.5 py-1 text-[10.5px] font-mono font-semibold transition-all ${
                      active
                        ? 'border-sky-400/80 bg-sky-500/20 text-sky-200'
                        : 'border-zinc-800 bg-[#18181d] text-zinc-400 hover:text-zinc-200'
                    }`}
                  >
                    {opt.label}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="flex items-center justify-between px-0.5">
            <p className="text-xs font-semibold text-zinc-200 truncate">
              {t.georgiaChargersTitle} ·{' '}
              <span className="text-emerald-400">
                {customSearchCenter
                  ? locale === 'ka'
                    ? 'რუკის არეალი'
                    : 'Map Area'
                  : locale === 'ka'
                  ? activeRegion.nameKa
                  : activeRegion.nameEn}
              </span>
            </p>
            <span className="shrink-0 text-[10px] font-mono text-zinc-400 tabular-nums">
              {filteredStations.length}
              {filteredStations.length !== stations.length ? ` / ${stations.length}` : ''}{' '}
              {locale === 'ka' ? 'სადგური' : 'stations'}
            </span>
          </div>

          {placesLoading && (
            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-5 flex items-center justify-center gap-2 text-xs text-zinc-400">
              <Loader2 className="w-4 h-4 animate-spin text-emerald-400" />
              <span>{t.searchingChargers}</span>
            </div>
          )}

          {!placesLoading && placesError && (
            <div role="alert" className="rounded-2xl border border-amber-500/40 bg-amber-950/30 p-3.5 space-y-2 text-xs text-amber-200">
              <p className="leading-snug">{placesError}</p>
              <button
                type="button"
                onClick={() => setRetrySeq((n) => n + 1)}
                className="inline-flex items-center gap-1.5 rounded-lg border border-amber-400/40 px-2.5 py-1 text-[11px] font-semibold text-amber-100 hover:bg-amber-900/40"
              >
                <RefreshCw className="w-3 h-3" />
                <span>{locale === 'ka' ? 'ხელახლა ცდა' : 'Retry'}</span>
              </button>
            </div>
          )}

          {!placesLoading && !placesError && stations.length === 0 && (
            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-4 text-center text-xs text-zinc-400">
              {t.noChargersFound}
            </div>
          )}

          {!placesLoading && stations.length > 0 && filteredStations.length === 0 && (
            <div className="rounded-2xl border border-zinc-800 bg-[#121216] p-4 text-center space-y-2">
              <p className="text-xs text-zinc-400">{t.noMatchingFilter}</p>
              <button
                type="button"
                onClick={() => {
                  setConnectorFilter('all');
                  setPowerFilter('all');
                  setNetworkFilter('all');
                  setSubmittedSearch('');
                  setSearchInput('');
                }}
                className="rounded-lg border border-emerald-500/50 bg-emerald-950/40 px-3 py-1 text-[11px] font-semibold text-emerald-200"
              >
                {t.filterAll}
              </button>
            </div>
          )}

          {!placesLoading && filteredStations.length > 0 && (
            <div className="space-y-2">
              {filteredStations.map((station) => {
                const isSelected = station.id === selectedStationId;
                return (
                  <div
                    key={station.id}
                    className={`rounded-2xl border p-3 transition-all ${
                      isSelected
                        ? 'border-emerald-500/70 bg-emerald-950/25 shadow-[0_0_16px_rgba(16,185,129,0.14)]'
                        : 'border-zinc-800 bg-[#121216] hover:border-zinc-700'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => handleSelectStation(station)}
                      className="w-full text-left space-y-1"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <p className="text-xs font-bold text-zinc-100 leading-snug">
                          {station.name}
                        </p>
                        <span className="shrink-0 rounded-full border border-emerald-500/40 bg-emerald-950/50 px-2 py-0.5 text-[10px] font-mono font-semibold text-emerald-300 tabular-nums">
                          {formatDistanceLabel(station.distanceFromCarKm, locale)}
                        </span>
                      </div>

                      <p className="text-[10px] text-zinc-400 leading-snug line-clamp-2">
                        {station.address}
                      </p>

                      {/* Network, Connector Type & Power Metadata Row */}
                      <div className="flex flex-wrap items-center gap-1.5 pt-1 text-[10px] font-mono">
                        {station.network && (() => {
                          const netMeta = GEORGIAN_EV_NETWORKS.find((n) => n.id === station.network);
                          if (!netMeta) return null;
                          return (
                            <span
                              className={`rounded-md border px-1.5 py-0.5 text-[9.5px] font-sans font-semibold ${netMeta.accentClass}`}
                            >
                              {netMeta.label}
                            </span>
                          );
                        })()}
                        {station.maxKw !== null && (
                          <span className="inline-flex items-center gap-0.5 rounded-md bg-emerald-500/15 border border-emerald-500/35 px-1.5 py-0.5 text-emerald-300 font-semibold">
                            <Zap className="w-2.5 h-2.5" />
                            {station.maxKw} kW
                          </span>
                        )}
                        {station.connectorTypes.map((ct) => (
                          <span
                            key={ct}
                            className="rounded-md bg-zinc-800/90 border border-zinc-700/70 px-1.5 py-0.5 text-[9.5px] text-zinc-200"
                          >
                            {formatConnectorShortLabel(ct)}
                          </span>
                        ))}
                        {station.connectorCount !== null && (
                          <span className="text-zinc-400">
                            {station.connectorCount} {t.connectorsLabel}
                          </span>
                        )}
                        {station.rating !== null && (
                          <span className="inline-flex items-center gap-0.5 text-amber-300">
                            <Star className="w-3 h-3 fill-amber-300" />
                            {station.rating.toFixed(1)}
                            {station.ratingCount ? ` (${station.ratingCount})` : ''}
                          </span>
                        )}
                        {station.openNow !== null && (
                          <span className={station.openNow ? 'text-emerald-400' : 'text-red-400'}>
                            {station.openNow ? t.openNow : t.closedNow}
                          </span>
                        )}
                      </div>
                    </button>

                    <div className="mt-2.5 flex items-center gap-2 pt-2 border-t border-zinc-800/80">
                      <button
                        type="button"
                        onClick={() => {
                          setSelectedStationId(station.id);
                          setRouteTarget({
                            origin: simState.vehicleLocation,
                            destination: station.location,
                            travelMode: 'DRIVING',
                            label: station.name,
                          });
                        }}
                        className="flex-1 min-h-[34px] rounded-xl bg-emerald-600 hover:bg-emerald-700 text-[11px] font-semibold text-white flex items-center justify-center gap-1.5 transition-colors"
                      >
                        <Navigation className="w-3 h-3" />
                        <span>{t.routeToCharger}</span>
                      </button>

                      {station.googleMapsURI && (
                        <a
                          href={station.googleMapsURI}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="min-h-[34px] rounded-xl border border-zinc-700 bg-[#18181d] px-3 text-[11px] font-semibold text-zinc-200 hover:border-zinc-500 flex items-center justify-center gap-1 transition-colors"
                        >
                          <span>{t.openInGoogleMaps}</span>
                          <ExternalLink className="w-3 h-3" />
                        </a>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </div>
  );
};
