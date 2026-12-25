import { Link } from 'react-router';
import { useTitle } from '../components/Layout.tsx';

export function NotFound({ what = 'There is nothing at this address' }: { what?: string }) {
  useTitle('Not found');
  return (
    <div className="shell py-20">
      <h1 className="text-3xl font-bold">{what}</h1>
      <p className="mt-2 mb-6 text-quiet">It may have moved. Search for it above, or start from a category.</p>
      <Link to="/categories" className="font-semibold text-beet hover:underline">Browse categories</Link>
    </div>
  );
}
