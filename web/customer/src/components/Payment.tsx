import type { OrderDetail, PaymentProofRequest, PaymentSession, UserResponse } from '@supermarket/shared';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { paymentMethod, rupees } from '../lib/format.ts';
import { orderQuery } from '../lib/queries.ts';
import { payWithRazorpay } from '../lib/razorpay.ts';
import { client, useStore } from '../lib/shop.ts';
import { Button, Dialog, ErrorNote } from './ui.tsx';

type Resolve = (proof: PaymentProofRequest | null) => void;

/**
 * Takes the online payment of an order. Show `dialog` on the page that calls this. The order page finds out by itself when a
 * payment arrives that this browser never heard back about.
 */
export function usePayment(user: UserResponse) {
  const queries = useQueryClient();
  const store = useStore()?.name ?? 'Supermarket';
  const [simulated, setSimulated] = useState<{ session: PaymentSession; resolve: Resolve } | null>(null);

  const pay = useMutation({
    mutationFn: async (order: Pick<OrderDetail, 'id' | 'orderNumber' | 'payBefore'>) => {
      const path = { id: order.id };
      const session = (await client.POST('/api/v1/orders/{id}/payment', { params: { path } })).data!;
      const proof = session.provider === 'SIMULATOR'
        ? await new Promise<PaymentProofRequest | null>((resolve) => setSimulated({ session, resolve }))
        : await payWithRazorpay(session, { number: order.orderNumber, payBefore: order.payBefore! }, user, store);
      setSimulated(null);
      if (proof) {
        const paid = (await client.POST('/api/v1/orders/{id}/payment/confirm', { params: { path }, body: proof })).data!;
        queries.setQueryData(orderQuery(user.id, order.id).queryKey, paid);
      }
    },
  });
  return { pay, dialog: simulated && <SimulatedPayment {...simulated} /> };
}

/** Takes the place of the gateway's page during development. */
function SimulatedPayment({ session, resolve }: { session: PaymentSession; resolve: Resolve }) {
  const attempt = useMutation({
    mutationFn: async (succeed: boolean) =>
      (await client.POST('/api/v1/payments/simulator/{providerOrderId}', { params: { path: { providerOrderId: session.providerOrderId } }, body: { succeed } })).data!,
    onSuccess: resolve,
  });
  return (
    <Dialog title="Pretend payment" onClose={() => resolve(null)}>
      <p>This shop is in test mode. No money moves.</p>
      <p className="my-5 text-2xl font-bold">{rupees(session.amount / 100)} <span className="text-base font-normal text-quiet">by {paymentMethod[session.method]}</span></p>
      <ErrorNote error={attempt.error} />
      <div className="mt-4 flex flex-wrap gap-3">
        <Button busy={attempt.isPending} onClick={() => attempt.mutate(true)}>Payment works</Button>
        <Button look="soft" busy={attempt.isPending} onClick={() => attempt.mutate(false)}>Payment fails</Button>
      </div>
    </Dialog>
  );
}
