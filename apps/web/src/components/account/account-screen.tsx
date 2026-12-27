import type { ReactNode } from 'react';
import { ChangePasswordForm } from '@/components/auth/change-password-form';
import { SignOutButton } from '@/components/layout/sign-out-button';
import { Section } from '@/components/ui/card';
import { PageHeader, ProgressBar } from '@/components/ui/feedback';
import { formatBytes, usagePercent } from '@/lib/format';
import type { Surface } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { unwrap } from '@/server/guard';
import { requireSession } from '@/server/session/server';
import { DeleteAccount } from './delete-account';
import { ExportSection } from './export-section';
import { InstallSection } from './install-section';
import { ProfileForm } from './profile-form';
import { RecoveryCodeForm } from './recovery-code-form';
import { SessionsList } from './sessions-list';
import { TwoStepSection } from './two-step-section';

/** Account settings for members and admins: profile, storage, password, sessions; for members also their data. */
export async function AccountScreen({
  surface,
  exportProblem,
}: {
  surface: Surface;
  /** Why "Download everything" came back here instead of downloading. */
  exportProblem?: string | undefined;
}): Promise<ReactNode> {
  const { context } = await requireSession(surface);
  const api = getApi();
  const [meResult, sessionsResult, privateResult, twoStepResult] = await Promise.all([
    api.me.get(context),
    api.me.sessions(context),
    surface === 'site' ? api.documents.countPrivate(context) : null,
    surface === 'admin' ? api.admin.twoStep(context) : null,
  ]);
  const me = unwrap(meResult, surface);
  const sessions = unwrap(sessionsResult, surface);
  const twoStep = twoStepResult === null ? null : unwrap(twoStepResult, surface);
  const percent = usagePercent(me.storageUsedBytes, me.storageQuotaBytes);

  return (
    <div className="flex flex-col gap-8">
      <PageHeader title="Account" description="Your profile, password and signed-in devices." />
      <Section title="Profile" description="Your name is shown in the app and to administrators.">
        <ProfileForm name={me.name} email={me.email} />
      </Section>
      {surface === 'site' ? (
        <Section
          title="Storage"
          description="Every stored PDF and original page photo counts, encrypted size included."
        >
          <div className="flex flex-col gap-2">
            <p className="text-sm">
              <span className="font-medium">{formatBytes(me.storageUsedBytes)}</span>{' '}
              <span className="text-muted-foreground">
                {me.storageQuotaBytes === null
                  ? 'used · no limit'
                  : `of ${formatBytes(me.storageQuotaBytes)} used (${percent ?? 0}%)`}
              </span>
            </p>
            {percent !== null ? (
              <ProgressBar
                value={percent}
                label="Storage used"
                tone={percent >= 95 ? 'destructive' : percent >= 80 ? 'caution' : 'primary'}
              />
            ) : null}
          </div>
        </Section>
      ) : null}
      <Section title="Password" description="Changing it signs out every other device.">
        <div className="max-w-md">
          <ChangePasswordForm temporary={false} redirectTo={null} />
        </div>
      </Section>
      {surface === 'site' ? (
        <Section
          title="Recovery code"
          description="If you forget your password, this code lets you set a new one. Scanova sends no mail, so without a code only the person who runs the server can help."
        >
          <RecoveryCodeForm createdAt={me.recoveryCodeCreatedAt} />
        </Section>
      ) : null}
      {twoStep !== null ? (
        <Section
          id="two-step"
          title="Two-step sign-in"
          description="Signing in then takes your password and a code from your phone. Someone who finds out the password alone stays outside."
        >
          <TwoStepSection status={twoStep} />
        </Section>
      ) : null}
      <Section title="Signed-in devices" description="Sign out anything you do not recognise.">
        <SessionsList sessions={sessions} />
      </Section>
      {surface === 'site' ? (
        <>
          <InstallSection />
          <ExportSection
            storageUsedBytes={me.storageUsedBytes}
            privateCount={privateResult?.ok === true ? privateResult.data.count : 0}
            problem={exportProblem}
          />
          <Section
            title="Delete account"
            description="Removes your account and everything in it from this server, for good. You do not need to ask anyone."
          >
            <DeleteAccount />
          </Section>
        </>
      ) : null}
      <div>
        <SignOutButton variant="secondary" />
      </div>
    </div>
  );
}
