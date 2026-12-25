import type { OrderSummary } from '@supermarket/shared';
import { useInfiniteQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { Picture } from '../components/ProductCard.tsx';
import { Button, buttonClass, LoadFailed } from '../components/ui.tsx';
import { dateTime, orderStatus, rupees } from '../lib/format.ts';
import { ordersQuery } from '../lib/queries.ts';
import { useCustomer } from './Account.tsx';

export function Orders() {
  const user = useCustomer();
  const { data, error, isError, refetch, hasNextPage, fetchNextPage, isFetchingNextPage } = useInfiniteQuery(ordersQuery(user.id));
  if (isError) return <LoadFailed error={error} retry={() => void refetch()} />;
  if (!data) return <div className="skeleton h-96" />;
  const orders = data.pages.flatMap((page) => page.items);
  if (orders.length === 0) {
    return <><p className="mb-5 text-quiet">You have not ordered anything yet.</p><Link to="/categories" className={buttonClass()}>Start shopping</Link></>;
  }
  return (
    <>
      <ul className="flex flex-col gap-3">{orders.map((order) => <Row key={order.id} order={order} />)}</ul>
      {hasNextPage && <Button look="soft" className="mt-5" busy={isFetchingNextPage} onClick={() => void fetchNextPage()}>Show older orders</Button>}
    </>
  );
}

function Row({ order }: { order: OrderSummary }) {
  const more = order.itemCount - order.preview.length;
  return (
    <li className="relative rounded-xl border border-line p-4 hover:bg-raised">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <h2 className="font-bold tracking-normal">
          <Link to={`/account/orders/${order.id}`} className="after:absolute after:inset-0 after:rounded-xl focus-visible:outline-none focus-visible:after:outline-2 focus-visible:after:outline-beet">
            {order.awaitingPayment ? 'Waiting for payment' : orderStatus[order.status]}
          </Link>
        </h2>
        <p className="font-bold tabular-nums">{rupees(order.total)}</p>
      </div>
      <p className="text-sm text-quiet">{dateTime(order.placedAt)}, {order.orderNumber}</p>
      <div className="mt-3 flex items-center gap-2">
        {order.preview.map((item, i) => <span key={i} className="size-12 overflow-hidden rounded-lg bg-raised"><Picture src={item.image?.thumbnailUrl} alt={item.name} /></span>)}
        {more > 0 && <span className="text-sm text-quiet">and {more} more</span>}
      </div>
    </li>
  );
}
