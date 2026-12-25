import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';
import { session } from '../lib/shop.ts';
import { asha, open, serve, tokensFor } from './shop.tsx';

const challenge = { challengeId: 'ch1', expiresInSeconds: 300, resendAfterSeconds: 30 };
const profile = { user: asha, dietaryPreference: 'NONE', substitutionPolicy: 'ASK', allergies: [], marketingOptIn: false };

describe('signing in', () => {
  it('takes a customer back to the page that asked for it', async () => {
    const server = serve({
      'POST /api/v1/auth/request-otp': challenge,
      'POST /api/v1/auth/verify-otp': tokensFor(asha),
      'GET /api/v1/customers/me/profile': profile,
    });
    const at = open('/account/preferences');
    await userEvent.type(await screen.findByLabelText('Mobile number'), '9876543210');
    await userEvent.click(screen.getByRole('button', { name: 'Send code' }));
    await userEvent.type(await screen.findByLabelText('6-digit code'), '123456{Enter}');
    expect(await screen.findByLabelText('People in your home')).toBeInTheDocument();
    expect(at.path()).toBe('/account/preferences');
    expect(server.named('POST /api/v1/auth/verify-otp')[0]!.body).toEqual({ challengeId: 'ch1', code: '123456' });
  });

  it('never leaves this site, whatever the link says', async () => {
    session.signIn(tokensFor(asha));
    serve({ 'GET /api/v1/home': { banners: [], categories: [], todaysOffers: [], bestSellers: [] } });
    const at = open('/sign-in?next=//evil.example');
    await waitFor(() => expect(at.path()).toBe('/'));
  });

  it('shows why a code was refused', async () => {
    serve({
      'POST /api/v1/auth/request-otp': challenge,
      'POST /api/v1/auth/verify-otp': () => ({ status: 400, body: { code: 'OTP_INVALID', detail: 'That code is not right.' } }),
    });
    open('/sign-in');
    await userEvent.type(await screen.findByLabelText('Mobile number'), '9876543210{Enter}');
    await userEvent.type(await screen.findByLabelText('6-digit code'), '000000{Enter}');
    expect(await screen.findByRole('alert')).toHaveTextContent('That code is not right.');
    expect(session.get()).toBeNull();
  });
});

describe('the account', () => {
  beforeEach(() => session.signIn(tokensFor(asha)));

  it('saves a new address, leaving out what was not filled in', async () => {
    const server = serve({
      'GET /api/v1/customers/me/addresses': [],
      'POST /api/v1/customers/me/addresses': () => ({ status: 201, body: {} }),
    });
    open('/account/addresses');
    await userEvent.click(await screen.findByRole('button', { name: 'Add address' }));
    const form = within(screen.getByRole('dialog', { name: 'Add address' }));
    await userEvent.type(form.getByLabelText('Name this address'), 'Home');
    await userEvent.type(form.getByLabelText('Flat, house and street'), '12 Lake View');
    await userEvent.type(form.getByLabelText('PIN code'), '682031');
    await userEvent.type(form.getByLabelText('City'), 'Kochi');
    await userEvent.selectOptions(form.getByLabelText('State'), 'Kerala');
    await userEvent.click(form.getByRole('button', { name: 'Save address' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(server.named('POST /api/v1/customers/me/addresses')[0]!.body).toEqual({
      label: 'Home', recipientName: 'Asha Menon', recipientPhone: '+919876543210', line1: '12 Lake View',
      pincode: '682031', city: 'Kochi', state: 'Kerala', makeDefault: false,
    });
  });

  it('saves food preferences', async () => {
    const server = serve({ 'GET /api/v1/customers/me/profile': profile, 'PUT /api/v1/customers/me/preferences': profile });
    open('/account/preferences');
    await userEvent.selectOptions(await screen.findByLabelText('What does your family eat?'), 'VEGETARIAN');
    await userEvent.type(screen.getByLabelText('Allergies'), 'Peanuts, , milk');
    await userEvent.click(screen.getByRole('button', { name: 'Save preferences' }));
    expect(await screen.findByText('Saved')).toBeInTheDocument();
    expect(server.named('PUT /api/v1/customers/me/preferences')[0]!.body).toMatchObject({ dietaryPreference: 'VEGETARIAN', allergies: ['Peanuts', 'milk'] });
  });

  it('forgets the session on sign out, even if the server fails', async () => {
    serve({ 'GET /api/v1/customers/me/addresses': [], 'POST /api/v1/auth/logout': () => ({ status: 503, body: {} }) });
    open('/account/addresses');
    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }));
    expect(await screen.findByLabelText('Mobile number')).toBeInTheDocument();
    expect(session.get()).toBeNull();
  });
});
