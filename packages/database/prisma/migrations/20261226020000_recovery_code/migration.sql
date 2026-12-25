-- A recovery code: a member who forgot the password sets a new one with it.
-- Only a hash is kept. Additive only: the previous release keeps working on this schema.

-- AlterTable
ALTER TABLE "users" ADD COLUMN     "recovery_code_created_at" TIMESTAMP(3),
ADD COLUMN     "recovery_code_hash" BYTEA;
