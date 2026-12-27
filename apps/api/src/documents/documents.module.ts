import { Module } from '@nestjs/common';
import { DocumentsController } from './documents.controller.js';
import { DocumentsService } from './documents.service.js';
import { PageChangesService } from './page-changes.service.js';
import { PagesService } from './pages.service.js';
import { UploadService } from './upload.service.js';

@Module({
  controllers: [DocumentsController],
  providers: [DocumentsService, PagesService, PageChangesService, UploadService],
  exports: [DocumentsService],
})
export class DocumentsModule {}
