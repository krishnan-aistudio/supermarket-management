import { ApiError, type IssueView, type OrderDetail, type ReportRequest, type UserResponse } from '@supermarket/shared';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ChevronLeft } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import { useTitle } from '../components/Layout.tsx';
import { usePayment } from '../components/Payment.tsx';
import { Picture } from '../components/ProductCard.tsx';
import { Tracking } from '../components/Tracking.tsx';
import { Totals } from '../components/Totals.tsx';
import { Button, Dialog, ErrorNote, Field, LoadFailed, Select } from '../components/ui.tsx';
import { notify } from '../components/Notices.tsx';
import { dateTime, dayName, orderStatus, paymentMethod, rupees, timeOfDay, timeRange } from '../lib/format.ts';
import { cartQuery, orderQuery } from '../lib/queries.ts';
import { client } from '../lib/shop.ts';
import { useTracking } from '../lib/tracking.ts';
import { useCustomer } from './Account.tsx';
import { NotFound } from './NotFound.tsx';

export function Order() {
  const user = useCustomer();
  const { id = '' } = useParams();
  const { data, error, isError, refetch } = useQuery(orderQuery(user.id, id));
  useTitle(data && `Order ${data.orderNumber}`);
  if (isError && !data) {
    return error instanceof ApiError && error.status === 404 ? <NotFound what="We cannot find this order" /> : <LoadFailed error={error} retry={() => void refetch()} />;
  }
  return data ? <Details order={data} user={user} /> : <div className="skeleton h-96" />;
}

function Details({ order, user }: { order: OrderDetail; user: UserResponse }) {
  const justPlaced = !!(useLocation().state as { placed?: boolean } | null)?.placed;
  const [open, setOpen] = useState<'cancel' | 'report' | null>(null);
  const { pay, dialog } = usePayment(user);
  const tracking = useTracking(user.id, order);
  const { delivery, address } = order;
  const when = delivery.type === 'EXPRESS' ? 'Express' : `${dayName(delivery.date!)}, ${timeRange({ startsAt: delivery.startsAt!, endsAt: delivery.endsAt! })}`;
  return (
    <article>
      <Link to="/account/orders" className="mb-3 inline-flex items-center gap-1 font-semibold text-beet hover:underline"><ChevronLeft size={18} aria-hidden />All orders</Link>
      <h2 className="text-2xl font-bold">
        {order.payBefore ? 'Waiting for your payment' : justPlaced && order.status === 'ORDER_PLACED' ? 'Thank you. We have your order.' : orderStatus[order.status]}
      </h2>
      <p className="text-quiet">{order.orderNumber}, placed {dateTime(order.placedAt)}</p>

      {order.payBefore && (
        <div className="mt-4 rounded-xl bg-raised p-5">
          <p className="mb-4">We are holding your products until {timeOfDay(order.payBefore)}. If the payment has not arrived by then, the order is cancelled.</p>
          <ErrorNote error={pay.error} />
          <Button className="mt-1" busy={pay.isPending} onClick={() => pay.mutate(order)}>Pay {rupees(order.total)}</Button>
        </div>
      )}
      {order.cancellationReason && <p className="mt-4 rounded-xl bg-raised px-5 py-4">Reason: {order.cancellationReason}</p>}

      {tracking && <Tracking tracking={tracking} />}

      <Actions order={order} userId={user.id} open={setOpen} />

      <Section title="Progress">
        <ol className="relative flex flex-col gap-3 border-l-2 border-line pl-5">
          {order.timeline.map((entry, i) => (
            <li key={i} className="relative">
              <span aria-hidden className={`absolute top-1.5 -left-[1.69rem] size-3 rounded-full ${i === order.timeline.length - 1 ? 'bg-beet' : 'bg-line'}`} />
              <span className={i === order.timeline.length - 1 ? 'font-semibold' : ''}>{orderStatus[entry.status]}</span>{' '}
              <time dateTime={entry.at} className="text-sm text-quiet">{dateTime(entry.at)}</time>
            </li>
          ))}
        </ol>
      </Section>

      <Section title="Products">
        <ul>
          {order.items.map((item) => {
            const got = item.pickedQuantity ?? item.quantity;
            return (
              <li key={item.id} className="flex items-center gap-4 border-b border-line py-3 first:pt-0">
                <span className="size-14 shrink-0 overflow-hidden rounded-lg bg-raised"><Picture src={item.image?.thumbnailUrl} alt="" /></span>
                <div className="min-w-0 flex-1">
                  <p className="font-semibold">{item.slug ? <Link to={`/product/${item.slug}`} className="hover:underline">{item.name}</Link> : item.name}</p>
                  <p className="text-sm text-quiet tabular-nums">{item.variantName}, {item.quantity} × {rupees(item.unitPrice)}</p>
                  {got < item.quantity && <p className="text-sm font-medium text-alert">{got > 0 ? `Only ${got} available` : 'Not available'}. You do not pay for the rest.</p>}
                </div>
                <p className="font-semibold tabular-nums">{rupees(item.lineTotal + item.discount)}</p>
              </li>
            );
          })}
        </ul>
        <div className="mt-4 ml-auto max-w-sm"><Totals {...order} coupon={order.couponCode} /></div>
      </Section>

      <Section title="Delivery">
        <p className="font-semibold">{when}</p>
        <p>{[address.line1, address.line2, address.landmark, address.city, `${address.state} ${address.pincode}`].filter(Boolean).join(', ')}</p>
        <p className="text-quiet">{address.recipientName}</p>
      </Section>

      <Section title="Payment">
        <p>{paymentMethod[order.paymentMethod]}{PAYMENT[order.paymentStatus]}</p>
        {order.refunds.map((refund) => (
          <p key={refund.id} className="mt-2">
            <span className="font-semibold">Refund of {rupees(refund.amount)}</span>, {REFUND[refund.status]}<br /><span className="text-sm text-quiet">{refund.reason}</span>
          </p>
        ))}
      </Section>

      {order.issues.length > 0 && (
        <Section title="Reported problems">
          <ul className="flex flex-col gap-3">
            {order.issues.map((issue) => (
              <li key={issue.id}>
                <p className="font-semibold">{issue.itemName}: {ISSUE[issue.type].toLowerCase()} ({issue.quantity})</p>
                <p className="text-quiet">{ISSUE_STATUS[issue.status]}{issue.resolution && `. ${issue.resolution}`}</p>
              </li>
            ))}
          </ul>
        </Section>
      )}

      {open === 'cancel' && <Cancel order={order} userId={user.id} close={() => setOpen(null)} />}
      {open === 'report' && <Report order={order} userId={user.id} close={() => setOpen(null)} />}
      {dialog}
    </article>
  );
}

const PAYMENT: Record<OrderDetail['paymentStatus'], string> = {
  PENDING: ', not paid yet', PAID: ', paid', FAILED: ', not paid', PARTIALLY_REFUNDED: ', partly refunded', REFUNDED: ', refunded',
};
const REFUND: Record<OrderDetail['refunds'][number]['status'], string> = {
  REQUESTED: 'on its way', PROCESSING: 'on its way', COMPLETED: 'sent. Banks can take a few days to show it.',
  FAILED: 'delayed. The store is looking into it.', REJECTED: 'not possible. Please ask the store.',
};
const ISSUE: Record<IssueView['type'], string> = {
  MISSING: 'Missing', DAMAGED: 'Damaged', EXPIRED: 'Past its date', WRONG_ITEM: 'Wrong product',
};
const ISSUE_STATUS: Record<IssueView['status'], string> = { OPEN: 'The store is looking at it', APPROVED: 'Accepted', REJECTED: 'Not accepted' };

const Section = ({ title, children }: { title: string; children: ReactNode }) =>
  <section className="mt-8 border-t border-line pt-6"><h3 className="mb-4 text-xl font-bold">{title}</h3>{children}</section>;

function Actions({ order, userId, open }: { order: OrderDetail; userId: string; open: (what: 'cancel' | 'report') => void }) {
  const queries = useQueryClient();
  const navigate = useNavigate();
  const path = { id: order.id };
  const reorder = useMutation({
    mutationFn: async () => (await client.POST('/api/v1/orders/{id}/reorder', { params: { path } })).data!,
    onSuccess: async ({ unavailable }) => {
      await queries.invalidateQueries({ queryKey: cartQuery(userId).queryKey });
      if (unavailable.length) notify(`Not available now: ${unavailable.join(', ')}`);
      void navigate('/cart');
    },
  });
  const invoice = useMutation({
    mutationFn: async () => (await client.GET('/api/v1/orders/{id}/invoice', { params: { path }, parseAs: 'blob' })).data as unknown as Blob,
    onSuccess: (file) => {
      const link = document.createElement('a');
      link.href = URL.createObjectURL(file);
      link.download = `invoice-${order.invoiceNumber}.pdf`;
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 60_000);
    },
  });
  return (
    <div className="mt-5">
      <ErrorNote error={reorder.error ?? invoice.error} />
      <div className="mt-2 flex flex-wrap gap-2">
        <Button look="soft" busy={reorder.isPending} onClick={() => reorder.mutate()}>Order again</Button>
        {order.invoiceNumber && <Button look="soft" busy={invoice.isPending} onClick={() => invoice.mutate()}>Download invoice</Button>}
        {order.canReportIssue && <Button look="soft" onClick={() => open('report')}>Report a problem</Button>}
        {order.canCancel && <Button look="plain" onClick={() => open('cancel')}>Cancel order</Button>}
      </div>
    </div>
  );
}

interface ActionProps { order: OrderDetail; userId: string; close: () => void }

function useShow({ order, userId, close }: ActionProps) {
  const queries = useQueryClient();
  return (changed: OrderDetail) => {
    queries.setQueryData(orderQuery(userId, order.id).queryKey, changed);
    void queries.invalidateQueries({ queryKey: ['mine', userId, 'orders'] });
    close();
  };
}

const REASONS = ['I ordered by mistake', 'I want to change something', 'Delivery is too late', 'I no longer need it'];

function Cancel(props: ActionProps) {
  const { order, close } = props;
  const cancel = useMutation({
    mutationFn: async (reason: string) => (await client.POST('/api/v1/orders/{id}/cancel', { params: { path: { id: order.id } }, body: { reason } })).data!,
    onSuccess: useShow(props),
  });
  return (
    <Dialog title="Cancel this order?" onClose={close}>
      <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); cancel.mutate(String(new FormData(e.currentTarget).get('reason'))); }}>
        <Select label="Why?" name="reason">{REASONS.map((reason) => <option key={reason}>{reason}</option>)}</Select>
        {order.paymentStatus === 'PAID' && <p>We will refund {rupees(order.total)} to the account you paid from.</p>}
        <ErrorNote error={cancel.error} />
        <div className="flex flex-wrap gap-3">
          <Button type="submit" busy={cancel.isPending}>Cancel order</Button><Button look="soft" onClick={close}>Keep it</Button>
        </div>
      </form>
    </Dialog>
  );
}

/** Phones take pictures that are far larger than anyone needs to see a torn pack. */
async function shrink(photo: File): Promise<Blob> {
  try {
    const picture = await createImageBitmap(photo);
    const scale = Math.min(1, 1600 / Math.max(picture.width, picture.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(picture.width * scale);
    canvas.height = Math.round(picture.height * scale);
    canvas.getContext('2d')!.drawImage(picture, 0, 0, canvas.width, canvas.height);
    return await new Promise((resolve) => canvas.toBlob((small) => resolve(small ?? photo), 'image/jpeg', 0.85));
  } catch {
    // Not a picture this browser can read. The server says what it takes.
    return photo;
  }
}

function Report(props: ActionProps) {
  const { order, close } = props;
  const received = order.items.filter((item) => (item.pickedQuantity ?? item.quantity) > 0);
  const [itemId, setItemId] = useState(received[0]!.id);
  const item = received.find((i) => i.id === itemId)!;
  const report = useMutation({
    mutationFn: async (form: FormData) => {
      const body: ReportRequest = {
        problems: [{
          itemId, type: form.get('type') as IssueView['type'], quantity: Number(form.get('quantity')),
          description: String(form.get('description')).trim() || undefined,
        }],
      };
      const photo = form.get('photo') as File;
      const parts = new FormData();
      parts.append('report', new Blob([JSON.stringify(body)], { type: 'application/json' }));
      if (photo.size > 0) parts.append('file', await shrink(photo));
      return (await client.POST('/api/v1/orders/{id}/issues', {
        params: { path: { id: order.id } }, body: { report: body }, bodySerializer: () => parts,
      })).data!;
    },
    onSuccess: useShow(props),
  });
  return (
    <Dialog title="Report a problem" onClose={close}>
      <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); report.mutate(new FormData(e.currentTarget)); }}>
        <Select label="Which product?" value={itemId} onChange={(e) => setItemId(e.target.value)}>
          {received.map((i) => <option key={i.id} value={i.id}>{i.name}, {i.variantName}</option>)}
        </Select>
        <Select label="What is wrong?" name="type">{Object.entries(ISSUE).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</Select>
        <Field key={itemId} label="How many?" name="quantity" type="number" min={0} max={item.pickedQuantity ?? item.quantity} step="any" required
          defaultValue={item.pickedQuantity ?? item.quantity} inputMode="decimal" />
        <Field label="Tell us more (optional)" name="description" maxLength={500} />
        <Field label="Photo (optional)" name="photo" type="file" accept="image/jpeg,image/png" className="py-2" />
        <ErrorNote error={report.error} />
        <Button type="submit" busy={report.isPending}>Send report</Button>
      </form>
    </Dialog>
  );
}
