import { z } from 'zod';
import { PasswordInputSchema, TwoStepCodeInputSchema } from './auth.js';
import { IsoDateTimeSchema } from './common.js';

/** Two-step sign-in of an administrator (§5.5): their own settings, web console only (§7.4). */

export const TwoStepStatusSchema = z.object({
  /** Null while it is off. */
  since: IsoDateTimeSchema.nullable(),
  backupCodesLeft: z.number().int().nonnegative(),
});
export type TwoStepStatus = z.infer<typeof TwoStepStatusSchema>;

/** The password again, so an unlocked computer is not enough to change how its owner signs in. */
export const StartTwoStepRequestSchema = z.object({ currentPassword: PasswordInputSchema });
export type StartTwoStepRequest = z.infer<typeof StartTwoStepRequestSchema>;

/** What goes into the authenticator app: as a QR code (`uri`) or typed by hand (`key`). */
export const TwoStepSetupSchema = z.object({ key: z.string(), uri: z.string() });
export type TwoStepSetup = z.infer<typeof TwoStepSetupSchema>;

/** A first code from the app proves that it holds the key. Only then is two-step sign-in on. */
export const ConfirmTwoStepRequestSchema = z.object({ code: TwoStepCodeInputSchema });
export type ConfirmTwoStepRequest = z.infer<typeof ConfirmTwoStepRequestSchema>;

/** Turning it off, and making new backup codes: the password and a code. */
export const ChangeTwoStepRequestSchema = z.object({
  currentPassword: PasswordInputSchema,
  code: TwoStepCodeInputSchema,
});
export type ChangeTwoStepRequest = z.infer<typeof ChangeTwoStepRequestSchema>;

/** Shown once: the server keeps only hashes. Each code works once. */
export const BackupCodesSchema = z.object({ codes: z.array(z.string()) });
export type BackupCodes = z.infer<typeof BackupCodesSchema>;
