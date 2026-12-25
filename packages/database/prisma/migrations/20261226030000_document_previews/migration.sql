-- A small picture of each document's first page, for lists.
-- A table of its own (not another file variant): the previous release does not know it
-- and keeps working on this schema.

-- CreateTable
CREATE TABLE "document_previews" (
    "id" SERIAL NOT NULL,
    "document_id" INTEGER NOT NULL,
    "source_object_id" UUID NOT NULL,
    "object_id" UUID,
    "object_key" TEXT,
    "size_bytes" INTEGER,
    "sha256" BYTEA,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "document_previews_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "document_previews_document_id_key" ON "document_previews"("document_id");

-- CreateIndex
CREATE UNIQUE INDEX "document_previews_object_id_key" ON "document_previews"("object_id");

-- CreateIndex
CREATE UNIQUE INDEX "document_previews_object_key_key" ON "document_previews"("object_key");

-- AddForeignKey
ALTER TABLE "document_previews" ADD CONSTRAINT "document_previews_document_id_fkey" FOREIGN KEY ("document_id") REFERENCES "documents"("id") ON DELETE CASCADE ON UPDATE CASCADE;
