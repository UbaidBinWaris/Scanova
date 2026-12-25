-- Organising documents: a folder (encrypted name), favourites, and a trash that can be undone.
-- Additive only: the previous release keeps working on this schema.

-- AlterTable
ALTER TABLE "documents" ADD COLUMN     "favorite" BOOLEAN NOT NULL DEFAULT false,
ADD COLUMN     "folder_enc" BYTEA,
ADD COLUMN     "trashed_at" TIMESTAMP(3);

-- CreateIndex
CREATE INDEX "documents_trashed_at_idx" ON "documents"("trashed_at");
