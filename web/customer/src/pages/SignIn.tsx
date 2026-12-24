import { ApiError, type Challenge, type TokenResponse } from '@supermarket/shared';
import { useMutation } from '@tanstack/react-query';
import { type FormEvent, type ReactNode, useEffect, useState } from 'react';
import { Navigate, useNavigate, useSearchParams } from 'react-router';
import { useTitle } from '../components/Layout.tsx';
import { Button, ErrorNote, Field, fieldsOf } from '../components/ui.tsx';
import { client, session, useUser } from '../lib/shop.ts';

type Step =
  | { at: 'phone' | 'password' | 'forgot' }
  | { at: 'code' | 'reset'; challenge: Challenge; phone: string }
  | { at: 'name' };

const read = (event: FormEvent<HTMLFormElement>) => {
  event.preventDefault();
  return Object.fromEntries(new FormData(event.currentTarget)) as Record<string, string>;
};

/** Sign-in and sign-up are one flow: a number we do not know becomes a new account once its code is entered. */
export function SignIn() {
  return <Steps first="phone" />;
}

/** Also open to people who are signed in, because it is how an account that uses codes gets its first password. */
export function SetPassword() {
  return <Steps first="forgot" />;
}

function Steps({ first }: { first: 'phone' | 'forgot' }) {
  const [params] = useSearchParams();
  const [step, setStep] = useState<Step>({ at: first });
  const navigate = useNavigate();
  const user = useUser();
  useTitle('Sign in');

  // Only paths on this site, so that a crafted link cannot send people elsewhere.
  const wanted = params.get('next') ?? '/';
  const next = /^\/(?![/\\])/.test(wanted) ? wanted : '/';
  const finish = () => void navigate(next, { replace: true });

  function signedIn(tokens: TokenResponse) {
    session.signIn(tokens);
    if (tokens.newAccount && !tokens.user.fullName) setStep({ at: 'name' });
    else finish();
  }

  if (user && step.at === 'phone') return <Navigate to={next} replace />;
  return (
    <div className="mx-auto w-full max-w-md px-4 pt-10 md:pt-16">
      {step.at === 'phone' && <PhoneStep onSent={(challenge, phone) => setStep({ at: 'code', challenge, phone })} usePassword={() => setStep({ at: 'password' })} />}
      {step.at === 'code' && <CodeStep key={step.challenge.challengeId} {...step} onDone={signedIn}
        onResent={(challenge) => setStep({ ...step, challenge })} back={() => setStep({ at: 'phone' })} />}
      {step.at === 'password' && <PasswordStep onDone={signedIn} onCodeNeeded={(challenge) => setStep({ at: 'code', challenge, phone: '' })}
        forgot={() => setStep({ at: 'forgot' })} usePhone={() => setStep({ at: 'phone' })} />}
      {step.at === 'forgot' && <ForgotStep onSent={(challenge, phone) => setStep({ at: 'reset', challenge, phone })} back={() => setStep({ at: 'password' })} />}
      {step.at === 'reset' && <ResetStep {...step} onDone={() => setStep({ at: 'password' })} restart={() => setStep({ at: 'forgot' })} />}
      {step.at === 'name' && <NameStep onDone={finish} />}
    </div>
  );
}

function Panel({ title, intro, children }: { title: string; intro: ReactNode; children: ReactNode }) {
  return <><h1 className="text-3xl font-bold">{title}</h1><p className="mt-1 mb-7 text-quiet">{intro}</p>{children}</>;
}

const FORM = 'flex flex-col gap-5';

function PhoneField({ error }: { error?: string }) {
  return <Field label="Mobile number" name="phone" type="tel" inputMode="tel" autoComplete="tel" placeholder="98765 43210" required autoFocus maxLength={20} error={error} />;
}

function PhoneStep({ onSent, usePassword }: { onSent: (challenge: Challenge, phone: string) => void; usePassword: () => void }) {
  const send = useMutation({
    mutationFn: async (phone: string) => (await client.POST('/api/v1/auth/request-otp', { body: { phone } })).data!,
    onSuccess: onSent,
  });
  return (
    <Panel title="Sign in or join" intro="We will text you a 6-digit code. New here? The same code creates your account.">
      <form className={FORM} onSubmit={(e) => send.mutate(read(e).phone!)}>
        <PhoneField error={fieldsOf(send.error).phone} />
        <ErrorNote error={send.error} />
        <Button type="submit" busy={send.isPending}>Send code</Button>
        <Button look="plain" onClick={usePassword}>Use email or password instead</Button>
      </form>
    </Panel>
  );
}

function CodeField({ error }: { error?: string }) {
  return (
    <Field label="6-digit code" name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required autoFocus
      title="6 digits" error={error} className="text-2xl font-semibold tracking-[0.4em] tabular-nums" />
  );
}

function CodeStep({ challenge, phone, onDone, onResent, back }: {
  challenge: Challenge; phone: string; onDone: (tokens: TokenResponse) => void; onResent: (challenge: Challenge) => void; back: () => void;
}) {
  const wait = useCountdown(challenge.resendAfterSeconds);
  const verify = useMutation({
    mutationFn: async (code: string) =>
      (await client.POST('/api/v1/auth/verify-otp', { body: { challengeId: challenge.challengeId, code } })).data!,
    onSuccess: onDone,
  });
  const resend = useMutation({
    mutationFn: async () => (await client.POST('/api/v1/auth/request-otp', { body: { phone } })).data!,
    onSuccess: onResent,
  });
  return (
    <Panel title="Enter your code" intro={phone ? <>Sent to {phone}. <button type="button" onClick={back} className="font-semibold text-beet hover:underline">Change number</button></> : 'Sent to your mobile number.'}>
      <form className={FORM} onSubmit={(e) => verify.mutate(read(e).code!)}>
        <CodeField />
        <ErrorNote error={verify.error ?? resend.error} />
        <Button type="submit" busy={verify.isPending}>Continue</Button>
        {phone && (
          <Button look="plain" disabled={wait > 0} busy={resend.isPending} onClick={() => resend.mutate()}>
            {wait > 0 ? `Send a new code in ${wait}s` : 'Send a new code'}
          </Button>
        )}
      </form>
    </Panel>
  );
}

function PasswordStep({ onDone, onCodeNeeded, forgot, usePhone }: {
  onDone: (tokens: TokenResponse) => void; onCodeNeeded: (challenge: Challenge) => void; forgot: () => void; usePhone: () => void;
}) {
  const login = useMutation({
    mutationFn: async (body: { identifier: string; password: string }) => (await client.POST('/api/v1/auth/login', { body })).data!,
    onSuccess: (reply) => {
      if (reply.tokens) onDone(reply.tokens);
      else if (reply.challenge) onCodeNeeded(reply.challenge);
    },
  });
  return (
    <Panel title="Sign in with a password" intro="Use your mobile number, or an email address you have verified.">
      <form className={FORM} onSubmit={(e) => { const form = read(e); login.mutate({ identifier: form.identifier!, password: form.password! }); }}>
        <Field label="Email or mobile number" name="identifier" autoComplete="username" required autoFocus maxLength={254} />
        <Field label="Password" name="password" type="password" autoComplete="current-password" required maxLength={200} />
        <ErrorNote error={login.error} />
        <Button type="submit" busy={login.isPending}>Sign in</Button>
        <div className="flex flex-wrap justify-between">
          <Button look="plain" onClick={forgot}>Set or reset password</Button>
          <Button look="plain" onClick={usePhone}>Get a code instead</Button>
        </div>
      </form>
    </Panel>
  );
}

function ForgotStep({ onSent, back }: { onSent: (challenge: Challenge, phone: string) => void; back: () => void }) {
  const send = useMutation({
    mutationFn: async (phone: string) => (await client.POST('/api/v1/auth/password/forgot', { body: { phone } })).data!,
    onSuccess: onSent,
  });
  return (
    <Panel title="Set a new password" intro="We will text a code to the mobile number on your account.">
      <form className={FORM} onSubmit={(e) => send.mutate(read(e).phone!)}>
        <PhoneField error={fieldsOf(send.error).phone} />
        <ErrorNote error={send.error} />
        <Button type="submit" busy={send.isPending}>Send code</Button>
        <Button look="plain" onClick={back}>Back</Button>
      </form>
    </Panel>
  );
}

function ResetStep({ challenge, phone, onDone, restart }: { challenge: Challenge; phone: string; onDone: () => void; restart: () => void }) {
  const reset = useMutation({
    mutationFn: (form: Record<string, string>) => client.POST('/api/v1/auth/password/reset',
      { body: { challengeId: challenge.challengeId, code: form.code!, newPassword: form.newPassword! } }),
    onSuccess: () => {
      // The server has ended every session, this one included.
      session.clear();
      onDone();
    },
  });
  const spent = reset.error instanceof ApiError && ['OTP_EXPIRED', 'OTP_LOCKED'].includes(reset.error.code);
  return (
    <Panel title="Choose a password" intro={`If ${phone} has an account, a code is on its way. You will be signed out everywhere and can then sign in again.`}>
      <form className={FORM} onSubmit={(e) => reset.mutate(read(e))}>
        <CodeField />
        <NewPassword error={fieldsOf(reset.error).newPassword} />
        <ErrorNote error={reset.error} />
        {spent ? <Button onClick={restart}>Get a new code</Button> : <Button type="submit" busy={reset.isPending}>Save password</Button>}
      </form>
    </Panel>
  );
}

export function NewPassword({ error }: { error?: string }) {
  return <Field label="New password" name="newPassword" type="password" autoComplete="new-password" required minLength={8} maxLength={72} hint="At least 8 characters." error={error} />;
}

function NameStep({ onDone }: { onDone: () => void }) {
  const save = useMutation({
    mutationFn: async (fullName: string) => (await client.PATCH('/api/v1/users/me', { body: { fullName } })).data!,
    onSuccess: (user) => {
      session.updateUser(user);
      onDone();
    },
  });
  return (
    <Panel title="Welcome! What is your name?" intro="We use it on your deliveries.">
      <form className={FORM} onSubmit={(e) => save.mutate(read(e).fullName!)}>
        <Field label="Full name" name="fullName" autoComplete="name" required autoFocus maxLength={120} error={fieldsOf(save.error).fullName} />
        <ErrorNote error={save.error} />
        <Button type="submit" busy={save.isPending}>Start shopping</Button>
        <Button look="plain" onClick={onDone}>Skip for now</Button>
      </form>
    </Panel>
  );
}

function useCountdown(seconds: number): number {
  const [left, setLeft] = useState(seconds);
  useEffect(() => {
    const end = Date.now() + seconds * 1000;
    const timer = setInterval(() => setLeft(Math.max(0, Math.ceil((end - Date.now()) / 1000))), 500);
    return () => clearInterval(timer);
  }, [seconds]);
  return left;
}
