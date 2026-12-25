import type { TrackingView } from '@supermarket/shared';
import { AdvancedMarker, APIProvider, Map, useMap } from '@vis.gl/react-google-maps';
import { Bike, House, type LucideIcon, Phone, Store } from 'lucide-react';
import { useEffect, useRef } from 'react';
import { phoneNumber, timeOfDay } from '../lib/format.ts';
import { googleMapsApiKey } from '../lib/shop.ts';
import { Picture } from './ProductCard.tsx';

type Place = TrackingView['store'];

const VEHICLE: Record<NonNullable<NonNullable<TrackingView['courier']>['vehicleType']>, string> = {
  BICYCLE: 'Bicycle', MOTORCYCLE: 'Motorcycle', SCOOTER: 'Scooter', THREE_WHEELER: 'Three-wheeler', VAN: 'Van',
};

/** Where the order is, who brings it, and the code to tell them at the door. */
export function Tracking({ tracking }: { tracking: TrackingView }) {
  const { courier, deliveryCode, estimatedArrivalAt } = tracking;
  const progress = progressOf(tracking);
  return (
    <section aria-label="Live tracking" className="mt-5 flex flex-col gap-4 rounded-xl bg-raised p-5">
      <div aria-live="polite">
        {estimatedArrivalAt && <p className="text-xl font-bold">Expected around {timeOfDay(estimatedArrivalAt)}</p>}
        <p className="text-quiet">{progress}</p>
      </div>
      {googleMapsApiKey ? <RouteMap tracking={tracking} /> : <RouteStrip done={doneOf(tracking)} />}
      {deliveryCode && (
        <div className="flex flex-wrap items-center gap-x-5 gap-y-1 rounded-lg bg-beet-soft px-5 py-3">
          {/* Read out one digit at a time, the way it has to be told. */}
          <p className="text-3xl font-bold tracking-[0.25em] text-beet tabular-nums">
            <span aria-hidden>{deliveryCode}</span><span className="sr-only">{[...deliveryCode].join(' ')}</span>
          </p>
          <p className="min-w-48 flex-1 text-sm">Delivery code. Tell it to the delivery partner once you have your order.</p>
        </div>
      )}
      {courier && (
        <div className="flex items-center gap-3">
          {courier.photo && <span className="size-12 shrink-0 overflow-hidden rounded-full bg-page"><Picture src={courier.photo.thumbnailUrl} alt="" /></span>}
          <div className="min-w-0 flex-1">
            <p className="font-semibold">{courier.name}</p>
            <p className="text-sm text-quiet">{[courier.vehicleType && VEHICLE[courier.vehicleType], courier.registrationNumber].filter(Boolean).join(', ')}</p>
          </div>
          <a href={`tel:${courier.phone}`} aria-label={`Call ${courier.name}`}
            className="inline-flex min-h-11 items-center gap-2 rounded-lg bg-beet-fill px-4 font-semibold text-white hover:bg-beet-fill-hover">
            <Phone size={18} aria-hidden /><span className="sm:hidden">Call</span><span className="max-sm:hidden">{phoneNumber(courier.phone)}</span>
          </a>
        </div>
      )}
    </section>
  );
}

const onTheRoad = ({ status }: TrackingView) => status === 'OUT_FOR_DELIVERY' || status === 'ARRIVING_SOON';

function progressOf(tracking: TrackingView): string {
  if (tracking.finishingAnotherDelivery) return 'Your delivery partner is finishing another delivery first.';
  if (tracking.status === 'DELIVERY_ASSIGNED') return `Your delivery partner is collecting the order from ${tracking.storeName}.`;
  if (tracking.status === 'PICKED_UP') return 'Your delivery partner has the order.';
  if (tracking.position && tracking.distanceKm !== undefined) return `${tracking.distanceKm} km to go`;
  return tracking.status === 'ARRIVING_SOON' ? 'Almost at your door.' : 'On the way to you.';
}

/** How much of the way from the store is behind the partner, from 0 to 1. */
function doneOf(tracking: TrackingView): number {
  const { store, destination, distanceKm, position, status } = tracking;
  if (!onTheRoad(tracking)) return 0;
  if (!destination || !position || distanceKm === undefined) return status === 'ARRIVING_SOON' ? 0.9 : 0.5;
  const whole = Math.max(kmBetween(store, destination), distanceKm);
  return whole > 0 ? 1 - distanceKm / whole : 1;
}

function kmBetween(a: Place, b: Place): number {
  const rad = Math.PI / 180;
  const h = Math.sin(((b.latitude - a.latitude) * rad) / 2) ** 2
    + Math.cos(a.latitude * rad) * Math.cos(b.latitude * rad) * Math.sin(((b.longitude - a.longitude) * rad) / 2) ** 2;
  return 12742 * Math.asin(Math.sqrt(h));
}

/** The way as a line, for when there is no map. The text above says the same, so screen readers skip it. */
function RouteStrip({ done }: { done: number }) {
  return (
    <div aria-hidden className="flex items-center gap-2">
      <Store size={22} />
      <span className="h-1 rounded-full bg-beet transition-[flex-grow] duration-700" style={{ flex: `${Math.max(done, 0.02)} 0 0` }} />
      <Badge icon={Bike} />
      <span className="h-1 rounded-full bg-line transition-[flex-grow] duration-700" style={{ flex: `${Math.max(1 - done, 0.02)} 0 0` }} />
      <House size={22} />
    </div>
  );
}

const Badge = ({ icon: Icon }: { icon: LucideIcon }) =>
  <span className="grid size-9 place-items-center rounded-full bg-beet-fill text-white"><Icon size={20} aria-hidden /></span>;

const latLng = ({ latitude, longitude }: Place) => ({ lat: latitude, lng: longitude });

function RouteMap({ tracking: { store, destination, position } }: { tracking: TrackingView }) {
  return (
    <APIProvider apiKey={googleMapsApiKey}>
      <div className="h-72 overflow-hidden rounded-lg">
        <Map mapId="DEMO_MAP_ID" defaultCenter={latLng(position ?? store)} defaultZoom={14} colorScheme="FOLLOW_SYSTEM" disableDefaultUI zoomControl
          gestureHandling="cooperative">
          <AdvancedMarker position={latLng(store)} title="Store" anchorLeft="-50%" anchorTop="-50%"><Badge icon={Store} /></AdvancedMarker>
          {destination && <AdvancedMarker position={latLng(destination)} title="Your door" anchorLeft="-50%" anchorTop="-50%"><Badge icon={House} /></AdvancedMarker>}
          {position && <AdvancedMarker position={latLng(position)} title="Delivery partner" zIndex={1} anchorLeft="-50%" anchorTop="-50%"><Badge icon={Bike} /></AdvancedMarker>}
          <ShowAll places={position && destination ? [position, destination] : [store, destination ?? position]} />
        </Map>
      </div>
    </APIProvider>
  );
}

/** Keeps what matters in view, until someone moves the map. */
function ShowAll({ places }: { places: (Place | undefined)[] }) {
  const map = useMap();
  const moved = useRef(false);
  useEffect(() => {
    const listener = map?.addListener('dragstart', () => { moved.current = true; });
    return () => listener?.remove();
  }, [map]);
  const key = JSON.stringify(places);
  useEffect(() => {
    const known = (JSON.parse(key) as (Place | null)[]).filter((place) => place !== null);
    if (!map || moved.current || known.length < 2) return;
    const bounds = new google.maps.LatLngBounds();
    known.forEach((place) => bounds.extend(latLng(place)));
    map.fitBounds(bounds, 60);
  }, [map, key]);
  return null;
}
