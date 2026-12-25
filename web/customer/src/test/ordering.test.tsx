import { Blob as NodeBlob } from 'node:buffer';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { session } from '../lib/shop.ts';
import { asha, card, cartOf, home, line, milk, open, order, page, serve, tokensFor } from './shop.tsx';

const CART = '/api/v1/cart';
const ITEM = '/api/v1/cart/items/v1';
const options = {
  delivers: true, onlinePayment: true, standardFee: 30, expressFee: 60, slots: [
    { date: '2030-01-05', slots: [{ id: 's1', startsAt: '09:00:00', endsAt: '11:00:00', full: true }, { id: 's2', startsAt: '16:00:00', endsAt: '18:30:00', full: false }] },
  ],
};
const delivery = { type: 'STANDARD', fee: 30, minOrderValue: 0, shortOfMinimum: 0 } as const;

describe('visitors', () => {
  it('are asked to sign in before adding to a cart, and come back afterwards', async () => {
    serve({ 'GET /api/v1/products': page([card('Butter')]) });
    const at = open('/products?q=butter');
    await userEvent.click(await screen.findByRole('button', { name: 'Add Butter, 500 ml to cart' }));
    await waitFor(() => expect(at.path()).toBe(`/sign-in?next=${encodeURIComponent('/products?q=butter')}`));
  });
});

describe('a customer', () => {
  beforeEach(() => session.signIn(tokensFor(asha)));

  it('adds a product and changes how many', async () => {
    let quantity = 0;
    const cart = () => cartOf(quantity ? [line({ quantity, lineTotal: 30 * quantity })] : []);
    const server = serve({
      'GET /api/v1/products/milk': milk, 'GET /api/v1/products/milk/similar': [], [`GET ${CART}`]: () => ({ body: cart() }),
      [`PUT ${ITEM}`]: ({ body }: { body: { quantity: number } }) => { quantity = body.quantity; return { body: cart() }; },
    });
    open('/product/milk');
    await userEvent.click(await screen.findByRole('button', { name: 'Add Full cream milk, 500 ml to cart' }));
    const stepper = within(await screen.findByRole('group', { name: 'Full cream milk, 500 ml' }));
    await userEvent.click(stepper.getByRole('button', { name: 'One more' }));
    await userEvent.click(stepper.getByRole('button', { name: 'One more' }));
    expect(stepper.getByRole('status')).toHaveTextContent('3');
    await waitFor(() => expect(server.named(`PUT ${ITEM}`).map((r) => r.body)).toEqual([{ quantity: 1 }, { quantity: 2 }, { quantity: 3 }]));
    expect((await screen.findAllByRole('link', { name: /Cart/ }))[0]).toHaveTextContent('(1)');
  });

  it('hears why something cannot be added', async () => {
    serve({
      'GET /api/v1/products/milk': milk, 'GET /api/v1/products/milk/similar': [], [`GET ${CART}`]: cartOf([]),
      [`PUT ${ITEM}`]: () => ({ status: 409, body: { code: 'INSUFFICIENT_STOCK', detail: 'Full cream milk is out of stock.' } }),
    });
    open('/product/milk');
    await userEvent.click(await screen.findByRole('button', { name: /^Add Full cream milk/ }));
    expect(await screen.findByText('Full cream milk is out of stock.')).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: /^Add Full cream milk/ })).toBeEnabled();
  });

  it('sees and fixes what changed in the cart', async () => {
    const server = serve({
      [`GET ${CART}`]: cartOf([line({ quantity: 5, availableStock: 3, problem: 'NOT_ENOUGH_STOCK' })], { canCheckout: false }),
      'GET /api/v1/customers/me/addresses': [], [`PUT ${ITEM}`]: cartOf([line({ quantity: 3 })]),
    });
    open('/cart');
    expect(await screen.findByText(/Only 3 left/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Go to checkout' })).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Change to 3' }));
    expect(await screen.findByRole('link', { name: 'Go to checkout' })).toBeInTheDocument();
    expect(server.named(`PUT ${ITEM}`)[0]!.body).toEqual({ quantity: 3 });
  });

  it('uses a coupon', async () => {
    serve({
      [`GET ${CART}`]: cartOf([line()]), 'GET /api/v1/customers/me/addresses': [],
      'POST /api/v1/cart/coupon': ({ body }: { body: { code: string } }) => (body.code === 'NILA10'
        ? { body: cartOf([line()], { discount: 6, total: 54, coupon: { code: 'NILA10', description: '10% off', discount: 6 } }) }
        : { status: 400, body: { detail: 'We do not know this coupon code.' } }),
    });
    open('/cart');
    await userEvent.type(await screen.findByLabelText('Coupon code'), 'WRONG{Enter}');
    expect(await screen.findByRole('alert')).toHaveTextContent('We do not know this coupon code.');
    await userEvent.clear(screen.getByLabelText('Coupon code'));
    await userEvent.type(screen.getByLabelText('Coupon code'), 'NILA10{Enter}');
    expect(await screen.findByText('Coupon NILA10')).toBeInTheDocument();
    expect(screen.getByText('-₹6')).toBeInTheDocument();
  });

  const checkout = (more: Record<string, unknown>) => serve({
    [`GET ${CART}`]: ({ url }: { url: URL }) => ({ body: url.searchParams.get('addressId') ? cartOf([line()], { delivery, total: 90 }) : cartOf([line()]) }),
    'GET /api/v1/customers/me/addresses': [home], 'GET /api/v1/checkout/options': options, ...more,
  });

  it('orders with cash on delivery', async () => {
    const server = checkout({ 'POST /api/v1/orders': () => ({ status: 201, body: order() }), 'GET /api/v1/orders/o1': order() });
    const at = open('/checkout');
    expect(await screen.findByText('Choose a delivery time.')).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: /9 am to 11 am/ })).toBeDisabled();
    await userEvent.click(screen.getByRole('radio', { name: '4 pm to 6:30 pm' }));
    await userEvent.click(screen.getByRole('radio', { name: /Cash on delivery/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Place order' }));
    expect(await screen.findByText('Thank you. We have your order.')).toBeInTheDocument();
    expect(at.path()).toBe('/account/orders/o1');
    const sent = server.named('POST /api/v1/orders')[0]!;
    expect(sent.body).toEqual({ addressId: 'a1', deliveryType: 'STANDARD', slotId: 's2', deliveryDate: '2030-01-05', paymentMethod: 'COD', expectedTotal: 90 });
    expect(sent.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f]{32}$/);
  });

  it('keeps the same key when an order is tried again', async () => {
    let tries = 0;
    const server = checkout({
      'POST /api/v1/orders': () => (++tries === 1 ? { status: 503, body: { detail: 'Try again.' } } : { status: 201, body: order() }),
      'GET /api/v1/orders/o1': order(),
    });
    open('/checkout');
    await userEvent.click(await screen.findByRole('radio', { name: '4 pm to 6:30 pm' }));
    await userEvent.click(screen.getByRole('radio', { name: /Cash on delivery/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Place order' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Try again.');
    await userEvent.click(screen.getByRole('button', { name: 'Place order' }));
    await screen.findByText('Thank you. We have your order.');
    const [first, second] = server.named('POST /api/v1/orders').map((r) => r.headers.get('Idempotency-Key'));
    expect(first).toBe(second);
  });

  it('is told when we do not deliver there', async () => {
    checkout({ 'GET /api/v1/checkout/options': { delivers: false, onlinePayment: true, slots: [] } });
    open('/checkout');
    expect(await screen.findByRole('alert')).toHaveTextContent('We do not deliver to 682031 yet.');
    expect(screen.getByRole('button', { name: 'Place order' })).toBeDisabled();
  });

  const waiting = order({ paymentMethod: 'UPI', payBefore: new Date(Date.now() + 9e5).toISOString() });
  const paid = order({ paymentMethod: 'UPI', paymentStatus: 'PAID' });

  it('pays online with Razorpay', async () => {
    const opened: Record<string, unknown>[] = [];
    vi.stubGlobal('Razorpay', class {
      private readonly given: { handler: (reply: object) => void };
      constructor(given: { handler: (reply: object) => void }) { this.given = given; opened.push(given as unknown as Record<string, unknown>); }
      open() { this.given.handler({ razorpay_payment_id: 'pay_1', razorpay_signature: 'sig' }); }
    });
    const server = checkout({
      'POST /api/v1/orders': () => ({ status: 201, body: waiting }), 'GET /api/v1/orders/o1': paid,
      'POST /api/v1/orders/o1/payment': { provider: 'RAZORPAY', key: 'rzp_1', providerOrderId: 'order_1', amount: 9000, currency: 'INR', method: 'UPI' },
      'POST /api/v1/orders/o1/payment/confirm': paid,
    });
    open('/checkout');
    await userEvent.click(await screen.findByRole('radio', { name: /Express/ }));
    await userEvent.click(screen.getByRole('radio', { name: 'UPI' }));
    await userEvent.click(await screen.findByRole('button', { name: /^Pay ₹/ }));
    expect(await screen.findByText('Thank you. We have your order.')).toBeInTheDocument();
    expect(opened[0]).toMatchObject({ key: 'rzp_1', order_id: 'order_1', amount: 9000, prefill: { method: 'upi' } });
    expect(server.named('POST /api/v1/orders/o1/payment/confirm')[0]!.body).toEqual({ paymentId: 'pay_1', signature: 'sig' });
    vi.stubGlobal('Razorpay', undefined);
  });

  it('can pay later, from the order', async () => {
    let now = waiting;
    const pay = 'POST /api/v1/payments/simulator/simorder_1';
    serve({
      'GET /api/v1/orders/o1': () => ({ body: now }), [`GET ${CART}`]: cartOf([]),
      'POST /api/v1/orders/o1/payment': { provider: 'SIMULATOR', key: 'x', providerOrderId: 'simorder_1', amount: 9000, currency: 'INR', method: 'UPI' },
      [pay]: ({ body }: { body: { succeed: boolean } }) => (body.succeed ? { body: { paymentId: 'p', signature: 's' } } : { status: 409, body: { detail: 'The bank declined this payment.' } }),
      'POST /api/v1/orders/o1/payment/confirm': () => { now = paid; return { body: paid }; },
    });
    open('/account/orders/o1');
    await userEvent.click(await screen.findByRole('button', { name: 'Pay ₹90' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Payment fails' }));
    expect(await screen.findByText('The bank declined this payment.')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Payment works' }));
    expect(await screen.findByText('UPI, paid')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Pay ₹90' })).not.toBeInTheDocument();
  });

  it('cancels an order', async () => {
    const cancelled = order({ status: 'CANCELLED', canCancel: false, cancellationReason: 'I no longer need it' });
    const server = serve({ 'GET /api/v1/orders/o1': order(), 'POST /api/v1/orders/o1/cancel': cancelled, [`GET ${CART}`]: cartOf([]) });
    open('/account/orders/o1');
    await userEvent.click(await screen.findByRole('button', { name: 'Cancel order' }));
    const form = within(screen.getByRole('dialog'));
    await userEvent.selectOptions(form.getByLabelText('Why?'), 'I no longer need it');
    await userEvent.click(form.getByRole('button', { name: 'Cancel order' }));
    expect(await screen.findByText('Reason: I no longer need it')).toBeInTheDocument();
    expect(server.named('POST /api/v1/orders/o1/cancel')[0]!.body).toEqual({ reason: 'I no longer need it' });
  });

  it('reports a damaged product', async () => {
    // Vitest cannot send jsdom's own Blob.
    vi.stubGlobal('Blob', NodeBlob);
    const delivered = order({ status: 'DELIVERED', canCancel: false, canReportIssue: true, paymentStatus: 'PAID', invoiceNumber: 'INV2627-000001' });
    const reported = { ...delivered, issues: [{ id: 'x', itemId: 'i1', itemName: 'Full cream milk', type: 'DAMAGED' as const, quantity: 1, status: 'OPEN' as const, reportedAt: delivered.placedAt }] };
    const server = serve({ 'GET /api/v1/orders/o1': delivered, 'POST /api/v1/orders/o1/issues': () => ({ status: 201, body: reported }), [`GET ${CART}`]: cartOf([]) });
    open('/account/orders/o1');
    await userEvent.click(await screen.findByRole('button', { name: 'Report a problem' }));
    const form = within(screen.getByRole('dialog'));
    await userEvent.selectOptions(form.getByLabelText('What is wrong?'), 'DAMAGED');
    await userEvent.clear(form.getByLabelText('How many?'));
    await userEvent.type(form.getByLabelText('How many?'), '1');
    await userEvent.click(form.getByRole('button', { name: 'Send report' }));
    expect(await screen.findByText('Full cream milk: damaged (1)')).toBeInTheDocument();
    expect(server.named('POST /api/v1/orders/o1/issues')[0]!.headers.get('Content-Type')).toMatch(/^multipart\/form-data; boundary=/);
  });

  it('orders the same again', async () => {
    serve({
      'GET /api/v1/orders/my-orders': { items: [{ id: 'o1', orderNumber: 'ORD-000042', placedAt: '2026-12-25T05:00:00Z', status: 'DELIVERED', paymentMethod: 'COD',
        paymentStatus: 'PAID', awaitingPayment: false, total: 90, itemCount: 1, preview: [{ name: 'Full cream milk' }] }], page: 0, size: 10, totalItems: 1, totalPages: 1 },
      'GET /api/v1/orders/o1': order({ status: 'DELIVERED' }), 'POST /api/v1/orders/o1/reorder': { unavailable: ['Curd'] },
      [`GET ${CART}`]: cartOf([line()]), 'GET /api/v1/customers/me/addresses': [],
    });
    const at = open('/account/orders');
    await userEvent.click(await screen.findByRole('link', { name: 'Delivered' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Order again' }));
    await waitFor(() => expect(at.path()).toBe('/cart'));
    expect(await screen.findByText('Not available now: Curd')).toBeInTheDocument();
  });
});
