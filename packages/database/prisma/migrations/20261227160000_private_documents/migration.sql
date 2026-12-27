-- The private folder: documents that only their owner's phones show.
-- Additive only: the previous release keeps working on this schema.

-- AlterTable
ALTER TABLE "documents" ADD COLUMN     "is_private" BOOLEAN NOT NULL DEFAULT false;
