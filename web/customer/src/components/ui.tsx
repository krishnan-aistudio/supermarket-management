import { ApiError } from '@supermarket/shared';
import { type ButtonHTMLAttributes, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes, useEffect, useId, useRef } from 'react';
import { X } from 'lucide-react';

const BUTTON = {
  solid: 'bg-beet-fill text-white hover:bg-beet-fill-hover',
  soft: 'bg-beet-soft text-beet hover:bg-line',
  plain: 'text-beet hover:bg-beet-soft',
};

export function buttonClass(look: keyof typeof BUTTON = 'solid', extra = '') {
  return `inline-flex min-h-11 items-center justify-center gap-2 rounded-lg px-5 font-semibold transition-colors disabled:opacity-50 ${BUTTON[look]} ${extra}`;
}

export function Button({ look = 'solid', busy = false, className = '', children, ...rest }:
  ButtonHTMLAttributes<HTMLButtonElement> & { look?: keyof typeof BUTTON; busy?: boolean }) {
  return (
    <button type="button" {...rest} disabled={busy || rest.disabled} aria-busy={busy} className={buttonClass(look, className)}>
      {children}
    </button>
  );
}

const CONTROL =
  'min-h-11 w-full rounded-lg border bg-page px-3 text-ink placeholder:text-quiet/70 focus:border-beet focus:outline-none focus:ring-2 focus:ring-beet/30';

interface FieldProps {
  label: string;
  hint?: ReactNode;
  error?: string;
}

function Labelled({ label, hint, error, id, children }: FieldProps & { id: string; children: ReactNode }) {
  return (
    <div>
      <label htmlFor={id} className="mb-1 block font-medium">{label}</label>
      {children}
      {error ? <p id={`${id}-note`} className="mt-1 text-sm text-alert">{capitalise(error)}</p>
        : hint && <p id={`${id}-note`} className="mt-1 text-sm text-quiet">{hint}</p>}
    </div>
  );
}

export function Field({ label, hint, error, className = '', ...rest }: FieldProps & InputHTMLAttributes<HTMLInputElement>) {
  const id = useId();
  return (
    <Labelled {...{ label, hint, error, id }}>
      <input id={id} aria-invalid={!!error} aria-describedby={error || hint ? `${id}-note` : undefined} {...rest}
        className={`${CONTROL} ${error ? 'border-alert' : 'border-line'} ${className}`} />
    </Labelled>
  );
}

export function Select({ label, hint, error, children, ...rest }: FieldProps & SelectHTMLAttributes<HTMLSelectElement>) {
  const id = useId();
  return (
    <Labelled {...{ label, hint, error, id }}>
      <select id={id} aria-invalid={!!error} {...rest} className={`${CONTROL} ${error ? 'border-alert' : 'border-line'}`}>{children}</select>
    </Labelled>
  );
}

export function Check({ label, ...rest }: { label: ReactNode } & InputHTMLAttributes<HTMLInputElement>) {
  return (
    <label className="flex min-h-10 cursor-pointer items-center gap-3">
      <input type="checkbox" {...rest} className="size-5 shrink-0 accent-(--beet)" />
      <span>{label}</span>
    </label>
  );
}

/** Says what went wrong, for anything that is not about one particular field. */
export function ErrorNote({ error }: { error: unknown }) {
  if (!error) return null;
  return <p role="alert" className="rounded-lg bg-alert-soft px-4 py-3 text-alert">{messageOf(error)}</p>;
}

export function LoadFailed({ error, retry }: { error: unknown; retry: () => void }) {
  return (
    <div role="alert" className="shell py-16">
      <h1 className="text-2xl font-bold">This page did not load</h1>
      <p className="mt-2 mb-6 text-quiet">{messageOf(error)}</p>
      <Button onClick={retry}>Try again</Button>
    </div>
  );
}

export function messageOf(error: unknown): string {
  return error instanceof ApiError ? error.message : 'Something went wrong. Please try again.';
}

export function fieldsOf(error: unknown): Record<string, string> {
  return error instanceof ApiError ? error.fields : {};
}

const capitalise = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);

/** A native dialog: the browser keeps focus inside, closes it with Escape and returns focus afterwards. */
export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    if (element && !element.open) element.showModal();
    return () => element?.close();
  }, []);
  return (
    <dialog ref={dialog} aria-label={title} onCancel={(e) => { e.preventDefault(); onClose(); }}
      onClick={(e) => { if (e.target === dialog.current) onClose(); }}
      className="m-0 mt-auto max-h-[92dvh] w-full max-w-none overflow-hidden rounded-t-2xl bg-page text-ink backdrop:bg-black/50 md:m-auto md:max-w-xl md:rounded-2xl">
      <div className="flex max-h-[92dvh] flex-col">
        <div className="flex items-center justify-between border-b border-line py-2 pr-2 pl-5">
          <h2 className="text-lg font-bold">{title}</h2>
          <button type="button" onClick={onClose} aria-label="Close" className="grid size-11 place-items-center rounded-lg hover:bg-raised">
            <X size={22} />
          </button>
        </div>
        <div className="overflow-y-auto p-5">{children}</div>
      </div>
    </dialog>
  );
}
