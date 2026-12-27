import { Module } from '@nestjs/common';
import { AdminKeysService } from './admin-keys.service.js';
import { AdminUsersService } from './admin-users.service.js';
import { AdminController } from './admin.controller.js';
import { ServerStatusService } from './server-status.service.js';
import { TwoStepController } from './two-step.controller.js';

@Module({
  controllers: [AdminController, TwoStepController],
  providers: [AdminUsersService, AdminKeysService, ServerStatusService],
  exports: [AdminUsersService, AdminKeysService],
})
export class AdminModule {}
