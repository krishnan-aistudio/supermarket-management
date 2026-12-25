import type { OrderDetail, TrackingView } from '@supermarket/shared';
import { act, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { session } from '../lib/shop.ts';
import { asha, cartOf, open, order, serve, tokensFor } from './shop.tsx';

/** The server's end of the WebSocket. */
class FakeSocket {
  static all: FakeSocket[] = [];
  readonly sent: string[] = [];
  closed = false;
  onopen?: () => void;
  onmessage?: (event: { data: string }) => void;
  onclose?: (event: { code: number }) => void;
  readonly url: string;

  constructor(url: string) {
    this.url = url;
    FakeSocket.all.push(this);
  }

  send(text: string) { this.sent.push(text); }
  close() { this.closed = true; }
  tell(view: TrackingView) { act(() => this.onmessage?.({ data: JSON.stringify(view) })); }
}

const tracked = (over: Partial<TrackingView> = {}): TrackingView => ({
  orderId: 'o1', status: 'OUT_FOR_DELIVERY', storeName: 'Test Store', store: { latitude: 9.97, longitude: 76.27 },
  destination: { latitude: 9.99, longitude: 76.29 }, position: { latitude: 9.98, longitude: 76.28 }, finishingAnotherDelivery: false,
  courier: { name: 'Rahul Das', phone: '+919876500001', vehicleType: 'SCOOTER', registrationNumber: 'KL07AB1234' },
  distanceKm: 2.4, estimatedArrivalAt: '2026-12-25T10:30:00Z', deliveryCode: '4821', ...over,
});

describe('an order on its way', () => {
  let current: OrderDetail;
  const watching = (view: TrackingView) => serve({
    'GET /api/v1/orders/o1': () => ({ body: current }), 'GET /api/v1/delivery/o1/tracking': () => ({ body: view }), 'GET /api/v1/cart': cartOf([]),
  });

  beforeEach(() => {
    session.signIn(tokensFor(asha));
    FakeSocket.all = [];
    vi.stubGlobal('WebSocket', FakeSocket);
    current = order({ status: 'OUT_FOR_DELIVERY', canCancel: false });
  });

  it('shows who brings it, how far they are and the delivery code', async () => {
    watching(tracked());
    open('/account/orders/o1');
    expect(await screen.findByText('2.4 km to go')).toBeInTheDocument();
    expect(screen.getByText(/^Expected around/)).toBeInTheDocument();
    expect(screen.getByText('4821')).toBeInTheDocument();
    expect(screen.getByText('Scooter, KL07AB1234')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Call Rahul Das' })).toHaveAttribute('href', 'tel:+919876500001');
  });

  it('follows what the server sends, until the delivery is over', async () => {
    watching(tracked());
    open('/account/orders/o1');
    await screen.findByText('2.4 km to go');
    await waitFor(() => expect(FakeSocket.all).toHaveLength(1));
    const socket = FakeSocket.all[0]!;
    expect(socket.url).toMatch(/^ws:\/\/.+\/api\/v1\/live\/tracking$/);
    act(() => socket.onopen?.());
    // In the first message, because an address ends up in logs.
    expect(socket.sent.map((text) => JSON.parse(text) as unknown)).toEqual([{ token: 'access', orderId: 'o1' }]);

    socket.tell(tracked({ distanceKm: 0.8 }));
    expect(await screen.findByText('0.8 km to go')).toBeInTheDocument();

    current = order({ status: 'DELIVERED', canCancel: false });
    socket.tell(tracked({ status: 'DELIVERED', courier: undefined, position: undefined, deliveryCode: undefined }));
    expect(await screen.findByRole('heading', { name: 'Delivered' })).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Live tracking' })).not.toBeInTheDocument();
    expect(socket.closed).toBe(true);
  });

  it('says so while the partner is finishing another delivery', async () => {
    watching(tracked({ status: 'PICKED_UP', finishingAnotherDelivery: true, position: undefined, distanceKm: undefined, deliveryCode: undefined }));
    open('/account/orders/o1');
    expect(await screen.findByText('Your delivery partner is finishing another delivery first.')).toBeInTheDocument();
  });

  it('is not followed before a partner has it', async () => {
    current = order();
    const server = watching(tracked());
    open('/account/orders/o1');
    await screen.findByRole('heading', { name: 'Order placed' });
    expect(server.named('GET /api/v1/delivery/o1/tracking')).toHaveLength(0);
    expect(FakeSocket.all).toHaveLength(0);
  });
});
