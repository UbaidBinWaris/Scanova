'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import type { TwoStepSetup, TwoStepStatus } from '@scanova/contracts/two-step';
import { useRouter } from 'next/navigation';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useForm } from 'react-hook-form';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { CopyButton } from '@/components/ui/copy-button';
import { Dialog } from '@/components/ui/dialog';
import { Alert } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { LocalTime } from '@/components/ui/local-time';
import { QrCode } from '@/components/ui/qr-code';
import { useToast } from '@/components/ui/toast';
import type { ActionResult } from '@/lib/action-result';
import {
  ChangeTwoStepSchema,
  ConfirmTwoStepSchema,
  StartTwoStepSchema,
  type ChangeTwoStepValues,
  type ConfirmTwoStepValues,
  type StartTwoStepValues,
} from '@/lib/validation';
import {
  confirmTwoStep,
  replaceBackupCodes,
  startTwoStep,
  turnOffTwoStep,
} from '@/server/actions/two-step';
import { BackupCodes } from './backup-codes';

/** From here on the account page asks to make new codes. */
const FEW_CODES = 3;

type View =
  | { readonly kind: 'status' }
  | { readonly kind: 'scan'; readonly setup: TwoStepSetup }
  | { readonly kind: 'codes'; readonly codes: readonly string[] };

/** Account settings of an administrator: a second step when signing in. */
export function TwoStepSection({ status }: { status: TwoStepStatus }): ReactNode {
  const router = useRouter();
  const { notify } = useToast();
  const [view, setView] = useState<View>({ kind: 'status' });
  const box = useRef<HTMLDivElement>(null);
  const moved = useRef(false);

  const show = (next: View): void => {
    moved.current = true;
    setView(next);
  };
  // The button that was pressed is gone now, and so is a dialog that kept the page out of
  // reach: the keyboard goes on where the new step is.
  useEffect(() => {
    if (moved.current) {
      moved.current = false;
      box.current?.focus();
    }
  }, [view]);
  const showCodes = (codes: readonly string[]): void => {
    show({ kind: 'codes', codes });
  };
  const showStatus = (): void => {
    show({ kind: 'status' });
    router.refresh();
  };

  return (
    <div
      ref={box}
      role="group"
      aria-label="Two-step sign-in"
      tabIndex={-1}
      className="focus:outline-none"
    >
      {view.kind === 'codes' ? (
        <BackupCodes codes={view.codes} onSaved={showStatus} />
      ) : view.kind === 'scan' ? (
        <ScanStep setup={view.setup} onCancel={showStatus} onDone={showCodes} />
      ) : status.since === null ? (
        <PasswordStep
          onDone={(setup) => {
            show({ kind: 'scan', setup });
          }}
        />
      ) : (
        <TurnedOn
          since={status.since}
          backupCodesLeft={status.backupCodesLeft}
          onNewCodes={showCodes}
          onTurnedOff={() => {
            notify('Two-step sign-in is off');
            showStatus();
          }}
        />
      )}
    </div>
  );
}

function TurnedOn({
  since,
  backupCodesLeft,
  onNewCodes,
  onTurnedOff,
}: {
  since: string;
  backupCodesLeft: number;
  onNewCodes: (codes: readonly string[]) => void;
  onTurnedOff: () => void;
}): ReactNode {
  const [changing, setChanging] = useState<'codes' | 'off' | null>(null);
  return (
    <div className="flex flex-col gap-4">
      <p className="flex flex-wrap items-center gap-2 text-sm">
        <Badge tone="positive">On</Badge>
        <span>
          Since <LocalTime iso={since} mode="date" />. Signing in asks for your password and a code.
        </span>
      </p>
      {backupCodesLeft <= FEW_CODES ? (
        <Alert tone="info" title={codesLeft(backupCodesLeft)}>
          Make new ones, so that a lost phone does not lock you out.
        </Alert>
      ) : (
        <p className="text-sm text-muted-foreground">{codesLeft(backupCodesLeft)}</p>
      )}
      <p className="text-sm text-muted-foreground">
        New phone? Turn two-step sign-in off, then on again with the new phone.
      </p>
      <div className="flex flex-wrap gap-2">
        <Button
          variant="secondary"
          onClick={() => {
            setChanging('codes');
          }}
        >
          Make new backup codes
        </Button>
        <Button
          variant="danger"
          onClick={() => {
            setChanging('off');
          }}
        >
          Turn off two-step sign-in
        </Button>
      </div>
      {/* Mounted only while open, so the password never outlives the dialog. */}
      {changing === 'codes' ? (
        <ChangeDialog
          title="Make new backup codes?"
          description="You get ten new codes. The ones you have now stop working."
          confirm="Make new codes"
          run={replaceBackupCodes}
          onClose={() => {
            setChanging(null);
          }}
          onDone={({ codes }) => {
            setChanging(null);
            onNewCodes(codes);
          }}
        />
      ) : null}
      {changing === 'off' ? (
        <ChangeDialog
          title="Turn off two-step sign-in?"
          description="After this, anyone who knows your password can open the admin console."
          confirm="Turn off"
          destructive
          run={turnOffTwoStep}
          onClose={() => {
            setChanging(null);
          }}
          onDone={() => {
            setChanging(null);
            onTurnedOff();
          }}
        />
      ) : null}
    </div>
  );
}

function codesLeft(count: number): string {
  return count === 0
    ? 'You have no backup codes left.'
    : `You have ${count} backup ${count === 1 ? 'code' : 'codes'} left.`;
}

/** Nothing is changed yet: the password only opens the setup. */
function PasswordStep({ onDone }: { onDone: (setup: TwoStepSetup) => void }): ReactNode {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<StartTwoStepValues>({
    resolver: zodResolver(StartTwoStepSchema),
    defaultValues: { currentPassword: '' },
  });
  const onSubmit = handleSubmit(async (values) => {
    const result = await startTwoStep(values);
    if (result.ok) {
      onDone(result.data);
      return;
    }
    const field = result.fieldErrors?.currentPassword;
    setError(field === undefined ? 'root' : 'currentPassword', {
      message: field ?? result.message,
    });
  });
  return (
    <form
      onSubmit={(event) => void onSubmit(event)}
      noValidate
      className="flex max-w-md flex-col gap-4"
    >
      {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
      <p className="text-sm">
        You need an authenticator app on your phone, for example Google Authenticator, Microsoft
        Authenticator, Aegis or a password manager with codes.
      </p>
      <Field id="twoStepPassword" label="Your password" error={errors.currentPassword?.message}>
        <Input
          type="password"
          autoComplete="current-password"
          {...fieldAria('twoStepPassword', errors.currentPassword?.message)}
          {...register('currentPassword')}
        />
      </Field>
      <div>
        <Button type="submit" pending={isSubmitting}>
          Set up two-step sign-in
        </Button>
      </div>
    </form>
  );
}

function ScanStep({
  setup,
  onCancel,
  onDone,
}: {
  setup: TwoStepSetup;
  onCancel: () => void;
  onDone: (codes: readonly string[]) => void;
}): ReactNode {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<ConfirmTwoStepValues>({
    resolver: zodResolver(ConfirmTwoStepSchema),
    defaultValues: { code: '' },
  });
  const onSubmit = handleSubmit(async (values) => {
    const result = await confirmTwoStep(values);
    if (result.ok) {
      onDone(result.data.codes);
      return;
    }
    if (result.fieldErrors?.code === undefined) {
      setError('root', { message: result.message });
    } else {
      setError(
        'code',
        {
          message:
            'This code is not right. Enter the one shown now, and check that the phone sets its clock automatically.',
        },
        { shouldFocus: true },
      );
    }
  });
  return (
    <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-6">
      {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
      <div className="flex flex-col gap-6 sm:flex-row">
        <div className="w-full max-w-56 shrink-0">
          <QrCode
            text={setup.uri}
            label="QR code for the authenticator app. The key next to it does the same."
          />
        </div>
        <div className="flex min-w-0 flex-col gap-4">
          <div className="flex flex-col gap-1">
            <h3 className="text-base font-medium">1. Add Scanova to the app</h3>
            <p className="max-w-prose text-sm text-muted-foreground">
              Scan the code with the authenticator app. Or choose to enter a key there, and type
              this one:
            </p>
          </div>
          <code className="select-all break-words font-mono text-sm font-medium leading-6">
            {setup.key.match(/.{1,4}/gu)?.join(' ')}
          </code>
          <div>
            <CopyButton value={setup.key} label="Copy key" />
          </div>
        </div>
      </div>
      <div className="flex max-w-md flex-col gap-4">
        <h3 className="text-base font-medium">2. Enter the code it shows</h3>
        <Field
          id="twoStepCode"
          label="Code from the app"
          hint="Six digits. Your other browsers are signed out when it is turned on."
          error={errors.code?.message}
        >
          <Input
            type="text"
            autoComplete="one-time-code"
            inputMode="numeric"
            spellCheck={false}
            className="font-mono text-base tracking-widest"
            {...fieldAria('twoStepCode', errors.code?.message, 'hint')}
            {...register('code')}
          />
        </Field>
        <div className="flex flex-wrap gap-2">
          <Button type="submit" pending={isSubmitting}>
            Turn on two-step sign-in
          </Button>
          <Button variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
        </div>
      </div>
    </form>
  );
}

/** The password and a code, before two-step sign-in is changed. */
function ChangeDialog<Data>({
  title,
  description,
  confirm,
  destructive = false,
  run,
  onClose,
  onDone,
}: {
  title: string;
  description: string;
  confirm: string;
  destructive?: boolean;
  run: (values: ChangeTwoStepValues) => Promise<ActionResult<Data>>;
  onClose: () => void;
  onDone: (data: Data) => void;
}): ReactNode {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<ChangeTwoStepValues>({
    resolver: zodResolver(ChangeTwoStepSchema),
    defaultValues: { currentPassword: '', code: '' },
  });
  const onSubmit = handleSubmit(async (values) => {
    const result = await run(values);
    if (result.ok) {
      onDone(result.data);
      return;
    }
    const { currentPassword, code } = result.fieldErrors ?? {};
    if (currentPassword !== undefined) {
      setError('currentPassword', { message: currentPassword }, { shouldFocus: true });
    } else if (code !== undefined) {
      setError('code', { message: code }, { shouldFocus: true });
    } else {
      setError('root', { message: result.message });
    }
  });
  return (
    <Dialog open onClose={onClose} title={title} description={description}>
      <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
        {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
        <Field id="changePassword" label="Your password" error={errors.currentPassword?.message}>
          <Input
            type="password"
            autoComplete="current-password"
            {...fieldAria('changePassword', errors.currentPassword?.message)}
            {...register('currentPassword')}
          />
        </Field>
        <Field
          id="changeCode"
          label="Code"
          hint="From the authenticator app, or a backup code."
          error={errors.code?.message}
        >
          <Input
            type="text"
            autoComplete="one-time-code"
            autoCapitalize="none"
            spellCheck={false}
            className="font-mono"
            {...fieldAria('changeCode', errors.code?.message, 'hint')}
            {...register('code')}
          />
        </Field>
        <div className="flex flex-col-reverse gap-2 pt-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button
            type="submit"
            variant={destructive ? 'destructive' : 'primary'}
            pending={isSubmitting}
          >
            {confirm}
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
