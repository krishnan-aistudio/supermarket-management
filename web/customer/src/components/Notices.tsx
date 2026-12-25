import { useSyncExternalStore } from 'react';

let shown: string | null = null;
let timer: ReturnType<typeof setTimeout> | undefined;
const listeners = new Set<() => void>();

function show(text: string | null) {
  shown = text;
  listeners.forEach((listener) => listener());
}

/** Says something at the bottom of the screen for a few seconds, for things that have no better place on the page. */
export function notify(text: string) {
  clearTimeout(timer);
  timer = setTimeout(() => show(null), 5000);
  show(text);
}

const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => void listeners.delete(listener);
};

export function Notices() {
  const text = useSyncExternalStore(subscribe, () => shown);
  return (
    <div role="status" className="pointer-events-none fixed inset-x-4 bottom-20 z-40 flex justify-center md:bottom-8">
      {text && <p className="rounded-xl bg-ink px-5 py-3 font-medium text-page shadow-lg">{text}</p>}
    </div>
  );
}
