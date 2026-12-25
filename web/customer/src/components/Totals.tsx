import type { CartView, TaxView } from '@supermarket/shared';
import type { ReactNode } from 'react';
import { rupees } from '../lib/format.ts';

/** What things cost, for a cart and for an order. */
export function Totals({ itemsTotal, saved = 0, coupon, discount, deliveryFee, taxes, taxTotal, total, totalLabel = 'Total' }:
  Pick<CartView, 'itemsTotal' | 'discount' | 'taxTotal' | 'total'>
  & { saved?: number; coupon?: string; deliveryFee?: number; taxes: TaxView[]; totalLabel?: string }) {
  return (
    <div>
      <dl className="flex flex-col gap-1.5 tabular-nums">
        <Row name="Products">{rupees(itemsTotal)}</Row>
        {discount > 0 && <Row name={coupon ? `Coupon ${coupon}` : 'Discount'}><span className="text-leaf">-{rupees(discount)}</span></Row>}
        <Row name="Delivery">{deliveryFee == null ? <span className="text-quiet">Depends on the address</span> : deliveryFee > 0 ? rupees(deliveryFee) : <span className="text-leaf">Free</span>}</Row>
        <div className="mt-1.5 border-t border-line pt-2.5 text-xl font-bold"><Row name={totalLabel}>{rupees(total)}</Row></div>
      </dl>
      {saved > 0 && <p className="mt-1 font-medium text-leaf">You save {rupees(saved)} on MRP</p>}
      {taxTotal > 0 && (
        <details className="mt-3 text-sm">
          <summary className="text-quiet">Includes {rupees(taxTotal)} GST</summary>
          <table className="mt-2 w-full text-right tabular-nums">
            <thead className="text-quiet"><tr><th className="py-1 text-left font-medium">Rate</th><th className="font-medium">Before tax</th><th className="font-medium">GST</th></tr></thead>
            <tbody>
              {taxes.map((tax) => (
                <tr key={tax.rate} className="border-t border-line">
                  <td className="py-1 text-left">{tax.rate}%{tax.cess > 0 && ' and cess'}</td><td>{rupees(tax.taxable)}</td><td>{rupees(tax.tax + tax.cess)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </details>
      )}
    </div>
  );
}

const Row = ({ name, children }: { name: string; children: ReactNode }) =>
  <div className="flex justify-between gap-4"><dt>{name}</dt><dd>{children}</dd></div>;
