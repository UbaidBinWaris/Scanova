import {
  EmailSchema,
  NewPasswordSchema,
  PasswordInputSchema,
  RecoveryCodeInputSchema,
  TwoStepCodeInputSchema,
} from '@scanova/contracts/auth';
import { UuidSchema } from '@scanova/contracts/common';
import {
  CreateDocumentRequestSchema,
  DocumentFolderSchema,
  DocumentNoteSchema,
  DocumentReminderSchema,
  DocumentTagsSchema,
  DocumentTitleSchema,
  MAX_TAGS,
} from '@scanova/contracts/documents';
import { UserStatusSchema, UserTypeSchema } from '@scanova/contracts/enums';
import { DisplayNameSchema } from '@scanova/contracts/me';
import {
  AddFolderDocumentsRequestSchema,
  CreateInvitationRequestSchema,
  CreateLinkRequestSchema,
  FolderInvitationParamSchema,
  FolderMemberParamSchema,
  LinkPasswordSchema,
  OpenLinkRequestSchema,
  SharedDocumentParamSchema,
  SharedFolderNameSchema,
  ShareSecretSchema,
} from '@scanova/contracts/sharing';
import {
  ChangeTwoStepRequestSchema,
  ConfirmTwoStepRequestSchema,
  StartTwoStepRequestSchema,
} from '@scanova/contracts/two-step';
import { z } from 'zod';

/** What the shared rules say when they are not met, in words for the person filling in the form. */
z.config({
  customError: (issue) => {
    if (issue.code === 'too_small' && issue.origin === 'string') {
      return Number(issue.minimum) <= 1
        ? 'Fill this in.'
        : `Use at least ${String(issue.minimum)} characters.`;
    }
    if (issue.code === 'too_big' && issue.origin === 'string') {
      return `Use at most ${String(issue.maximum)} characters.`;
    }
    if (issue.code === 'invalid_format' && issue.format === 'email') {
      return 'Enter an e-mail address, like name@example.com.';
    }
    return undefined;
  },
});

/**
 * Form schemas. The browser validates with them for instant feedback, and the
 * server actions validate again with the same schemas: the client is never trusted.
 * The field rules come from @scanova/contracts, i.e. from what the API enforces.
 */

export const SignInSchema = z.object({
  email: EmailSchema,
  password: PasswordInputSchema,
  /** The second step; the form asks for it when the server does. */
  code: TwoStepCodeInputSchema.optional(),
  next: z.string().max(512).optional(),
});
export type SignInValues = z.input<typeof SignInSchema>;

export const ChangePasswordSchema = z
  .object({
    currentPassword: PasswordInputSchema,
    newPassword: NewPasswordSchema,
    confirmPassword: z.string(),
  })
  .refine((value) => value.newPassword === value.confirmPassword, {
    path: ['confirmPassword'],
    message: 'The passwords do not match.',
  })
  .refine((value) => value.newPassword !== value.currentPassword, {
    path: ['newPassword'],
    message: 'Choose a password different from the current one.',
  });
export type ChangePasswordValues = z.input<typeof ChangePasswordSchema>;

/** 20 letters and digits; spaces, dashes and case do not matter (the server reads it the same way). */
const RecoveryCodeFieldSchema = RecoveryCodeInputSchema.refine(
  (value) => /^[0-9A-Za-z]{20}$/u.test(value.replace(/[\s\-–—_.]/gu, '')),
  { message: 'A recovery code has 20 letters and digits. Check what you typed.' },
);

export const RecoverSchema = z
  .object({
    email: EmailSchema,
    recoveryCode: RecoveryCodeFieldSchema,
    newPassword: NewPasswordSchema,
    confirmPassword: z.string(),
  })
  .refine((value) => value.newPassword === value.confirmPassword, {
    path: ['confirmPassword'],
    message: 'The passwords do not match.',
  });
export type RecoverValues = z.input<typeof RecoverSchema>;

export const SignUpSchema = z
  .object({
    name: DisplayNameSchema,
    email: EmailSchema,
    password: NewPasswordSchema,
    confirmPassword: z.string(),
  })
  .refine((value) => value.password === value.confirmPassword, {
    path: ['confirmPassword'],
    message: 'The passwords do not match.',
  });
export type SignUpValues = z.input<typeof SignUpSchema>;

/** The password and a tick: two deliberate steps before something that cannot be undone. */
export const DeleteAccountSchema = z.object({
  currentPassword: PasswordInputSchema,
  understood: z.boolean().refine((value) => value, {
    message: 'Tick this box to confirm that you want to delete everything.',
  }),
});
export type DeleteAccountValues = z.input<typeof DeleteAccountSchema>;

export const CreateRecoveryCodeSchema = z.object({ currentPassword: PasswordInputSchema });
export type CreateRecoveryCodeValues = z.input<typeof CreateRecoveryCodeSchema>;

export const StartTwoStepSchema = StartTwoStepRequestSchema;
export type StartTwoStepValues = z.input<typeof StartTwoStepSchema>;
export const ConfirmTwoStepSchema = ConfirmTwoStepRequestSchema;
export type ConfirmTwoStepValues = z.input<typeof ConfirmTwoStepSchema>;
export const ChangeTwoStepSchema = ChangeTwoStepRequestSchema;
export type ChangeTwoStepValues = z.input<typeof ChangeTwoStepSchema>;

export const UpdateNameSchema = z.object({ name: DisplayNameSchema });
export type UpdateNameValues = z.input<typeof UpdateNameSchema>;

export const DocumentIdSchema = UuidSchema;

export const RenameDocumentSchema = z.object({ id: UuidSchema, title: DocumentTitleSchema });
export type RenameDocumentValues = z.input<typeof RenameDocumentSchema>;

/** What the browser says about a file it is about to upload. */
export const CreateDocumentInputSchema = CreateDocumentRequestSchema.pick({
  id: true,
  title: true,
  pageCount: true,
  capturedAt: true,
  folder: true,
});
export type CreateDocumentValues = z.input<typeof CreateDocumentInputSchema>;

export const DocumentTagsInputSchema = z.object({ id: UuidSchema, tags: DocumentTagsSchema });
export const DocumentFavoriteInputSchema = z.object({ id: UuidSchema, favorite: z.boolean() });
export const DocumentTrashedInputSchema = z.object({ id: UuidSchema, trashed: z.boolean() });
export const DocumentNoteInputSchema = z.object({ id: UuidSchema, note: DocumentNoteSchema });
export const DocumentReminderInputSchema = z.object({
  id: UuidSchema,
  reminder: DocumentReminderSchema.nullable(),
});

/** How many documents one request changes; a larger selection is sent in several. */
export const DOCUMENTS_PER_CHANGE = 20;

const DocumentChangeSchema = z.object({
  id: UuidSchema,
  title: DocumentTitleSchema.optional(),
  tags: DocumentTagsSchema.optional(),
  folder: DocumentFolderSchema.optional(),
  favorite: z.boolean().optional(),
  trashed: z.boolean().optional(),
});
/** One change for each of several documents. */
export type DocumentChange = z.input<typeof DocumentChangeSchema>;

export const DocumentChangesSchema = z.array(DocumentChangeSchema).min(1).max(DOCUMENTS_PER_CHANGE);
export const DocumentIdsSchema = z.array(UuidSchema).min(1).max(DOCUMENTS_PER_CHANGE);

// ── Sharing (§5.6) ───────────────────────────────────────────────────

export const OpenLinkInputSchema = OpenLinkRequestSchema.extend({ id: UuidSchema });
export const CreateLinkInputSchema = CreateLinkRequestSchema;

/** The form; a password only counts when its box is ticked. */
export const LinkFormSchema = z
  .object({ days: z.string(), withPassword: z.boolean(), password: z.string() })
  .superRefine(({ withPassword, password }, context) => {
    const checked = LinkPasswordSchema.safeParse(password);
    if (withPassword && !checked.success) {
      context.addIssue({
        code: 'custom',
        path: ['password'],
        message: checked.error.issues[0]?.message ?? 'Choose another password.',
      });
    }
  });
export type LinkFormValues = z.input<typeof LinkFormSchema>;

export const FolderNameInputSchema = z.object({ name: SharedFolderNameSchema });
export const RenameFolderInputSchema = FolderNameInputSchema.extend({ id: UuidSchema });
export const FolderMemberInputSchema = FolderMemberParamSchema;
export const FolderInvitationInputSchema = FolderInvitationParamSchema;
export const FolderDocumentInputSchema = SharedDocumentParamSchema;
export const FolderDocumentsInputSchema = AddFolderDocumentsRequestSchema.extend({
  id: UuidSchema,
});
export const InviteInputSchema = CreateInvitationRequestSchema.extend({ id: UuidSchema });
export const InvitationInputSchema = z.object({ id: UuidSchema, secret: ShareSecretSchema });

/** Tags typed by a person: trimmed, case-insensitively unique, within the API's limits. */
export function normaliseTags(tags: readonly string[]): string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const raw of tags) {
    const tag = raw.trim().replace(/\s+/gu, ' ');
    const key = tag.toLocaleLowerCase();
    if (tag !== '' && !seen.has(key)) {
      seen.add(key);
      result.push(tag);
    }
  }
  return result.slice(0, MAX_TAGS);
}

// ── Admin console ────────────────────────────────────────────────────

export const CreateUserSchema = z.object({
  email: EmailSchema,
  name: DisplayNameSchema,
  userType: UserTypeSchema,
});
export type CreateUserValues = z.input<typeof CreateUserSchema>;

const BYTES_PER_GB = 1_000_000_000;
/** The largest quota the form accepts: 100 TB. */
export const MAX_QUOTA_GB = 100_000;

/** The edit form works in decimal gigabytes; the API in bytes (null = unlimited). */
export const EditUserFormSchema = z
  .object({
    name: DisplayNameSchema,
    userType: UserTypeSchema,
    status: UserStatusSchema,
    unlimited: z.boolean(),
    quotaGb: z.string().trim(),
    /** Owner access (members only): switch the server AI on and off from the app. */
    isOwner: z.boolean(),
  })
  .superRefine((value, context) => {
    if (value.unlimited) {
      return;
    }
    const quota = Number(value.quotaGb);
    if (value.quotaGb === '' || !Number.isFinite(quota) || quota < 0 || quota > MAX_QUOTA_GB) {
      context.addIssue({
        code: 'custom',
        path: ['quotaGb'],
        message: `Enter a size between 0 and ${MAX_QUOTA_GB.toLocaleString('en-US')} GB.`,
      });
    }
  });
export type EditUserFormValues = z.input<typeof EditUserFormSchema>;

export function quotaBytesFromForm(values: { unlimited: boolean; quotaGb: string }): number | null {
  return values.unlimited ? null : Math.round(Number(values.quotaGb) * BYTES_PER_GB);
}

export function quotaGbForForm(bytes: number | null): string {
  return bytes === null ? '' : String(Math.round((bytes / BYTES_PER_GB) * 1000) / 1000);
}

export const UpdateUserSchema = z.object({
  id: UuidSchema,
  name: DisplayNameSchema.optional(),
  userType: UserTypeSchema.optional(),
  status: UserStatusSchema.optional(),
  storageQuotaBytes: z
    .number()
    .int()
    .nonnegative()
    .max(MAX_QUOTA_GB * BYTES_PER_GB)
    .nullable()
    .optional(),
  isOwner: z.boolean().optional(),
});
export type UpdateUserValues = z.input<typeof UpdateUserSchema>;

export const UserIdSchema = z.object({ id: UuidSchema });
