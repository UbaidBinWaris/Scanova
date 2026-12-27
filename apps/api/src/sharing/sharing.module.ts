import { Module } from '@nestjs/common';
import { DocumentsModule } from '../documents/documents.module.js';
import { FolderDocumentsService } from './folder-documents.service.js';
import { FolderPeopleService } from './folder-people.service.js';
import { FoldersService } from './folders.service.js';
import { InvitationsController } from './invitations.controller.js';
import { LinkVisitsService } from './link-visits.service.js';
import { LinksController } from './links.controller.js';
import { LinksService } from './links.service.js';
import { SharedDocumentsService } from './shared-documents.service.js';
import { SharedFoldersController } from './shared-folders.controller.js';

/** Links for people without an account, and folders several members see (§5.6). */
@Module({
  imports: [DocumentsModule],
  controllers: [LinksController, SharedFoldersController, InvitationsController],
  providers: [
    SharedDocumentsService,
    LinksService,
    LinkVisitsService,
    FoldersService,
    FolderPeopleService,
    FolderDocumentsService,
  ],
  exports: [LinkVisitsService],
})
export class SharingModule {}
