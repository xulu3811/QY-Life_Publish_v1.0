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

function formatCtyunDate(date: Date): { eopDate: string; shortDate: string } {
  const pad = (n: number) => String(n).padStart(2, '0');
  const y = date.getUTCFullYear();
  const m = pad(date.getUTCMonth() + 1);
  const d = pad(date.getUTCDate());
  const hh = pad(date.getUTCHours());
  const mm = pad(date.getUTCMinutes());
  const ss = pad(date.getUTCSeconds());
  return {
    eopDate: `${y}${m}${d}T${hh}${mm}${ss}Z`,
    shortDate: `${y}${m}${d}`,
  };
}

/**
 * 中国电信天翼云短信（CTYun SMS API）签名与下发适配器
 * 通过环境变量 CTYUN_SMS_ACCESS_KEY / CTYUN_SMS_SECRET_KEY / CTYUN_SMS_SIGN_NAME / CTYUN_SMS_TEMPLATE_CODE 配置
 */
export class CtyunSmsProvider implements SmsProvider {
  readonly name = 'ctyun';

  async sendOtp(phone: string, code: string, purpose: string): Promise<SmsSendResult> {
    if (!env.ctyunSmsAccessKey || !env.ctyunSmsSecretKey || !env.ctyunSmsTemplateCode) {
      throw new Error('中国电信短信服务未配置完整（缺少 CTYUN_SMS_ACCESS_KEY / SECRET_KEY / TEMPLATE_CODE）');
    }

    const requestId = crypto.randomUUID();
    const { eopDate, shortDate } = formatCtyunDate(new Date());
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
      throw new Error('生产环境禁止使用 dev_console 短信通道，请配置中国电信短信参数');
    }
    const masked = phone.length >= 7 ? `${phone.slice(0, 3)}****${phone.slice(-4)}` : phone;
    console.log(`[SMS DEV_CONSOLE] phone=${masked} purpose=${purpose} code=${code}`);
    return { provider: this.name, delivered: true, requestId: `dev_${Date.now()}` };
  }
}

const ctyunProvider = new CtyunSmsProvider();
const devProvider = new DevConsoleSmsProvider();

export function getSmsProvider(): SmsProvider {
  return env.smsProvider === 'ctyun' ? ctyunProvider : devProvider;
}
