import type { CartLine, CartView, OrderDetail, ProductCard, ProductDetail, TokenResponse, UserResponse, VariantView } from '@supermarket/shared';
import { QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { vi } from 'vitest';
import { createQueries, routes } from '../App.tsx';

type Reply = { status?: number; body?: unknown };
type Handler = (request: { url: URL; body: unknown }) => Reply;

/** Stands in for the backend. Handlers are named like 'GET /api/v1/home'; anything unnamed answers 404. */
export function serve(handlers: Record<string, unknown>) {
  const requests: { name: string; url: URL; body: unknown; headers: Headers }[] = [];
  const all: Record<string, unknown> = {
    'GET /api/v1/store': { name: 'Test Store', address: '1 Main Road', city: 'Kochi', pincode: '682031' },
    'GET /api/v1/brands': [],
    'GET /api/v1/categories': [],
    ...handlers,
  };
  vi.stubGlobal('fetch', async (request: Request) => {
    const url = new URL(request.url);
    const name = `${request.method} ${url.pathname}`;
    const text = await request.text();
    const body: unknown = request.headers.get('Content-Type')?.startsWith('application/json') ? JSON.parse(text) : text || undefined;
    requests.push({ name, url, body, headers: request.headers });
    const handler = all[name];
    const reply: Reply = typeof handler === 'function' ? (handler as Handler)({ url, body })
      : name in all ? { body: handler } : { status: 404, body: { code: 'NOT_FOUND', detail: 'Not found.' } };
    return new Response(reply.body === undefined ? null : JSON.stringify(reply.body),
      { status: reply.status ?? (reply.body === undefined ? 204 : 200), headers: { 'Content-Type': 'application/json' } });
  });
  return { named: (name: string) => requests.filter((r) => r.name === name) };
}

export function open(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(<QueryClientProvider client={createQueries()}><RouterProvider router={router} /></QueryClientProvider>);
  return { path: () => router.state.location.pathname + router.state.location.search };
}

export const asha: UserResponse = {
  id: 'u1', phone: '+919876543210', fullName: 'Asha Menon', emailVerified: false, hasPassword: false, roles: ['CUSTOMER'], permissions: [],
};

export const tokensFor = (user: UserResponse, newAccount = false): TokenResponse => ({
  accessToken: 'access', refreshToken: 'refresh', tokenType: 'Bearer', newAccount, user,
  accessTokenExpiresAt: new Date(Date.now() + 9e5).toISOString(), sessionExpiresAt: new Date(Date.now() + 9e8).toISOString(),
});

export const variant = (over: Partial<VariantView> = {}): VariantView => ({
  id: 'v1', sku: 'MLK-500', name: '500 ml', unit: 'ML', unitQuantity: 500, mrp: 36, sellingPrice: 30, discountPercent: 16, availableStock: 40, soldByWeight: false, ...over,
});

export const card = (name: string, over: Partial<ProductCard> = {}): ProductCard => ({
  id: name, slug: name.toLowerCase().replaceAll(' ', '-'), name, foodType: 'VEG', inStock: true, variants: [variant()], ...over,
} as ProductCard);

export const milk = {
  id: 'p1', slug: 'milk', name: 'Full cream milk', description: 'Delivered cold.', foodType: 'VEG', gstRate: 0, images: [],
  category: { id: 'c1', slug: 'dairy', name: 'Dairy' }, brand: { id: 'b1', slug: 'meadow', name: 'Meadow' },
  variants: [variant(), variant({ id: 'v2', sku: 'MLK-1L', name: '1 L', unit: 'LITRE', unitQuantity: 1, mrp: 70, sellingPrice: 58, discountPercent: 17, availableStock: 0 })],
} as unknown as ProductDetail;

export const page = (items: ProductCard[], number = 0, totalPages = 1, totalItems = items.length) =>
  ({ items, page: number, size: 24, totalItems, totalPages });

export const line = (over: Partial<CartLine> = {}): CartLine => ({
  variantId: 'v1', slug: 'milk', name: 'Full cream milk', variantName: '500 ml', soldByWeight: false, quantity: 2, availableStock: 40, mrp: 36,
  unitPrice: 30, lineTotal: 60, ...over,
});

export const cartOf = (items: CartLine[], over: Partial<CartView> = {}): CartView => {
  const total = items.reduce((sum, item) => sum + item.lineTotal, 0);
  return { items, mrpTotal: total, itemsTotal: total, discount: 0, taxes: [], taxTotal: 0, total, canCheckout: items.length > 0, ...over };
};

export const home = {
  id: 'a1', label: 'Home', recipientName: 'Asha Menon', recipientPhone: '+919876543210', line1: '12 Lake View', city: 'Kochi', state: 'Kerala',
  pincode: '682031', isDefault: true,
};

export const order = (over: Partial<OrderDetail> = {}): OrderDetail => ({
  id: 'o1', orderNumber: 'ORD-000042', placedAt: '2026-12-25T05:00:00Z', status: 'ORDER_PLACED', paymentMethod: 'COD', paymentStatus: 'PENDING',
  delivery: { type: 'STANDARD', date: '2030-01-05', startsAt: '09:00:00', endsAt: '11:00:00' }, address: home,
  items: [{ id: 'i1', variantId: 'v1', slug: 'milk', name: 'Full cream milk', variantName: '500 ml', sku: 'MLK-500', quantity: 2, mrp: 36, unitPrice: 30,
    discount: 0, lineTotal: 60 }],
  itemsTotal: 60, discount: 0, deliveryFee: 30, taxes: [], taxTotal: 0, total: 90, timeline: [{ status: 'ORDER_PLACED', at: '2026-12-25T05:00:00Z' }],
  refunds: [], issues: [], canCancel: true, canReportIssue: false, ...over,
});
