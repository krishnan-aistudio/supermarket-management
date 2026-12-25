import { ApiError, type CheckoutOptions, type PlaceOrderRequest, type UserResponse } from '@supermarket/shared';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { type InputHTMLAttributes, type ReactNode, useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import { AddressForm } from '../components/AddressForm.tsx';
import { useTitle } from '../components/Layout.tsx';
import { usePayment } from '../components/Payment.tsx';
import { Totals } from '../components/Totals.tsx';
import { Button, Dialog, ErrorNote, LoadFailed } from '../components/ui.tsx';
import { dayName, rupees, timeRange } from '../lib/format.ts';
import { addressesQuery, cartQuery, checkoutQuery, type DeliveryType } from '../lib/queries.ts';
import { client, useUser } from '../lib/shop.ts';

type Method = PlaceOrderRequest['paymentMethod'];
interface Slot { slotId: string; deliveryDate: string }

/** Names this checkout, so that sending the order twice cannot place it twice. */
const newKey = () => Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, '0')).join('');

export function Checkout() {
  const user = useUser();
  useTitle('Checkout');
  return user ? <Form user={user} /> : <Navigate to="/sign-in?next=/checkout" replace />;
}

function Form({ user }: { user: UserResponse }) {
  const queries = useQueryClient();
  const navigate = useNavigate();
  const [key] = useState(newKey);
  const [chosenAddress, setAddress] = useState<string>();
  const [type, setType] = useState<DeliveryType>('STANDARD');
  const [slot, setSlot] = useState<Slot | null>(null);
  const [chosenMethod, setMethod] = useState<Method>();
  const [adding, setAdding] = useState(false);

  const addresses = useQuery(addressesQuery(user.id));
  const address = addresses.data?.find((a) => a.id === chosenAddress) ?? addresses.data?.find((a) => a.isDefault) ?? addresses.data?.[0];
  const options = useQuery(checkoutQuery(user.id, address?.id));
  const express = options.data?.expressFee != null && type === 'EXPRESS';
  const cart = useQuery({ ...cartQuery(user.id, address?.id, express ? 'EXPRESS' : 'STANDARD'), placeholderData: keepPreviousData });
  const method = chosenMethod ?? (options.data?.onlinePayment === false ? 'COD' : undefined);

  const { pay, dialog } = usePayment(user);
  const place = useMutation({
    mutationFn: async (body: PlaceOrderRequest) =>
      (await client.POST('/api/v1/orders', { params: { header: { 'Idempotency-Key': key } }, body })).data!,
    onSuccess: async (order) => {
      // Whatever happens to the payment, the order's own page takes over from here.
      if (order.payBefore) await pay.mutateAsync(order).catch(() => undefined);
      void navigate(`/account/orders/${order.id}`, { replace: true, state: { placed: true } });
      void queries.invalidateQueries({ queryKey: ['mine', user.id] });
    },
    onError: (error) => {
      if (!(error instanceof ApiError)) return;
      if (error.code === 'SLOT_FULL' || error.code === 'SLOT_CLOSED') setSlot(null);
      if (error.status === 409) {
        void queries.invalidateQueries({ queryKey: ['mine', user.id, 'cart'] });
        void queries.invalidateQueries({ queryKey: ['mine', user.id, 'checkout'] });
      }
    },
  });

  const failed = [addresses, cart, options].find((query) => query.isError);
  if (failed) return <LoadFailed error={failed.error} retry={() => void failed.refetch()} />;
  if (!addresses.data || !cart.data) return <div className="shell pt-6"><div className="skeleton h-96" /></div>;
  // Placing the order empties the cart, while this page is still paying.
  if (cart.data.items.length === 0 && !place.isPending && !place.isSuccess) return <Navigate to="/cart" replace />;

  const missing = !address ? 'Add an address to continue.'
    : !options.data ? ''
    : !options.data.delivers ? 'Choose an address that we deliver to.'
    : !cart.data.canCheckout ? null
    : !express && !slot ? 'Choose a delivery time.'
    : !method ? 'Choose how to pay.' : undefined;

  return (
    <div className="shell pt-6">
      <h1 className="mb-6 text-3xl font-bold">Checkout</h1>
      <div className="grid gap-10 lg:grid-cols-[1fr_22rem] lg:gap-16">
        <div className="flex min-w-0 flex-col gap-10">
          <fieldset className="min-w-0">
            <Legend>Deliver to</Legend>
            <div className="flex flex-col gap-2">
              {addresses.data.map((a) => (
                <Choice key={a.id} name="address" checked={a.id === address?.id} onChange={() => { setAddress(a.id); setSlot(null); }}>
                  <span className="font-semibold">{a.label}</span>
                  <span className="text-quiet">{[a.line1, a.line2, a.city, a.pincode].filter(Boolean).join(', ')}</span>
                </Choice>
              ))}
            </div>
            <Button look="plain" className="mt-2 -ml-3 px-3!" onClick={() => setAdding(true)}><Plus size={20} aria-hidden />Add address</Button>
          </fieldset>

          {address && options.data && !options.data.delivers && (
            <p role="alert" className="rounded-lg bg-alert-soft px-4 py-3 text-alert">We do not deliver to {address.pincode} yet. Choose another address.</p>
          )}
          {address && !options.data && <div className="skeleton h-48" />}
          {options.data?.delivers && (
            <>
              <When options={options.data} {...{ express, setType, slot, setSlot }} />
              <fieldset className="min-w-0">
                <Legend>Pay with</Legend>
                <div className="flex flex-col gap-2">
                  {options.data.onlinePayment && (
                    <>
                      <Choice name="method" checked={method === 'UPI'} onChange={() => setMethod('UPI')}><span className="font-semibold">UPI</span></Choice>
                      <Choice name="method" checked={method === 'CARD'} onChange={() => setMethod('CARD')}><span className="font-semibold">Credit or debit card</span></Choice>
                    </>
                  )}
                  <Choice name="method" checked={method === 'COD'} onChange={() => setMethod('COD')}>
                    <span className="font-semibold">Cash on delivery</span><span className="text-quiet">Pay when your order arrives</span>
                  </Choice>
                </div>
              </fieldset>
            </>
          )}
        </div>

        <section aria-label="Summary" className="self-start lg:sticky lg:top-28">
          <h2 className="mb-3 text-xl font-bold">{cart.data.items.length} {cart.data.items.length === 1 ? 'product' : 'products'}</h2>
          <Totals {...cart.data} coupon={cart.data.coupon?.code} deliveryFee={cart.data.delivery?.fee} totalLabel="To pay" />
          <div className="mt-5 flex flex-col gap-3">
            <ErrorNote error={place.error} />
            {missing === null && (
              <p className="rounded-lg bg-raised px-4 py-3">
                {cart.data.delivery && cart.data.delivery.shortOfMinimum > 0
                  ? `The smallest order here is ${rupees(cart.data.delivery.minOrderValue)}. Add ${rupees(cart.data.delivery.shortOfMinimum)} more. `
                  : 'Something in your cart has changed. '}
                <Link to="/cart" className="font-semibold text-beet underline">Back to cart</Link>
              </p>
            )}
            {missing && <p id="missing" className="text-quiet">{missing}</p>}
            <Button className="min-h-13 w-full text-lg" busy={place.isPending} aria-describedby={missing ? 'missing' : undefined}
              disabled={missing !== undefined || cart.isPlaceholderData}
              onClick={() => place.mutate({
                addressId: address!.id, deliveryType: express ? 'EXPRESS' : 'STANDARD', ...(express ? {} : slot!), paymentMethod: method!,
                expectedTotal: cart.data.total,
              })}>
              {method === 'UPI' || method === 'CARD' ? `Pay ${rupees(cart.data.total)}` : 'Place order'}
            </Button>
          </div>
        </section>
      </div>

      {adding && (
        <Dialog title="Add address" onClose={() => setAdding(false)}>
          <AddressForm user={user} address={null} onSaved={async (saved) => {
            await queries.invalidateQueries({ queryKey: addressesQuery(user.id).queryKey });
            setAddress(saved.id);
            setSlot(null);
            setAdding(false);
          }} />
        </Dialog>
      )}
      {dialog}
    </div>
  );
}

function When({ options, express, setType, slot, setSlot }: {
  options: CheckoutOptions; express: boolean; setType: (type: DeliveryType) => void; slot: Slot | null; setSlot: (slot: Slot | null) => void;
}) {
  const [openDay, setOpenDay] = useState<string>();
  const day = options.slots.find((d) => d.date === (openDay ?? slot?.deliveryDate)) ?? options.slots[0];
  return (
    <fieldset className="min-w-0">
      <Legend>When</Legend>
      {options.expressFee != null && (
        <div className="mb-4 flex flex-col gap-2">
          <Choice name="type" checked={express} onChange={() => setType('EXPRESS')}>
            <span className="font-semibold">Express</span><span className="text-quiet">As soon as we can, {options.expressFee > 0 ? rupees(options.expressFee) : 'free'}</span>
          </Choice>
          <Choice name="type" checked={!express} onChange={() => setType('STANDARD')}>
            <span className="font-semibold">Choose a time</span>
            <span className="text-quiet">
              {options.standardFee ? `${rupees(options.standardFee)}${options.freeDeliveryThreshold != null ? `, free from ${rupees(options.freeDeliveryThreshold)}` : ''}` : 'Free'}
            </span>
          </Choice>
        </div>
      )}
      {!express && (day ? (
        <>
          <div role="group" aria-label="Day" className="rail -mx-4 mb-3 auto-cols-max gap-2 px-4 md:mx-0 md:px-0">
            {options.slots.map((d) => (
              <button key={d.date} type="button" aria-pressed={d === day} onClick={() => setOpenDay(d.date)}
                className="min-h-11 rounded-lg px-4 font-medium hover:bg-raised aria-pressed:bg-beet-soft aria-pressed:font-semibold aria-pressed:text-beet">{dayName(d.date)}</button>
            ))}
          </div>
          <div className="grid gap-2 sm:grid-cols-2">
            {day.slots.map((s) => (
              <Choice key={s.id + day.date} name="slot" disabled={s.full} checked={slot?.slotId === s.id && slot.deliveryDate === day.date}
                onChange={() => setSlot({ slotId: s.id, deliveryDate: day.date })}>
                <span className="font-semibold">{timeRange(s)}</span>{s.full && <span className="text-quiet">Full</span>}
              </Choice>
            ))}
          </div>
        </>
      ) : <p className="text-quiet">All delivery times for the coming days are taken. Please try again tomorrow.</p>)}
    </fieldset>
  );
}

const Legend = ({ children }: { children: ReactNode }) => <legend className="mb-3 text-xl font-bold">{children}</legend>;

function Choice({ children, ...input }: InputHTMLAttributes<HTMLInputElement>) {
  return (
    <label className="flex min-h-13 cursor-pointer items-center gap-3 rounded-xl border-2 border-line px-4 py-2.5 has-checked:border-beet has-checked:bg-beet-soft has-disabled:cursor-default has-disabled:opacity-50 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-beet">
      <input type="radio" {...input} className="size-5 shrink-0 accent-(--beet) focus-visible:outline-none" />
      <span className="flex min-w-0 flex-1 flex-wrap justify-between gap-x-4">{children}</span>
    </label>
  );
}
