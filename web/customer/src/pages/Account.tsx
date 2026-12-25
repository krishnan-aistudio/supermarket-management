import type { Challenge, PreferencesRequest, ProfileResponse, UserResponse } from '@supermarket/shared';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { type FormEvent, type ReactNode, useState } from 'react';
import { Link, Navigate, NavLink, Outlet, useLocation, useOutletContext } from 'react-router';
import { useTitle } from '../components/Layout.tsx';
import { Button, Check, ErrorNote, Field, fieldsOf, LoadFailed, Select } from '../components/ui.tsx';
import { phoneNumber } from '../lib/format.ts';
import { profileQuery } from '../lib/queries.ts';
import { client, session, useUser } from '../lib/shop.ts';
import { NewPassword } from './SignIn.tsx';

const TABS = [
  { to: '/account/orders', label: 'Orders' },
  { to: '/account', label: 'My details' },
  { to: '/account/addresses', label: 'Addresses' },
  { to: '/account/preferences', label: 'Food preferences' },
];

export const useCustomer = () => useOutletContext<UserResponse>();

export function Account() {
  const user = useUser();
  const { pathname } = useLocation();
  const queries = useQueryClient();
  const signOut = useMutation({
    mutationFn: () => client.POST('/api/v1/auth/logout'),
    // Without a connection the server cannot be told, but this device must still forget the session.
    onSettled: () => {
      session.clear();
      queries.removeQueries({ queryKey: ['mine'] });
    },
  });
  useTitle('My account');
  if (!user) return <Navigate to={`/sign-in?next=${encodeURIComponent(pathname)}`} replace />;
  return (
    <div className="shell pt-6">
      <div className="mb-6 flex items-center gap-4">
        <h1 className="mr-auto text-3xl font-bold">{user.fullName ? `Hello, ${user.fullName.split(' ')[0]}` : 'My account'}</h1>
        <Button look="plain" busy={signOut.isPending} onClick={() => signOut.mutate()}>Sign out</Button>
      </div>
      <div className="grid gap-8 md:grid-cols-[13rem_1fr] md:gap-12">
        <nav aria-label="Account" className="rail -mx-4 auto-cols-max gap-1 px-4 md:mx-0 md:grid-flow-row md:content-start md:px-0">
          {TABS.map((tab) => (
            <NavLink key={tab.to} to={tab.to} end={tab.to === '/account'} className="rounded-lg px-4 py-2.5 font-medium hover:bg-raised aria-[current]:bg-beet-soft aria-[current]:font-semibold aria-[current]:text-beet">
              {tab.label}
            </NavLink>
          ))}
        </nav>
        <div className="max-w-2xl min-w-0"><Outlet context={user} /></div>
      </div>
    </div>
  );
}

const read = (event: FormEvent<HTMLFormElement>) => {
  event.preventDefault();
  return Object.fromEntries(new FormData(event.currentTarget)) as Record<string, string>;
};

function Section({ title, children }: { title: string; children: ReactNode }) {
  return <section className="border-b border-line pb-8 not-first:pt-8 last:border-0"><h2 className="mb-4 text-xl font-bold">{title}</h2>{children}</section>;
}

const Saved = ({ when }: { when: boolean }) => <span role="status" className="font-medium text-leaf">{when && 'Saved'}</span>;

export function Details() {
  const user = useCustomer();
  const rename = useMutation({
    mutationFn: async (fullName: string) => (await client.PATCH('/api/v1/users/me', { body: { fullName } })).data!,
    onSuccess: (updated) => session.updateUser(updated),
  });
  return (
    <>
      <Section title="Name and number">
        <form className="flex flex-col gap-4" onSubmit={(e) => rename.mutate(read(e).fullName!)}>
          <Field label="Full name" name="fullName" defaultValue={user.fullName ?? ''} autoComplete="name" required maxLength={120} error={fieldsOf(rename.error).fullName} />
          <p><span className="font-medium">Mobile number</span><br /><span className="text-quiet tabular-nums">{phoneNumber(user.phone)}</span></p>
          <ErrorNote error={rename.error} />
          <div className="flex items-center gap-4"><Button type="submit" busy={rename.isPending}>Save name</Button><Saved when={rename.isSuccess} /></div>
        </form>
      </Section>
      <Section title="Email"><EmailForm user={user} /></Section>
      <Section title="Password">
        {user.hasPassword ? <PasswordForm /> : (
          <p className="text-quiet">
            You sign in with a code. <Link to="/account/set-password" className="font-semibold text-beet hover:underline">Set a password</Link> if you would rather use one, or your email.
          </p>
        )}
      </Section>
    </>
  );
}

function EmailForm({ user }: { user: UserResponse }) {
  const [challenge, setChallenge] = useState<Challenge | null>(null);
  const [email, setEmail] = useState('');
  const send = useMutation({
    mutationFn: async (address: string) => (await client.POST('/api/v1/users/me/email', { body: { email: address } })).data!,
    onSuccess: (reply, address) => {
      setEmail(address);
      setChallenge(reply);
    },
  });
  const verify = useMutation({
    mutationFn: async (code: string) =>
      (await client.POST('/api/v1/users/me/email/verify', { body: { challengeId: challenge!.challengeId, code } })).data!,
    onSuccess: (updated) => {
      session.updateUser(updated);
      setChallenge(null);
    },
  });
  if (challenge) {
    return (
      <form className="flex flex-col gap-4" onSubmit={(e) => verify.mutate(read(e).code!)}>
        <Field key="code" label={`Code sent to ${email}`} name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} title="6 digits" required autoFocus />
        <ErrorNote error={verify.error} />
        <div className="flex gap-2"><Button type="submit" busy={verify.isPending}>Verify email</Button><Button look="plain" onClick={() => { setChallenge(null); verify.reset(); }}>Cancel</Button></div>
      </form>
    );
  }
  return (
    <form className="flex flex-col gap-4" onSubmit={(e) => send.mutate(read(e).email!)}>
      <Field label="Email address" name="email" type="email" autoComplete="email" defaultValue={user.email ?? ''} required maxLength={254} error={fieldsOf(send.error).email}
        hint={user.email && (user.emailVerified ? 'Verified. You can sign in with it.' : 'Not verified yet.')} />
      <ErrorNote error={send.error} />
      <div><Button type="submit" busy={send.isPending}>{user.email && !user.emailVerified ? 'Send verification code' : user.email ? 'Change email' : 'Add email'}</Button></div>
    </form>
  );
}

function PasswordForm() {
  const change = useMutation({
    mutationFn: ({ form }: { form: Record<string, string>; element: HTMLFormElement }) =>
      client.PUT('/api/v1/users/me/password', { body: { currentPassword: form.currentPassword!, newPassword: form.newPassword! } }),
    onSuccess: (_, { element }) => element.reset(),
  });
  return (
    <form className="flex flex-col gap-4" onSubmit={(e) => change.mutate({ element: e.currentTarget, form: read(e) })}>
      <Field label="Current password" name="currentPassword" type="password" autoComplete="current-password" required />
      <NewPassword error={fieldsOf(change.error).newPassword} />
      <ErrorNote error={change.error} />
      <div className="flex items-center gap-4"><Button type="submit" busy={change.isPending}>Change password</Button><Saved when={change.isSuccess} /></div>
    </form>
  );
}

const DIETS: Record<PreferencesRequest['dietaryPreference'], string> = {
  NONE: 'We eat everything', VEGETARIAN: 'Vegetarian', EGGETARIAN: 'Vegetarian, and eggs', VEGAN: 'Vegan', JAIN: 'Jain',
};
const SUBSTITUTIONS: Record<PreferencesRequest['substitutionPolicy'], string> = {
  ASK: 'Ask me first', ALLOW: 'Send something similar', NEVER: 'Leave it out',
};

export function Preferences() {
  const user = useCustomer();
  const { data, error, isError, refetch } = useQuery(profileQuery(user.id));
  if (isError) return <LoadFailed error={error} retry={() => void refetch()} />;
  return data ? <PreferencesForm profile={data} userId={user.id} /> : <div className="skeleton h-96" />;
}

function PreferencesForm({ profile, userId }: { profile: ProfileResponse; userId: string }) {
  const queries = useQueryClient();
  const save = useMutation({
    mutationFn: async (body: PreferencesRequest) => (await client.PUT('/api/v1/customers/me/preferences', { body })).data!,
    onSuccess: async (updated) => {
      queries.setQueryData(profileQuery(userId).queryKey, updated);
      // Recommendations follow the diet.
      await queries.invalidateQueries({ queryKey: ['mine', userId, 'home'] });
    },
  });
  return (
    <form className="flex flex-col gap-5" onSubmit={(e) => {
      const form = read(e);
      save.mutate({
        householdSize: form.householdSize ? Number(form.householdSize) : undefined,
        dietaryPreference: form.dietaryPreference as PreferencesRequest['dietaryPreference'],
        substitutionPolicy: form.substitutionPolicy as PreferencesRequest['substitutionPolicy'],
        allergies: form.allergies!.split(',').map((a) => a.trim()).filter(Boolean),
        marketingOptIn: form.marketingOptIn === 'on',
      });
    }}>
      <Select label="What does your family eat?" name="dietaryPreference" defaultValue={profile.dietaryPreference} hint="We recommend products that fit. You can still search for anything.">
        {Object.entries(DIETS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </Select>
      <Field label="People in your home" name="householdSize" type="number" min={1} max={30} inputMode="numeric" defaultValue={profile.householdSize ?? ''} error={fieldsOf(save.error).householdSize} />
      <Field label="Allergies" name="allergies" defaultValue={profile.allergies.join(', ')} placeholder="Peanuts, milk"
        hint="Separate them with commas. Our packing staff will see this, but always check the label." error={fieldsOf(save.error).allergies} />
      <Select label="If something runs out after you order" name="substitutionPolicy" defaultValue={profile.substitutionPolicy}>
        {Object.entries(SUBSTITUTIONS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </Select>
      <Check label="Tell me about offers" name="marketingOptIn" defaultChecked={profile.marketingOptIn} />
      <ErrorNote error={save.error} />
      <div className="flex items-center gap-4"><Button type="submit" busy={save.isPending}>Save preferences</Button><Saved when={save.isSuccess} /></div>
    </form>
  );
}
