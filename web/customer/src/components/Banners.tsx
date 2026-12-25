import type { BannerView } from '@supermarket/shared';
import { type ReactNode } from 'react';
import { Link } from 'react-router';

/** The first banner leads. Others peek in from the right on phones and stack beside it on wide screens. */
export function Banners({ banners }: { banners: BannerView[] | undefined }) {
  if (!banners) return <div className="shell"><div className="skeleton aspect-5/2 rounded-2xl lg:aspect-auto lg:h-80" /></div>;
  if (banners.length === 0) return null;
  const mosaic = banners.length >= 3;
  return (
    <section aria-label="Offers and news" className="shell">
      <div className={`rail -mx-4 auto-cols-[88%] gap-3 px-4 md:mx-0 md:auto-cols-[70%] md:px-0 ${mosaic
        ? 'scroll-px-4 lg:grid-flow-row lg:grid-cols-[2.06fr_1fr] lg:gap-4 lg:overflow-visible lg:[&>*:first-child]:row-span-2 lg:[&>*:nth-child(n+4)]:hidden'
        : 'scroll-px-4 md:scroll-px-0'}`}>
        {banners.map((banner, i) => (
          <BannerLink key={banner.id} banner={banner}>
            <img src={banner.image.url} alt={banner.title} width={1600} height={640} fetchPriority={i === 0 ? 'high' : 'auto'}
              className="aspect-5/2 size-full rounded-2xl object-cover" />
          </BannerLink>
        ))}
      </div>
    </section>
  );
}

function BannerLink({ banner, children }: { banner: BannerView; children: ReactNode }) {
  const className = 'block overflow-hidden rounded-2xl';
  switch (banner.linkType) {
    case 'CATEGORY':
      return <Link to={`/category/${banner.linkValue}`} className={className}>{children}</Link>;
    case 'PRODUCT':
      return <Link to={`/product/${banner.linkValue}`} className={className}>{children}</Link>;
    case 'OFFER':
      return <Link to="/products?offer=1&sort=DISCOUNT" className={className}>{children}</Link>;
    case 'URL':
      return <a href={banner.linkValue} target="_blank" rel="noreferrer" className={className}>{children}</a>;
    default:
      return <div className={className}>{children}</div>;
  }
}
