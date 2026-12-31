import crypto from 'node:crypto';
import axios from 'axios';
import { env } from '../config/env.js';

export interface SmsSendResult {
  provider: string;
  delivered: boolean;
  requestId?: string;
}

export interface SmsProvider {
  readonly name: string;
  sendOtp(phone: string, code: string, purpose: string): Promise<SmsSendResult>;
}

/** 使用密码学安全随机数生成 6 位数字验证码 */
export function generateSecureOtp(): string {
  return String(crypto.randomInt(100_000, 1_000_000));
}

function formatUtcIsoBasic(date: Date): { amzDate: string; shortDate: string } {
  const pad = (n: number) => String(n).padStart(2, '0');
  const y = date.getUTCFullYear();
  const m = pad(date.getUTCMonth() + 1);
  const d = pad(date.getUTCDate());
  const hh = pad(date.getUTCHours());
  const mm = pad(date.getUTCMinutes());
  const ss = pad(date.getUTCSeconds());
  return {
    amzDate: `${y}${m}${d}T${hh}${mm}${ss}Z`,
    shortDate: `${y}${m}${d}`,
  };
}

export interface JdCloudSignInput {
  method: string;
  host: string;
  canonicalUri: string;
  canonicalQuery?: string;
  contentType: string;
  body: string;
  region: string;
  service: string;
  accessKey: string;
  secretKey: string;
  date?: Date;
  nonce?: string;
}

export interface JdCloudSignedHeaders {
  [key: string]: string;
  'Content-Type': string;
  Host: string;
  'x-jdcloud-algorithm': string;
  'x-jdcloud-date': string;
  'x-jdcloud-nonce': string;
  Authorization: string;
}

/**
 * 京东云 OpenAPI v2 原生签名算法（JDCLOUD2-HMAC-SHA256，零第三方 SDK 依赖）
 * 严格遵循京东云官方文档：CanonicalRequest -> StringToSign -> kDate/kRegion/kService/kSigning -> Signature
 */
export function signJdCloudRequest(input: JdCloudSignInput): JdCloudSignedHeaders {
  const now = input.date ?? new Date();
  const { amzDate, shortDate } = formatUtcIsoBasic(now);
  const nonce = input.nonce ?? crypto.randomUUID();
  const algorithm = 'JDCLOUD2-HMAC-SHA256';
  const method = input.method.toUpperCase();
  const canonicalQuery = input.canonicalQuery ?? '';
  const hashedPayload = crypto.createHash('sha256').update(input.body, 'utf8').digest('hex');

  const signedHeadersList = ['content-type', 'host', 'x-jdcloud-date', 'x-jdcloud-nonce'];
  const headerMap: Record<string, string> = {
    'content-type': input.contentType.trim(),
    host: input.host.trim(),
    'x-jdcloud-date': amzDate,
    'x-jdcloud-nonce': nonce,
  };
  const canonicalHeaders = signedHeadersList.map((k) => `${k}:${headerMap[k]}\n`).join('');
  const signedHeaders = signedHeadersList.join(';');

  const canonicalRequest = [
    method,
    input.canonicalUri,
    canonicalQuery,
    canonicalHeaders,
    signedHeaders,
    hashedPayload,
  ].join('\n');

  const hashedCanonicalRequest = crypto.createHash('sha256').update(canonicalRequest, 'utf8').digest('hex');
  const credentialScope = `${shortDate}/${input.region}/${input.service}/jdcloud2_request`;
  const stringToSign = [algorithm, amzDate, credentialScope, hashedCanonicalRequest].join('\n');

  const kDate = crypto.createHmac('sha256', `JDCLOUD2${input.secretKey}`).update(shortDate, 'utf8').digest();
  const kRegion = crypto.createHmac('sha256', kDate).update(input.region, 'utf8').digest();
  const kService = crypto.createHmac('sha256', kRegion).update(input.service, 'utf8').digest();
  const kSigning = crypto.createHmac('sha256', kService).update('jdcloud2_request', 'utf8').digest();
  const signature = crypto.createHmac('sha256', kSigning).update(stringToSign, 'utf8').digest('hex');

  const authorization = `${algorithm} Credential=${input.accessKey}/${credentialScope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;

  return {
    'Content-Type': input.contentType,
    Host: input.host,
    'x-jdcloud-algorithm': algorithm,
    'x-jdcloud-date': amzDate,
    'x-jdcloud-nonce': nonce,
    Authorization: authorization,
  };
}

/**
 * 京东云文本短信服务（JD Cloud SMS batchSend API）原生适配器
 * 环境变量：JDCLOUD_SMS_REGION / JDCLOUD_SMS_ACCESS_KEY / JDCLOUD_SMS_SECRET_KEY / JDCLOUD_SMS_SIGN_ID / JDCLOUD_SMS_TEMPLATE_ID
 */
export class JdCloudSmsProvider implements SmsProvider {
  readonly name = 'jdcloud';

  async sendOtp(phone: string, code: string, _purpose: string): Promise<SmsSendResult> {
    if (
      !env.jdcloudSmsAccessKey ||
      !env.jdcloudSmsSecretKey ||
      !env.jdcloudSmsSignId ||
      !env.jdcloudSmsTemplateId
    ) {
      throw new Error(
        '京东云短信服务尚未配置密钥或模板（请联系管理员在服务器配置 JDCLOUD_SMS_ACCESS_KEY / SECRET_KEY / SIGN_ID / TEMPLATE_ID）',
      );
    }

    const region = env.jdcloudSmsRegion || 'cn-north-1';
    const canonicalUri = `/v1/regions/${encodeURIComponent(region)}/batchSend`;
    const endpointUrl = new URL(`${env.jdcloudSmsEndpoint}${canonicalUri}`);
    const contentType = 'application/json';
    const bodyStr = JSON.stringify({
      templateId: env.jdcloudSmsTemplateId,
      signId: env.jdcloudSmsSignId,
      phoneList: [phone],
      params: [code],
    });

    const headers = signJdCloudRequest({
      method: 'POST',
      host: endpointUrl.host,
      canonicalUri,
      contentType,
      body: bodyStr,
      region,
      service: 'sms',
      accessKey: env.jdcloudSmsAccessKey,
      secretKey: env.jdcloudSmsSecretKey,
    });

    const resp = await axios.post(endpointUrl.toString(), bodyStr, {
      timeout: 8000,
      headers,
    });

    const payload = resp.data as {
      requestId?: string;
      error?: { code?: number; message?: string; status?: string };
      result?: { status?: boolean; code?: string; message?: string };
    };

    if (payload?.error) {
      throw new Error(`京东云短信下发失败: ${payload.error.message || payload.error.status || payload.error.code}`);
    }
    if (payload?.result && payload.result.status === false) {
      throw new Error(`京东云短信发送被拒: ${payload.result.message || payload.result.code || '未知原因'}`);
    }

    return {
      provider: this.name,
      delivered: true,
      requestId: payload?.requestId,
    };
  }
}

/**
 * 中国电信天翼云短信（CTYun SMS API）签名与下发适配器（保留作为备用通道）
 * 通过环境变量 CTYUN_SMS_ACCESS_KEY / CTYUN_SMS_SECRET_KEY / CTYUN_SMS_SIGN_NAME / CTYUN_SMS_TEMPLATE_CODE 配置
 */
export class CtyunSmsProvider implements SmsProvider {
  readonly name = 'ctyun';

  async sendOtp(phone: string, code: string, purpose: string): Promise<SmsSendResult> {
    if (!env.ctyunSmsAccessKey || !env.ctyunSmsSecretKey || !env.ctyunSmsTemplateCode) {
      throw new Error('中国电信短信服务未配置完整（缺少 CTYUN_SMS_ACCESS_KEY / SECRET_KEY / TEMPLATE_CODE）');
    }

    const requestId = crypto.randomUUID();
    const { amzDate: eopDate, shortDate } = formatUtcIsoBasic(new Date());
    const bodyObj = {
      action: 'SendSms',
      phoneNumber: phone,
      signName: env.ctyunSmsSignName,
      templateCode: env.ctyunSmsTemplateCode,
      templateParam: JSON.stringify({ code, purpose }),
    };
    const bodyStr = JSON.stringify(bodyObj);
    const bodySha256 = crypto.createHash('sha256').update(bodyStr, 'utf8').digest('hex');

    // CTYun EOP HMAC-SHA256 签名链
    const canonicalHeader = `ctyun-eop-request-id:${requestId}\neop-date:${eopDate}\n`;
    const signStr = `${canonicalHeader}\n\n${bodySha256}`;
    const kTime = crypto.createHmac('sha256', env.ctyunSmsSecretKey).update(eopDate, 'utf8').digest();
    const kAk = crypto.createHmac('sha256', kTime).update(env.ctyunSmsAccessKey, 'utf8').digest();
    const kDate = crypto.createHmac('sha256', kAk).update(shortDate, 'utf8').digest();
    const signature = crypto.createHmac('sha256', kDate).update(signStr, 'utf8').digest('base64');

    const authHeader = `${env.ctyunSmsAccessKey} Headers=ctyun-eop-request-id;eop-date Signature=${signature}`;

    const resp = await axios.post(env.ctyunSmsEndpoint, bodyStr, {
      timeout: 8000,
      headers: {
        'Content-Type': 'application/json;charset=utf-8',
        'ctyun-eop-request-id': requestId,
        'eop-date': eopDate,
        'Eop-Authorization': authHeader,
      },
    });

    const data = resp.data as { code?: string; message?: string; requestId?: string };
    if (data?.code && data.code !== 'OK' && data.code !== '0') {
      throw new Error(`电信短信下发失败: ${data.message || data.code}`);
    }

    return {
      provider: this.name,
      delivered: true,
      requestId: data?.requestId || requestId,
    };
  }
}

/** 仅限非生产环境使用的控制台日志短信适配器（严禁向 HTTP 客户端回传验证码原文） */
export class DevConsoleSmsProvider implements SmsProvider {
  readonly name = 'dev_console';

  async sendOtp(phone: string, code: string, purpose: string): Promise<SmsSendResult> {
    if (env.isProd) {
      throw new Error('生产环境禁止使用 dev_console 短信通道，请配置京东云短信参数');
    }
    const masked = phone.length >= 7 ? `${phone.slice(0, 3)}****${phone.slice(-4)}` : phone;
    console.log(`[SMS DEV_CONSOLE] phone=${masked} purpose=${purpose} code=${code}`);
    return { provider: this.name, delivered: true, requestId: `dev_${Date.now()}` };
  }
}

const jdcloudProvider = new JdCloudSmsProvider();
const ctyunProvider = new CtyunSmsProvider();
const devProvider = new DevConsoleSmsProvider();

export function getSmsProvider(): SmsProvider {
  if (env.smsProvider === 'jdcloud') return jdcloudProvider;
  if (env.smsProvider === 'ctyun') return ctyunProvider;
  return devProvider;
}
