import type { AddressResponse } from '@supermarket/shared';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { MapPin, Plus } from 'lucide-react';
import { useState } from 'react';
import { AddressForm } from '../components/AddressForm.tsx';
import { Button, Dialog, ErrorNote, LoadFailed } from '../components/ui.tsx';
import { phoneNumber } from '../lib/format.ts';
import { addressesQuery } from '../lib/queries.ts';
import { client } from '../lib/shop.ts';
import { useCustomer } from './Account.tsx';

export function Addresses() {
  const user = useCustomer();
  const queries = useQueryClient();
  const query = addressesQuery(user.id);
  const { data, error, isError, refetch } = useQuery(query);
  const [editing, setEditing] = useState<AddressResponse | 'new' | null>(null);
  const [deleting, setDeleting] = useState<AddressResponse | null>(null);
  const reload = () => queries.invalidateQueries({ queryKey: query.queryKey });

  const makeDefault = useMutation({
    mutationFn: (id: string) => client.POST('/api/v1/customers/me/addresses/{id}/default', { params: { path: { id } } }),
    onSuccess: reload,
  });
  const remove = useMutation({
    mutationFn: (id: string) => client.DELETE('/api/v1/customers/me/addresses/{id}', { params: { path: { id } } }),
    onSuccess: async () => {
      setDeleting(null);
      await reload();
    },
  });

  if (isError) return <LoadFailed error={error} retry={() => void refetch()} />;
  return (
    <>
      <ErrorNote error={makeDefault.error} />
      {data?.length === 0 && <p className="mb-5 text-quiet">Save the places you order to, such as home and work.</p>}
      <ul className="flex flex-col gap-3">
        {data?.map((a) => (
          <li key={a.id} className="rounded-xl border border-line p-5">
            <h2 className="flex flex-wrap items-center gap-2 text-lg font-bold tracking-normal">
              {a.label}
              {a.isDefault && <span className="rounded-md bg-beet-soft px-2 py-0.5 text-sm font-semibold text-beet">Default</span>}
            </h2>
            <p className="mt-1">{[a.line1, a.line2, a.landmark, a.city, `${a.state} ${a.pincode}`].filter(Boolean).join(', ')}</p>
            <p className="text-quiet">{a.recipientName}, {phoneNumber(a.recipientPhone)}</p>
            {a.latitude != null && <p className="mt-1 flex items-center gap-1 text-sm text-leaf"><MapPin size={15} aria-hidden />Location saved</p>}
            <div className="mt-3 -ml-3 flex flex-wrap">
              <Button look="plain" className="px-3!" aria-label={`Edit ${a.label}`} onClick={() => setEditing(a)}>Edit</Button>
              {!a.isDefault && <Button look="plain" className="px-3!" aria-label={`Make ${a.label} the default`} onClick={() => makeDefault.mutate(a.id)}>Make default</Button>}
              <Button look="plain" className="px-3!" aria-label={`Delete ${a.label}`} onClick={() => { remove.reset(); setDeleting(a); }}>Delete</Button>
            </div>
          </li>
        )) ?? <li className="skeleton h-40" />}
      </ul>
      {data && <Button className="mt-5" onClick={() => setEditing('new')}><Plus size={20} aria-hidden />Add address</Button>}

      {editing && (
        <Dialog title={editing === 'new' ? 'Add address' : `Edit ${editing.label}`} onClose={() => setEditing(null)}>
          <AddressForm user={user} address={editing === 'new' ? null : editing} onSaved={async () => { setEditing(null); await reload(); }} />
        </Dialog>
      )}
      {deleting && (
        <Dialog title={`Delete ${deleting.label}?`} onClose={() => setDeleting(null)}>
          <p className="mb-5">{deleting.line1}, {deleting.city} will be removed from your addresses.</p>
          <ErrorNote error={remove.error} />
          <div className="mt-4 flex gap-3">
            <Button busy={remove.isPending} onClick={() => remove.mutate(deleting.id)}>Delete address</Button>
            <Button look="soft" onClick={() => setDeleting(null)}>Keep it</Button>
          </div>
        </Dialog>
      )}
    </>
  );
}
