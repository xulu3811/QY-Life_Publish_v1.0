import jwt from 'jsonwebtoken';
import { env } from '../config/env.js';

export type AppTokenScope = 'app_access' | 'app_refresh';

export interface AppTokenPayload {
  sub: string;
  phone?: string;
  tokenVersion: number;
  scope: AppTokenScope;
}

export interface AdminTokenPayload {
  sub: string;
  username: string;
  role: string;
  tokenVersion: number;
  mfaVerified: boolean;
  scope: 'admin';
}

export interface PrivateFileTokenPayload {
  fileKey: string;
  adminId: string;
  scope: 'private_file';
}

const SIGN_OPTS: jwt.SignOptions = { algorithm: 'HS256' };
const VERIFY_OPTS: jwt.VerifyOptions = { algorithms: ['HS256'] };

export function signAppAccessToken(input: { sub: string; phone?: string; tokenVersion: number }): string {
  const payload: AppTokenPayload = {
    sub: input.sub,
    phone: input.phone,
    tokenVersion: input.tokenVersion,
    scope: 'app_access',
  };
  return jwt.sign(payload, env.appJwtSecret, {
    ...SIGN_OPTS,
    expiresIn: env.appJwtAccessExpiresIn as jwt.SignOptions['expiresIn'],
  });
}

export function signAppRefreshToken(input: { sub: string; tokenVersion: number }): string {
  const payload: AppTokenPayload = {
    sub: input.sub,
    tokenVersion: input.tokenVersion,
    scope: 'app_refresh',
  };
  return jwt.sign(payload, env.appJwtSecret, {
    ...SIGN_OPTS,
    expiresIn: env.appJwtRefreshExpiresIn as jwt.SignOptions['expiresIn'],
  });
}

export function verifyAppToken(token: string, expectedScope: AppTokenScope = 'app_access'): AppTokenPayload {
  const decoded = jwt.verify(token, env.appJwtSecret, VERIFY_OPTS) as Partial<AppTokenPayload>;
  if (!decoded || typeof decoded.sub !== 'string' || decoded.scope !== expectedScope || typeof decoded.tokenVersion !== 'number') {
    throw new Error('Invalid app token scope or payload');
  }
  return decoded as AppTokenPayload;
}

export function signAdminToken(input: {
  sub: string;
  username: string;
  role: string;
  tokenVersion: number;
  mfaVerified: boolean;
}): string {
  const payload: AdminTokenPayload = {
    ...input,
    scope: 'admin',
  };
  return jwt.sign(payload, env.adminJwtSecret, {
    ...SIGN_OPTS,
    expiresIn: env.adminJwtExpiresIn as jwt.SignOptions['expiresIn'],
  });
}

export function verifyAdminToken(token: string): AdminTokenPayload {
  const decoded = jwt.verify(token, env.adminJwtSecret, VERIFY_OPTS) as Partial<AdminTokenPayload>;
  if (
    !decoded ||
    typeof decoded.sub !== 'string' ||
    typeof decoded.role !== 'string' ||
    typeof decoded.tokenVersion !== 'number' ||
    typeof decoded.mfaVerified !== 'boolean' ||
    decoded.scope !== 'admin'
  ) {
    throw new Error('Invalid admin token scope or payload');
  }
  return decoded as AdminTokenPayload;
}

export function signPrivateFileToken(fileKey: string, adminId: string, ttlSec = 300): string {
  const payload: PrivateFileTokenPayload = {
    fileKey,
    adminId,
    scope: 'private_file',
  };
  return jwt.sign(payload, env.adminJwtSecret, {
    ...SIGN_OPTS,
    expiresIn: ttlSec,
  });
}

export function verifyPrivateFileToken(token: string): PrivateFileTokenPayload {
  const decoded = jwt.verify(token, env.adminJwtSecret, VERIFY_OPTS) as Partial<PrivateFileTokenPayload>;
  if (!decoded || typeof decoded.fileKey !== 'string' || typeof decoded.adminId !== 'string' || decoded.scope !== 'private_file') {
    throw new Error('Invalid private file token');
  }
  return decoded as PrivateFileTokenPayload;
}
