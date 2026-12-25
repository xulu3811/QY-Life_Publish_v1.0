import { env } from '../config/env.js';
import { ApiError } from '../lib/http.js';

export interface AiService {
  isEnabled(): boolean;
  recommend(query: string): Promise<{ answer: string; merchantIds: string[] }>;
  generateText(prompt: string): Promise<string>;
}

/**
 * AI 服务适配器（按用户决策默认关闭，杜绝匿名刷爆模型额度与全表倾倒；
 * 未来在环境变量启用 AI_PROVIDER 与 AI_API_KEY 后可平滑接入）
 */
class DisabledAiService implements AiService {
  isEnabled(): boolean {
    return false;
  }

  async recommend(): Promise<never> {
    throw new ApiError(503, 'AI 智能推荐服务暂未开通');
  }

  async generateText(): Promise<never> {
    throw new ApiError(503, 'AI 智能文案润色服务暂未开通');
  }
}

const disabledService = new DisabledAiService();

export function getAiProvider(): AiService {
  if (!env.aiModerationEnabled || env.aiProvider === 'disabled' || !env.aiApiKey) {
    return disabledService;
  }
  return disabledService;
}
