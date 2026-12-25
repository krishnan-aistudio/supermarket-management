import type { AddressRequest, AddressResponse } from '@supermarket/shared';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { MapPin, Plus } from 'lucide-react';
import { useState } from 'react';
import { MapPicker, type Point } from '../components/MapPicker.tsx';
import { Button, Check, Dialog, ErrorNote, Field, fieldsOf, LoadFailed, Select } from '../components/ui.tsx';
import { phoneNumber } from '../lib/format.ts';
import { addressesQuery } from '../lib/queries.ts';
import { client } from '../lib/shop.ts';
import { useCustomer } from './Account.tsx';

const STATES = ['Andaman and Nicobar Islands', 'Andhra Pradesh', 'Arunachal Pradesh', 'Assam', 'Bihar', 'Chandigarh', 'Chhattisgarh',
  'Dadra and Nagar Haveli and Daman and Diu', 'Delhi', 'Goa', 'Gujarat', 'Haryana', 'Himachal Pradesh', 'Jammu and Kashmir', 'Jharkhand',
  'Karnataka', 'Kerala', 'Ladakh', 'Lakshadweep', 'Madhya Pradesh', 'Maharashtra', 'Manipur', 'Meghalaya', 'Mizoram', 'Nagaland', 'Odisha',
  'Puducherry', 'Punjab', 'Rajasthan', 'Sikkim', 'Tamil Nadu', 'Telangana', 'Tripura', 'Uttar Pradesh', 'Uttarakhand', 'West Bengal'];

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
          <AddressForm address={editing === 'new' ? null : editing} onSaved={async () => { setEditing(null); await reload(); }} />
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

function AddressForm({ address, onSaved }: { address: AddressResponse | null; onSaved: () => Promise<void> }) {
  const user = useCustomer();
  const [point, setPoint] = useState<Point | null>(address?.latitude != null ? { latitude: address.latitude, longitude: address.longitude! } : null);
  const save = useMutation({
    mutationFn: (body: AddressRequest) => address
      ? client.PUT('/api/v1/customers/me/addresses/{id}', { params: { path: { id: address.id } }, body })
      : client.POST('/api/v1/customers/me/addresses', { body }),
    onSuccess: onSaved,
  });
  const errors = fieldsOf(save.error);
  const field = (name: keyof AddressRequest & keyof AddressResponse) =>
    ({ name, defaultValue: (address?.[name] as string | null | undefined) ?? '', error: errors[name] });

  return (
    <form className="flex flex-col gap-4" onSubmit={(e) => {
      e.preventDefault();
      // An empty box means "none", which the API expects as a missing field.
      const text = Object.fromEntries([...new FormData(e.currentTarget)].filter(([, v]) => String(v).trim())) as Record<string, string>;
      const { makeDefault, ...rest } = text;
      save.mutate({ ...(rest as unknown as AddressRequest), makeDefault: makeDefault === 'on', latitude: point?.latitude, longitude: point?.longitude });
    }}>
      <Field label="Name this address" placeholder="Home" required maxLength={40} {...field('label')} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Who receives the order" autoComplete="name" required maxLength={120} {...field('recipientName')} defaultValue={address?.recipientName ?? user.fullName ?? ''} />
        <Field label="Their mobile number" type="tel" autoComplete="tel" required maxLength={20} {...field('recipientPhone')} defaultValue={address?.recipientPhone ?? user.phone} />
      </div>
      <Field label="Flat, house and street" autoComplete="address-line1" required maxLength={200} {...field('line1')} />
      <Field label="Area (optional)" autoComplete="address-line2" maxLength={200} {...field('line2')} />
      <Field label="Landmark (optional)" maxLength={120} placeholder="Opposite the temple" {...field('landmark')} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="PIN code" inputMode="numeric" autoComplete="postal-code" pattern="[1-9][0-9]{5}" title="6 digits" maxLength={6} required {...field('pincode')} />
        <Field label="City" autoComplete="address-level2" required maxLength={80} {...field('city')} />
      </div>
      <Select label="State" autoComplete="address-level1" required {...field('state')}>
        <option value="" disabled>Choose a state</option>
        {STATES.map((state) => <option key={state}>{state}</option>)}
      </Select>
      <MapPicker value={point} onChange={setPoint} />
      <Field label="Delivery instructions (optional)" maxLength={300} placeholder="Leave with the guard" {...field('deliveryInstructions')} />
      {!address?.isDefault && <Check label="Use this address by default" name="makeDefault" />}
      <ErrorNote error={save.error} />
      <Button type="submit" busy={save.isPending}>Save address</Button>
    </form>
  );
}
