import { Module } from '@nestjs/common';
import { SharingModule } from '../../sharing/sharing.module.js';
import { WebAuthController } from './web-auth.controller.js';
import { WebLinksController } from './web-links.controller.js';

@Module({ imports: [SharingModule], controllers: [WebAuthController, WebLinksController] })
export class WebModule {}
