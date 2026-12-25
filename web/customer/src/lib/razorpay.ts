import type { PaymentProofRequest, PaymentSession, UserResponse } from '@supermarket/shared';

interface Options {
  key: string;
  order_id: string;
  amount: number;
  currency: string;
  name: string;
  description: string;
  timeout: number;
  prefill: Record<string, string>;
  theme: { color: string };
  modal: { ondismiss: () => void };
  handler: (reply: { razorpay_payment_id: string; razorpay_signature: string }) => void;
}

declare global {
  interface Window {
    Razorpay?: new (options: Options) => { open: () => void };
  }
}

const SCRIPT = 'https://checkout.razorpay.com/v1/checkout.js';

/** Razorpay does not allow its script to be bundled. It is fetched when someone first pays. */
function load(): Promise<void> {
  if (window.Razorpay) return Promise.resolve();
  return new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SCRIPT;
    script.onload = () => resolve();
    script.onerror = () => {
      script.remove();
      reject(new Error('The payment page did not load'));
    };
    document.head.append(script);
  });
}

/** Opens Razorpay's payment page over this one. Gives its proof of payment, or null when the customer closes it. */
export async function payWithRazorpay(session: PaymentSession, order: { number: string; payBefore: string }, user: UserResponse, store: string):
  Promise<PaymentProofRequest | null> {
  await load();
  return new Promise((resolve) => {
    new window.Razorpay!({
      key: session.key,
      order_id: session.providerOrderId,
      amount: session.amount,
      currency: session.currency,
      name: store,
      description: `Order ${order.number}`,
      timeout: Math.max(30, Math.floor((Date.parse(order.payBefore) - Date.now()) / 1000)),
      prefill: { method: session.method.toLowerCase(), contact: user.phone, name: user.fullName ?? '', email: user.email ?? '' },
      theme: { color: '#7a1f4b' },
      modal: { ondismiss: () => resolve(null) },
      handler: (reply) => resolve({ paymentId: reply.razorpay_payment_id, signature: reply.razorpay_signature }),
    }).open();
  });
}
