import type { OrderDetail, TrackingView } from '@supermarket/shared';
import { queryOptions, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { orderQuery } from './queries.ts';
import { client, session } from './shop.ts';

const ON_ITS_WAY: OrderDetail['status'][] = ['DELIVERY_ASSIGNED', 'PICKED_UP', 'OUT_FOR_DELIVERY', 'ARRIVING_SOON'];
const RETRY_MS = 5_000;
/** The server closes with this when the order is not ours to follow. */
const NOT_OURS = 4404;

const trackingQuery = (userId: string, id: string) =>
  queryOptions({
    queryKey: ['mine', userId, 'tracking', id],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/delivery/{orderId}/tracking', { signal, params: { path: { orderId: id } } })).data!,
    // For networks that let no WebSocket through.
    refetchInterval: 30_000,
  });

/** Calls back with where the order is, now and after every change. A lost connection comes back by itself. */
function watch(orderId: string, onChange: (tracking: TrackingView) => void): () => void {
  let stopped = false;
  let socket: WebSocket | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;

  const later = () => {
    if (!stopped) timer = setTimeout(() => void connect(), RETRY_MS);
  };

  async function connect() {
    // Fails without a connection, and then waiting is all there is to do.
    const token = await session.accessToken().catch(() => null);
    if (stopped) return;
    if (!token) return later();
    const live = new WebSocket(`${window.location.origin.replace(/^http/, 'ws')}/api/v1/live/tracking`);
    socket = live;
    live.onopen = () => live.send(JSON.stringify({ token, orderId }));
    live.onmessage = (event) => {
      if (!stopped) onChange(JSON.parse(event.data as string) as TrackingView);
    };
    live.onclose = (event) => {
      if (event.code !== NOT_OURS) later();
    };
  }

  void connect();
  return () => {
    stopped = true;
    clearTimeout(timer);
    socket?.close();
  };
}

/** Follows the delivery partner while the order is on its way. */
export function useTracking(userId: string, order: OrderDetail): TrackingView | undefined {
  const queries = useQueryClient();
  const { id, status } = order;
  const active = ON_ITS_WAY.includes(status);
  const { data } = useQuery({ ...trackingQuery(userId, id), enabled: active });

  useEffect(() => {
    if (active) return watch(id, (tracking) => queries.setQueryData(trackingQuery(userId, id).queryKey, tracking));
  }, [active, id, userId, queries]);

  const latest = data?.status;
  useEffect(() => {
    if (active && latest && latest !== status) void queries.invalidateQueries({ queryKey: orderQuery(userId, id).queryKey });
  }, [active, latest, status, id, userId, queries]);

  return active ? data : undefined;
}
