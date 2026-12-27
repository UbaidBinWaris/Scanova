-- Two-step sign-in for administrators: the key of the authenticator app (encrypted), since
-- when it is on, the last code that was used, and the hashes of the unused backup codes.
-- Additive only: the previous release keeps working on this schema.

-- AlterTable
ALTER TABLE "users" ADD COLUMN     "two_step_backup_hashes" BYTEA[] DEFAULT ARRAY[]::BYTEA[],
ADD COLUMN     "two_step_key_enc" BYTEA,
ADD COLUMN     "two_step_last_step" INTEGER,
ADD COLUMN     "two_step_since" TIMESTAMP(3);
