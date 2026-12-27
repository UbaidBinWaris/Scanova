import { Body, Controller, Get, HttpCode, Post, Req } from '@nestjs/common';
import type { Success } from '@scanova/contracts/common';
import {
  ChangeTwoStepRequestSchema,
  ConfirmTwoStepRequestSchema,
  StartTwoStepRequestSchema,
  type BackupCodes,
  type ChangeTwoStepRequest,
  type ConfirmTwoStepRequest,
  type StartTwoStepRequest,
  type TwoStepSetup,
  type TwoStepStatus,
} from '@scanova/contracts/two-step';
import type { FastifyRequest } from 'fastify';
import { TwoStepService } from '../../auth/two-step.service.js';
import type { AuthContext } from '../../common/auth-context.js';
import { AdminOnly, CurrentAuth, Internal } from '../../common/decorators.js';
import { body } from '../../common/zod.pipe.js';

/** An administrator's own two-step sign-in (§5.5). Behind the same three locks as the console. */
@Controller('internal/admin/v1/two-step')
@Internal()
@AdminOnly()
export class TwoStepController {
  public constructor(private readonly twoStep: TwoStepService) {}

  @Get()
  public status(@CurrentAuth() auth: AuthContext): Promise<TwoStepStatus> {
    return this.twoStep.status(auth);
  }

  /** The answer is the only time the key is shown. */
  @Post('start')
  @HttpCode(200)
  public start(
    @CurrentAuth() auth: AuthContext,
    @Body(body(StartTwoStepRequestSchema)) request: StartTwoStepRequest,
  ): Promise<TwoStepSetup> {
    return this.twoStep.start(auth, request.currentPassword);
  }

  @Post('confirm')
  @HttpCode(200)
  public confirm(
    @CurrentAuth() auth: AuthContext,
    @Body(body(ConfirmTwoStepRequestSchema)) request: ConfirmTwoStepRequest,
    @Req() http: FastifyRequest,
  ): Promise<BackupCodes> {
    return this.twoStep.confirm(auth, request.code, http.ip);
  }

  @Post('backup-codes')
  @HttpCode(201)
  public replaceBackupCodes(
    @CurrentAuth() auth: AuthContext,
    @Body(body(ChangeTwoStepRequestSchema)) request: ChangeTwoStepRequest,
    @Req() http: FastifyRequest,
  ): Promise<BackupCodes> {
    return this.twoStep.replaceBackupCodes(auth, request.currentPassword, request.code, http.ip);
  }

  @Post('turn-off')
  @HttpCode(200)
  public async turnOff(
    @CurrentAuth() auth: AuthContext,
    @Body(body(ChangeTwoStepRequestSchema)) request: ChangeTwoStepRequest,
    @Req() http: FastifyRequest,
  ): Promise<Success> {
    await this.twoStep.turnOff(auth, request.currentPassword, request.code, http.ip);
    return { success: true };
  }
}
