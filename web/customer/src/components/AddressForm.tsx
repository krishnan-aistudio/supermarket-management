import type { AddressRequest, AddressResponse, UserResponse } from '@supermarket/shared';
import { useMutation } from '@tanstack/react-query';
import { useState } from 'react';
import { client } from '../lib/shop.ts';
import { MapPicker, type Point } from './MapPicker.tsx';
import { Button, Check, ErrorNote, Field, fieldsOf, Select } from './ui.tsx';

const STATES = ['Andaman and Nicobar Islands', 'Andhra Pradesh', 'Arunachal Pradesh', 'Assam', 'Bihar', 'Chandigarh', 'Chhattisgarh',
  'Dadra and Nagar Haveli and Daman and Diu', 'Delhi', 'Goa', 'Gujarat', 'Haryana', 'Himachal Pradesh', 'Jammu and Kashmir', 'Jharkhand',
  'Karnataka', 'Kerala', 'Ladakh', 'Lakshadweep', 'Madhya Pradesh', 'Maharashtra', 'Manipur', 'Meghalaya', 'Mizoram', 'Nagaland', 'Odisha',
  'Puducherry', 'Punjab', 'Rajasthan', 'Sikkim', 'Tamil Nadu', 'Telangana', 'Tripura', 'Uttar Pradesh', 'Uttarakhand', 'West Bengal'];

export function AddressForm({ user, address, onSaved }: {
  user: UserResponse;
  address: AddressResponse | null;
  onSaved: (saved: AddressResponse) => Promise<void>;
}) {
  const [point, setPoint] = useState<Point | null>(address?.latitude != null ? { latitude: address.latitude, longitude: address.longitude! } : null);
  const save = useMutation({
    mutationFn: async (body: AddressRequest) => (address
      ? await client.PUT('/api/v1/customers/me/addresses/{id}', { params: { path: { id: address.id } }, body })
      : await client.POST('/api/v1/customers/me/addresses', { body })).data!,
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
