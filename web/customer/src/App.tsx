import { ApiError } from '@supermarket/shared';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { createBrowserRouter, type RouteObject, RouterProvider, useRouteError } from 'react-router';
import { Layout } from './components/Layout.tsx';
import { LoadFailed } from './components/ui.tsx';
import { Account, Details, Preferences } from './pages/Account.tsx';
import { Cart } from './pages/Cart.tsx';
import { Categories } from './pages/Categories.tsx';
import { Home } from './pages/Home.tsx';
import { NotFound } from './pages/NotFound.tsx';
import { Order } from './pages/Order.tsx';
import { Orders } from './pages/Orders.tsx';
import { Product } from './pages/Product.tsx';
import { Products } from './pages/Products.tsx';
import { SetPassword, SignIn } from './pages/SignIn.tsx';

export const createQueries = () => new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      // Trying again helps with a bad connection, not with a request the server understood and refused.
      retry: (failures, error) => failures < 2 && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
    },
  },
});

export const routes: RouteObject[] = [{
  element: <Layout />,
  HydrateFallback: () => null,
  errorElement: <Crashed />,
  children: [
    { index: true, element: <Home /> },
    { path: 'categories', element: <Categories /> },
    { path: 'category/:slug', element: <Products /> },
    { path: 'products', element: <Products /> },
    { path: 'product/:slug', element: <Product /> },
    { path: 'cart', element: <Cart /> },
    // Loaded on demand, because the address form brings the map with it.
    { path: 'checkout', lazy: async () => ({ Component: (await import('./pages/Checkout.tsx')).Checkout }) },
    { path: 'sign-in', element: <SignIn /> },
    { path: 'account/set-password', element: <SetPassword /> },
    {
      path: 'account',
      element: <Account />,
      children: [
        { index: true, element: <Details /> },
        { path: 'orders', element: <Orders /> },
        { path: 'orders/:id', element: <Order /> },
        { path: 'addresses', lazy: async () => ({ Component: (await import('./pages/Addresses.tsx')).Addresses }) },
        { path: 'preferences', element: <Preferences /> },
      ],
    },
    { path: '*', element: <NotFound /> },
  ],
}];

function Crashed() {
  return <LoadFailed error={useRouteError()} retry={() => window.location.reload()} />;
}

export function App() {
  return <QueryClientProvider client={queries}><RouterProvider router={router} /></QueryClientProvider>;
}

const queries = createQueries();
const router = createBrowserRouter(routes);
