import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { session } from '../lib/shop.ts';
import { asha, card, milk, open, page, serve, tokensFor } from './shop.tsx';

const home = { banners: [], categories: [], todaysOffers: [card('Orange')], bestSellers: [card('Bread')] };

describe('home', () => {
  it('invites visitors to sign in and does not ask for personal rows', async () => {
    const server = serve({ 'GET /api/v1/home': home });
    open('/');
    expect(await screen.findByRole('link', { name: 'Orange' })).toHaveAttribute('href', '/product/orange');
    expect(screen.getByText(/shop that knows you/)).toBeInTheDocument();
    expect(server.named('GET /api/v1/home/personal')).toHaveLength(0);
  });

  it('shows customers what they bought before', async () => {
    session.signIn(tokensFor(asha));
    serve({
      'GET /api/v1/home': home,
      'GET /api/v1/home/personal': { recentlyPurchased: [card('Basmati rice')], frequentlyOrdered: [], recommended: [] },
    });
    open('/');
    expect(await screen.findByRole('heading', { name: 'Buy again' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Basmati rice' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Your regulars' })).not.toBeInTheDocument();
  });

  it('says so when the store cannot be reached, and tries again', async () => {
    let broken = true;
    serve({ 'GET /api/v1/home': () => (broken ? { status: 400, body: { detail: 'The store is resting.' } } : { body: home }) });
    open('/');
    expect(await screen.findByText('The store is resting.')).toBeInTheDocument();
    broken = false;
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('link', { name: 'Orange' })).toBeInTheDocument();
  });
});

describe('product list', () => {
  it('sends the chosen filters to the server and keeps them in the address', async () => {
    const server = serve({ 'GET /api/v1/products': page([card('Butter')]) });
    // The search box asks for suggestions at the same address, at a moment of its own, so the last request can be either.
    const asked = () => server.named('GET /api/v1/products').map((r) => r.url.searchParams);
    const at = open('/products?q=butter');
    await screen.findByRole('link', { name: 'Butter' });
    await userEvent.click(screen.getByRole('checkbox', { name: 'On offer' }));
    await waitFor(() => expect(asked().some((p) => p.get('onOffer') === 'true')).toBe(true));
    await userEvent.selectOptions(screen.getByRole('combobox', { name: /sort/i }), 'PRICE_LOW');
    await waitFor(() => expect(asked().some((p) => p.get('onOffer') === 'true' && p.get('sort') === 'PRICE_LOW')).toBe(true));
    expect(at.path()).toBe('/products?q=butter&offer=1&sort=PRICE_LOW');
  });

  it('loads the next page after the first', async () => {
    serve({ 'GET /api/v1/products': ({ url }: { url: URL }) =>
      ({ body: url.searchParams.get('page') === '1' ? page([card('Second')], 1, 2, 2) : page([card('First')], 0, 2, 2) }) });
    open('/products');
    await screen.findByRole('link', { name: 'First' });
    await userEvent.click(screen.getByRole('button', { name: /more/i }));
    expect(await screen.findByRole('link', { name: 'Second' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'First' })).toBeInTheDocument();
  });

  it('marks what is out of stock', async () => {
    serve({ 'GET /api/v1/products': page([card('Pineapple', { inStock: false })]) });
    open('/products');
    const product = (await screen.findByRole('link', { name: 'Pineapple' })).closest('article')!;
    expect(within(product).getByText('Out of stock')).toBeInTheDocument();
    expect(within(product).queryByText(/% off/)).not.toBeInTheDocument();
  });
});

describe('product page', () => {
  it('follows the chosen size', async () => {
    serve({ 'GET /api/v1/products/milk': milk, 'GET /api/v1/products/milk/similar': [] });
    const at = open('/product/milk');
    expect(await screen.findByRole('heading', { name: 'Full cream milk' })).toBeInTheDocument();
    expect(screen.getByText('In stock, 40 available')).toBeInTheDocument();
    expect(screen.getByText(/₹60 per litre/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('radio', { name: /1 L/ }));
    expect(screen.queryByText(/In stock/)).not.toBeInTheDocument();
    expect(screen.getByText('MLK-1L')).toBeInTheDocument();
    expect(at.path()).toBe('/product/milk?size=MLK-1L');
  });

  it('explains when a product is gone', async () => {
    serve({});
    open('/product/old');
    expect(await screen.findByText('This product is no longer sold')).toBeInTheDocument();
  });
});
