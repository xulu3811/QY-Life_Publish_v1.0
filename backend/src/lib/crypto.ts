import crypto from 'node:crypto';
import { env } from '../config/env.js';

const CHAT_AES_KEY = crypto.scryptSync(env.chatSecretKey, 'qylife-chat-aes-v2', 32);
const PII_AES_KEY = crypto.scryptSync(env.kycPepper, 'qylife-pii-aes-v2', 32);
const ALGORITHM = 'aes-256-gcm';
const CHAT_PREFIX = 'ENC_GCM_V2:';
const PII_PREFIX = 'PII_GCM_V2:';

function encryptWithKey(plaintext: string, key: Buffer, prefix: string): string {
  if (!plaintext) return '';
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv(ALGORITHM, key, iv);
  let encrypted = cipher.update(plaintext, 'utf8', 'hex');
  encrypted += cipher.final('hex');
  const authTag = cipher.getAuthTag().toString('hex');
  return `${prefix}${iv.toString('hex')}:${authTag}:${encrypted}`;
}

function decryptWithKeyStrict(cipherString: string, key: Buffer, prefix: string): string {
  if (!cipherString) return '';
  if (!cipherString.startsWith(prefix)) {
    throw new Error('Ciphertext prefix mismatch');
  }
  const parts = cipherString.slice(prefix.length).split(':');
  if (parts.length !== 3) {
    throw new Error('Malformed ciphertext structure');
  }
  const [ivHex, authTagHex, encryptedHex] = parts;
  const iv = Buffer.from(ivHex, 'hex');
  const authTag = Buffer.from(authTagHex, 'hex');
  if (iv.length !== 12 || authTag.length !== 16) {
    throw new Error('Invalid IV or GCM authentication tag length');
  }
  const decipher = crypto.createDecipheriv(ALGORITHM, key, iv);
  decipher.setAuthTag(authTag);
  let decrypted = decipher.update(encryptedHex, 'hex', 'utf8');
  decrypted += decipher.final('utf8');
  return decrypted;
}

/**
 * 使用独立密钥执行 AES-256-GCM 静态加密（Fail-Closed：失败直接抛出异常，严禁降级存明文）
 */
export function encryptChatMessage(plaintext: string): string {
  return encryptWithKey(plaintext, CHAT_AES_KEY, CHAT_PREFIX);
}

/**
 * 严格解密聊天记录（密文被篡改时抛出异常，供证据链核验使用）
 */
export function decryptChatMessageStrict(cipherString: string): string {
  return decryptWithKeyStrict(cipherString, CHAT_AES_KEY, CHAT_PREFIX);
}

/**
 * 展示层解密聊天记录（兼容历史未加密系统提示，密文受损时返回告警占位符）
 */
export function decryptChatMessage(cipherString: string): string {
  if (!cipherString) return '';
  if (!cipherString.startsWith(CHAT_PREFIX)) {
    return cipherString;
  }
  try {
    return decryptChatMessageStrict(cipherString);
  } catch {
    return '[加密对话已受损或被非法篡改]';
  }
}

/** 高敏个人字段 / TOTP 密钥落库加密（Fail-Closed） */
export function encryptSensitiveField(plaintext: string): string {
  return encryptWithKey(plaintext, PII_AES_KEY, PII_PREFIX);
}

/** 高敏个人字段 / TOTP 密钥解密 */
export function decryptSensitiveField(cipherString: string): string {
  if (!cipherString) return '';
  return decryptWithKeyStrict(cipherString, PII_AES_KEY, PII_PREFIX);
}

/** 身份证号不可逆加盐 HMAC-SHA256 摘要（唯一防重索引） */
export function hmacIdentity(idCard: string): string {
  const normalized = idCard.trim().toUpperCase();
  if (!normalized) {
    throw new Error('Identity value cannot be empty');
  }
  return crypto.createHmac('sha256', env.kycPepper).update(normalized, 'utf8').digest('hex');
}

/** 身份证号合规脱敏显示（仅保留前 4 后 4） */
export function maskIdCard(idCard: string): string {
  const s = idCard.trim().toUpperCase();
  if (s.length >= 10) {
    return `${s.slice(0, 4)}${'*'.repeat(s.length - 8)}${s.slice(-4)}`;
  }
  if (s.length >= 4) {
    return `${s.slice(0, 2)}${'*'.repeat(s.length - 3)}${s.slice(-1)}`;
  }
  return '****';
}

export interface EvidenceHashInput {
  sessionId: string;
  seq: number;
  senderId: string;
  timestamp: string | Date;
  plaintext: string;
  prevHash?: string | null;
  mediaHash?: string | null;
}

/**
 * 密码学防篡改存证链哈希（规范 JSON 序列化 + SHA-256，杜绝分隔符碰撞）
 */
export function generateEvidenceHash(input: EvidenceHashInput): string {
  const tsStr = input.timestamp instanceof Date ? input.timestamp.toISOString() : String(input.timestamp);
  const canonical = JSON.stringify([
    input.sessionId,
    input.seq,
    input.senderId,
    tsStr,
    input.plaintext,
    input.mediaHash ?? null,
    input.prevHash ?? 'GENESIS_BLOCK',
  ]);
  return crypto.createHash('sha256').update(canonical, 'utf8').digest('hex');
}

export interface EvidenceChainRecord {
  sessionId: string;
  seq: number;
  senderId: string;
  createdAt: string | Date;
  content: string;
  isEncrypted?: boolean;
  mediaHash?: string | null;
  evidenceHash?: string | null;
}

export interface EvidenceChainVerificationResult {
  valid: boolean;
  checkedCount: number;
  brokenAtSeq?: number;
  reason?: string;
}

/** 校验整条会话聊天记录的加密完整性与级联 SHA-256 哈希链连续性 */
export function verifyEvidenceChain(records: EvidenceChainRecord[]): EvidenceChainVerificationResult {
  let prevHash: string | null = null;
  let expectedSeq = 1;

  for (const rec of records) {
    if (rec.seq !== expectedSeq) {
      return {
        valid: false,
        checkedCount: expectedSeq - 1,
        brokenAtSeq: rec.seq,
        reason: `Sequence gap or out-of-order message: expected seq ${expectedSeq}, got ${rec.seq}`,
      };
    }

    let plaintext: string;
    try {
      plaintext = rec.isEncrypted !== false && rec.content.startsWith(CHAT_PREFIX)
        ? decryptChatMessageStrict(rec.content)
        : rec.content;
    } catch {
      return {
        valid: false,
        checkedCount: expectedSeq - 1,
        brokenAtSeq: rec.seq,
        reason: `Ciphertext integrity failure at seq ${rec.seq}`,
      };
    }

    const expectedHash = generateEvidenceHash({
      sessionId: rec.sessionId,
      seq: rec.seq,
      senderId: rec.senderId,
      timestamp: rec.createdAt,
      plaintext,
      prevHash,
      mediaHash: rec.mediaHash ?? null,
    });

    if (!rec.evidenceHash || rec.evidenceHash !== expectedHash) {
      return {
        valid: false,
        checkedCount: expectedSeq - 1,
        brokenAtSeq: rec.seq,
        reason: `Evidence hash mismatch at seq ${rec.seq}`,
      };
    }

    prevHash = expectedHash;
    expectedSeq += 1;
  }

  return { valid: true, checkedCount: records.length };
}
