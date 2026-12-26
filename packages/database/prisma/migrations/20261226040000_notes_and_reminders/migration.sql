-- A note and a reminder on a document, both encrypted like its title.
-- Additive only: the previous release keeps working on this schema.

-- AlterTable
ALTER TABLE "documents" ADD COLUMN     "note_enc" BYTEA,
ADD COLUMN     "reminder_enc" BYTEA;
