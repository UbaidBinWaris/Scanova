-- Links for people without an account, and folders several members see (docs/ARCHITECTURE.md §5.6).
-- Additive only: the previous release keeps working on this schema.

-- CreateEnum
CREATE TYPE "shared_folder_role" AS ENUM ('VIEWER', 'CONTRIBUTOR');

-- CreateTable
CREATE TABLE "share_links" (
    "id" SERIAL NOT NULL,
    "public_id" UUID NOT NULL,
    "user_id" INTEGER NOT NULL,
    "secret_hash" BYTEA NOT NULL,
    "secret_enc" BYTEA NOT NULL,
    "password_hash" TEXT,
    "failed_attempts" INTEGER NOT NULL DEFAULT 0,
    "open_count" INTEGER NOT NULL DEFAULT 0,
    "last_opened_at" TIMESTAMP(3),
    "expires_at" TIMESTAMP(3) NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "share_links_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "share_link_documents" (
    "id" SERIAL NOT NULL,
    "link_id" INTEGER NOT NULL,
    "document_id" INTEGER NOT NULL,
    "position" INTEGER NOT NULL,

    CONSTRAINT "share_link_documents_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "share_link_visits" (
    "id" SERIAL NOT NULL,
    "link_id" INTEGER NOT NULL,
    "token_hash" BYTEA NOT NULL,
    "expires_at" TIMESTAMP(3) NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "share_link_visits_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "shared_folders" (
    "id" SERIAL NOT NULL,
    "public_id" UUID NOT NULL,
    "owner_id" INTEGER NOT NULL,
    "name_enc" BYTEA NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "shared_folders_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "shared_folder_members" (
    "id" SERIAL NOT NULL,
    "public_id" UUID NOT NULL,
    "folder_id" INTEGER NOT NULL,
    "user_id" INTEGER NOT NULL,
    "role" "shared_folder_role" NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "shared_folder_members_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "shared_folder_documents" (
    "id" SERIAL NOT NULL,
    "folder_id" INTEGER NOT NULL,
    "document_id" INTEGER NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "shared_folder_documents_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "shared_folder_invitations" (
    "id" SERIAL NOT NULL,
    "public_id" UUID NOT NULL,
    "folder_id" INTEGER NOT NULL,
    "secret_hash" BYTEA NOT NULL,
    "role" "shared_folder_role" NOT NULL,
    "expires_at" TIMESTAMP(3) NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "shared_folder_invitations_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "share_links_public_id_key" ON "share_links"("public_id");

-- CreateIndex
CREATE INDEX "share_links_user_id_created_at_idx" ON "share_links"("user_id", "created_at");

-- CreateIndex
CREATE INDEX "share_links_expires_at_idx" ON "share_links"("expires_at");

-- CreateIndex
CREATE INDEX "share_link_documents_document_id_idx" ON "share_link_documents"("document_id");

-- CreateIndex
CREATE UNIQUE INDEX "share_link_documents_link_id_document_id_key" ON "share_link_documents"("link_id", "document_id");

-- CreateIndex
CREATE UNIQUE INDEX "share_link_visits_token_hash_key" ON "share_link_visits"("token_hash");

-- CreateIndex
CREATE INDEX "share_link_visits_link_id_idx" ON "share_link_visits"("link_id");

-- CreateIndex
CREATE INDEX "share_link_visits_expires_at_idx" ON "share_link_visits"("expires_at");

-- CreateIndex
CREATE UNIQUE INDEX "shared_folders_public_id_key" ON "shared_folders"("public_id");

-- CreateIndex
CREATE INDEX "shared_folders_owner_id_created_at_idx" ON "shared_folders"("owner_id", "created_at");

-- CreateIndex
CREATE UNIQUE INDEX "shared_folder_members_public_id_key" ON "shared_folder_members"("public_id");

-- CreateIndex
CREATE INDEX "shared_folder_members_user_id_idx" ON "shared_folder_members"("user_id");

-- CreateIndex
CREATE UNIQUE INDEX "shared_folder_members_folder_id_user_id_key" ON "shared_folder_members"("folder_id", "user_id");

-- CreateIndex
CREATE INDEX "shared_folder_documents_document_id_idx" ON "shared_folder_documents"("document_id");

-- CreateIndex
CREATE UNIQUE INDEX "shared_folder_documents_folder_id_document_id_key" ON "shared_folder_documents"("folder_id", "document_id");

-- CreateIndex
CREATE UNIQUE INDEX "shared_folder_invitations_public_id_key" ON "shared_folder_invitations"("public_id");

-- CreateIndex
CREATE INDEX "shared_folder_invitations_folder_id_idx" ON "shared_folder_invitations"("folder_id");

-- CreateIndex
CREATE INDEX "shared_folder_invitations_expires_at_idx" ON "shared_folder_invitations"("expires_at");

-- AddForeignKey
ALTER TABLE "share_links" ADD CONSTRAINT "share_links_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "share_link_documents" ADD CONSTRAINT "share_link_documents_link_id_fkey" FOREIGN KEY ("link_id") REFERENCES "share_links"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "share_link_documents" ADD CONSTRAINT "share_link_documents_document_id_fkey" FOREIGN KEY ("document_id") REFERENCES "documents"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "share_link_visits" ADD CONSTRAINT "share_link_visits_link_id_fkey" FOREIGN KEY ("link_id") REFERENCES "share_links"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "shared_folders" ADD CONSTRAINT "shared_folders_owner_id_fkey" FOREIGN KEY ("owner_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "shared_folder_members" ADD CONSTRAINT "shared_folder_members_folder_id_fkey" FOREIGN KEY ("folder_id") REFERENCES "shared_folders"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "shared_folder_members" ADD CONSTRAINT "shared_folder_members_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "shared_folder_documents" ADD CONSTRAINT "shared_folder_documents_folder_id_fkey" FOREIGN KEY ("folder_id") REFERENCES "shared_folders"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "shared_folder_documents" ADD CONSTRAINT "shared_folder_documents_document_id_fkey" FOREIGN KEY ("document_id") REFERENCES "documents"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "shared_folder_invitations" ADD CONSTRAINT "shared_folder_invitations_folder_id_fkey" FOREIGN KEY ("folder_id") REFERENCES "shared_folders"("id") ON DELETE CASCADE ON UPDATE CASCADE;
