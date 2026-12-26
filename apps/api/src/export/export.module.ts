import { Module } from '@nestjs/common';
import { DocumentsModule } from '../documents/documents.module.js';
import { ExportController } from './export.controller.js';
import { ExportService } from './export.service.js';

@Module({ imports: [DocumentsModule], controllers: [ExportController], providers: [ExportService] })
export class ExportModule {}
