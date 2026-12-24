import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { useTitle } from '../components/Layout.tsx';
import { Picture } from '../components/ProductCard.tsx';
import { LoadFailed } from '../components/ui.tsx';
import { categoriesQuery } from '../lib/queries.ts';

export function Categories() {
  const { data, error, isError, refetch } = useQuery(categoriesQuery);
  useTitle('Categories');
  if (isError) return <LoadFailed error={error} retry={() => void refetch()} />;
  return (
    <div className="shell pt-6">
      <h1 className="mb-6 text-3xl font-bold">Categories</h1>
      <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {data?.map((category) => (
          <li key={category.id} className="relative flex items-center gap-4 rounded-2xl bg-raised p-3">
            <span className="size-20 shrink-0 overflow-hidden rounded-xl"><Picture src={category.image?.thumbnailUrl} alt="" eager /></span>
            <div className="min-w-0">
              <Link to={`/category/${category.slug}`} className="text-lg font-semibold after:absolute after:inset-0 after:rounded-2xl hover:text-beet">
                {category.name}
              </Link>
              {category.children.length > 0 && (
                <p className="text-sm text-quiet">
                  {category.children.map((child, i) => (
                    <span key={child.id}>{i > 0 && ', '}
                      <Link to={`/category/${child.slug}`} className="relative z-10 underline-offset-2 hover:text-ink hover:underline">{child.name}</Link>
                    </span>
                  ))}
                </p>
              )}
            </div>
          </li>
        )) ?? Array.from({ length: 12 }, (_, i) => <li key={i} className="skeleton h-26 rounded-2xl" />)}
      </ul>
    </div>
  );
}
