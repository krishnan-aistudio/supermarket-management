import { useQuery } from '@tanstack/react-query';
import { Search, X } from 'lucide-react';
import { type KeyboardEvent, useEffect, useId, useRef, useState } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router';
import { rupees } from '../lib/format.ts';
import { suggestionsQuery } from '../lib/queries.ts';
import { Picture } from './ProductCard.tsx';

export function SearchBox() {
  const [params] = useSearchParams();
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const inUrl = pathname === '/products' ? params.get('q') ?? '' : '';
  const [text, setText] = useState(inUrl);
  const [asked, setAsked] = useState('');
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const input = useRef<HTMLInputElement>(null);
  const listId = useId();

  // Follows the page when the customer uses the back button or a link.
  useEffect(() => setText(inUrl), [inUrl, pathname]);
  // Waits for a pause in typing, so that each letter does not become a request.
  useEffect(() => {
    const timer = setTimeout(() => setAsked(text.trim()), 180);
    return () => clearTimeout(timer);
  }, [text]);

  const { data } = useQuery(suggestionsQuery(asked));
  const items = open && text.trim().length >= 2 ? data?.items ?? [] : [];

  function leave(to: string) {
    setOpen(false);
    setActive(-1);
    input.current?.blur();
    void navigate(to);
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key === 'Escape') setOpen(false);
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    event.preventDefault();
    if (items.length === 0) return setOpen(true);
    const step = event.key === 'ArrowDown' ? 1 : -1;
    // -1 is the text box itself.
    setActive((active + 1 + step + items.length + 1) % (items.length + 1) - 1);
  }

  return (
    <form role="search" className="relative w-full"
      onBlur={(e) => { if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false); }}
      onSubmit={(e) => {
        e.preventDefault();
        const chosen = items[active];
        if (chosen) leave(`/product/${chosen.slug}`);
        else if (text.trim()) leave(`/products?q=${encodeURIComponent(text.trim())}`);
      }}>
      <Search aria-hidden size={20} className="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 text-quiet" />
      <input ref={input} type="search" value={text} maxLength={100} placeholder="Search for milk, tomatoes, soap…" aria-label="Search products"
        role="combobox" aria-expanded={items.length > 0} aria-controls={listId} aria-autocomplete="list" autoComplete="off" enterKeyHint="search"
        aria-activedescendant={active >= 0 ? `${listId}-${active}` : undefined}
        onChange={(e) => { setText(e.target.value); setOpen(true); setActive(-1); }} onFocus={() => setOpen(true)} onKeyDown={onKeyDown}
        className="h-12 w-full rounded-xl border border-transparent bg-raised pr-11 pl-11 text-ink placeholder:text-quiet focus:border-beet focus:bg-page focus:outline-none [&::-webkit-search-cancel-button]:hidden" />
      {text && (
        <button type="button" aria-label="Clear search" onClick={() => { setText(''); input.current?.focus(); }}
          className="absolute top-1 right-1 grid size-10 place-items-center text-quiet hover:text-ink"><X size={18} /></button>
      )}
      <ul id={listId} role="listbox" aria-label="Suggestions" hidden={items.length === 0}
        className="absolute inset-x-0 top-full z-40 mt-2 overflow-hidden rounded-xl border border-line bg-page py-1 shadow-xl shadow-black/10">
        {items.map((product, i) => (
          <li key={product.id} id={`${listId}-${i}`} role="option" aria-selected={i === active}
            onMouseEnter={() => setActive(i)} onMouseDown={(e) => { e.preventDefault(); leave(`/product/${product.slug}`); }}
            className={`flex cursor-pointer items-center gap-3 px-3 py-2 ${i === active ? 'bg-raised' : ''}`}>
            <span className="size-11 shrink-0 overflow-hidden rounded-lg bg-raised"><Picture src={product.image?.thumbnailUrl} alt="" /></span>
            <span className="min-w-0 flex-1 truncate font-medium">{product.name}</span>
            <span className="text-quiet tabular-nums">{product.variants[0] && rupees(product.variants[0].sellingPrice)}</span>
          </li>
        ))}
      </ul>
    </form>
  );
}
