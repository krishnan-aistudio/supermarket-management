import { AdvancedMarker, APIProvider, Map, useMap } from '@vis.gl/react-google-maps';
import { LocateFixed, MapPin } from 'lucide-react';
import { useEffect, useState } from 'react';
import { googleMapsApiKey, useStore } from '../lib/shop.ts';
import { Button } from './ui.tsx';

export interface Point {
  latitude: number;
  longitude: number;
}

/** The database keeps six decimals, which is about ten centimetres. */
const round = (value: number) => Math.round(value * 1e6) / 1e6;

/**
 * Marks where the door is. With a Google Maps key people drop a pin; without one they can still use their device's position.
 */
export function MapPicker({ value, onChange }: { value: Point | null; onChange: (point: Point | null) => void }) {
  const [locating, setLocating] = useState(false);
  const [problem, setProblem] = useState('');

  function locate() {
    if (!navigator.geolocation) return setProblem('This browser cannot share your position.');
    setLocating(true);
    setProblem('');
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => {
        setLocating(false);
        onChange({ latitude: round(coords.latitude), longitude: round(coords.longitude) });
      },
      (error) => {
        setLocating(false);
        setProblem(error.code === error.PERMISSION_DENIED
          ? 'Your browser is blocking location for this site. You can allow it in the address bar.' : 'We could not find your position. Try again near a window.');
      },
      { enableHighAccuracy: true, timeout: 15_000 },
    );
  }

  return (
    <div>
      <p className="mb-1 font-medium">Location on the map</p>
      {googleMapsApiKey && <PinMap value={value} onChange={onChange} />}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-lg bg-raised p-3">
        <p className="mr-auto flex items-center gap-2" aria-live="polite">
          <MapPin size={18} aria-hidden className={value ? 'text-leaf' : 'text-quiet'} />
          {value ? <a className="tabular-nums underline underline-offset-2" target="_blank" rel="noreferrer"
            href={`https://www.google.com/maps?q=${value.latitude},${value.longitude}`}>{value.latitude}, {value.longitude}</a>
            : googleMapsApiKey ? 'Tap the map to drop a pin' : 'Not set'}
        </p>
        {value && <Button look="plain" className="px-3!" onClick={() => onChange(null)}>Remove</Button>}
        <Button look="soft" busy={locating} className="px-4!" onClick={locate}><LocateFixed size={18} aria-hidden />{locating ? 'Finding you…' : 'Use where I am now'}</Button>
      </div>
      {problem ? <p role="alert" className="mt-1 text-sm text-alert">{problem}</p>
        : <p className="mt-1 text-sm text-quiet">Optional. It helps the delivery partner find your door.</p>}
    </div>
  );
}

function PinMap({ value, onChange }: { value: Point | null; onChange: (point: Point) => void }) {
  const store = useStore();
  const start = value ?? store;
  if (!start) return null;
  const pick = (at: google.maps.LatLng | google.maps.LatLngLiteral | null | undefined) => {
    if (!at) return;
    const { lat, lng } = 'toJSON' in at ? at.toJSON() : at;
    onChange({ latitude: round(lat), longitude: round(lng) });
  };
  return (
    <APIProvider apiKey={googleMapsApiKey}>
      <div className="mb-2 h-64 overflow-hidden rounded-lg">
        <Map mapId="DEMO_MAP_ID" defaultCenter={{ lat: start.latitude, lng: start.longitude }} defaultZoom={value ? 17 : 13}
          disableDefaultUI zoomControl gestureHandling="cooperative" onClick={(e) => pick(e.detail.latLng)}>
          {value && <AdvancedMarker position={{ lat: value.latitude, lng: value.longitude }} draggable onDragEnd={(e) => pick(e.latLng)} />}
          <Follow point={value} />
        </Map>
      </div>
    </APIProvider>
  );
}

/** Brings the pin into view when it was set from the device's position. */
function Follow({ point }: { point: Point | null }) {
  const map = useMap();
  useEffect(() => {
    if (map && point && !map.getBounds()?.contains({ lat: point.latitude, lng: point.longitude })) {
      map.panTo({ lat: point.latitude, lng: point.longitude });
      map.setZoom(17);
    }
  }, [map, point]);
  return null;
}
