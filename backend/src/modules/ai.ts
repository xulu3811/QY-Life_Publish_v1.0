import { Router } from 'express';
import { z } from 'zod';
import { ok } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { getAiProvider } from '../services/ai.js';
import { SchemaEngine } from '../services/schema_engine.js';
import { resolveCategoryPrefix } from '../data/publish-presets.js';

const router = Router();

export interface SmartCopyInput {
  title?: string | null;
  draft?: string | null;
  category?: string | null;
  categoryId?: string | null;
  intent?: 'SUPPLY' | 'DEMAND';
  price?: string | null;
  priceType?: 'EXACT' | 'RANGE' | 'NEGOTIABLE' | 'FREE';
  priceUnit?: string | null;
  location?: string | null;
  attributes?: Record<string, unknown>;
}

export interface SmartCopyVariant {
  style: string;
  title: string;
  description: string;
}

const CATEGORY_COPY_META: Record<
  string,
  { name: string; supplyNoun: string; demandNoun: string; supplyTrust: string; demandTrust: string }
> = {
  cat_1_idle: {
    name: '个人闲置',
    supplyNoun: '自用闲置好物',
    demandNoun: '闲置物品',
    supplyTrust: '功能完好无暗病，支持清远同城当面验货自提，诚心要可小刀',
    demandTrust: '诚心自用求购，成色正常即可，价格合适随时同城自提',
  },
  cat_2_service: {
    name: '家政护理',
    supplyNoun: '专业家政护理服务',
    demandNoun: '靠谱家政阿姨',
    supplyTrust: '自带专业工具与清洁用品，细节到位准时上门，满意再结算',
    demandTrust: '家庭环境整洁好沟通，待遇从优、长期稳定，欢迎联系详谈',
  },
  cat_3_repair: {
    name: '便民维修',
    supplyNoun: '本地便民维修服务',
    demandNoun: '附近维修师傅',
    supplyTrust: '清远本地老师傅就近快速上门，先报价后施工，明码标价无隐形收费',
    demandTrust: '家里设备急需检修，期待经验丰富、收费公道的本地师傅联系',
  },
  cat_4_fresh: {
    name: '农特生鲜',
    supplyNoun: '清远本地农特生鲜',
    demandNoun: '本地农特食材',
    supplyTrust: '清远产地直供、新鲜现采/现宰，足斤足两品质放心，支持自提或同城送达',
    demandTrust: '个人或团体采购，看重原产地新鲜品质，有货源欢迎报价联系',
  },
  cat_5_rent: {
    name: '房屋出租',
    supplyNoun: '优质房源直租',
    demandNoun: '合适租房',
    supplyTrust: '房源真实采光通透，周边生活出行便利，随时可约实地看房',
    demandTrust: '上班族/家庭自住，爱惜房屋按时交租，计划长期稳定租住',
  },
  cat_6_sale: {
    name: '二手房产',
    supplyNoun: '优质二手房源',
    demandNoun: '自住二手房',
    supplyTrust: '产权清晰手续齐全，采光通风俱佳，诚心出售看房随时配合',
    demandTrust: '刚需诚心购房，资金规划到位，有合适房源的业主欢迎直接联系',
  },
  cat_7_carpool: {
    name: '拼车',
    supplyNoun: '舒适顺风车出行',
    demandNoun: '顺路顺风车',
    supplyTrust: '老司机平稳驾驶、车内整洁禁烟，准时出发不绕路，合理分摊路费',
    demandTrust: '准时守约、行李不多，可配合车主就近上车，有顺路车请联系',
  },
  cat_8_rental: {
    name: '租车',
    supplyNoun: '本地优质车源出租',
    demandNoun: '同城租车/包车需求',
    supplyTrust: '车况准新定期保养、保险齐全手续简便，支持清远同城送车上门或门店看车',
    demandTrust: '证件齐全爱惜车辆、按时归还诚信守约，有合适车源欢迎报价联系',
  },
  cat_9_edu: {
    name: '教育培训',
    supplyNoun: '本地口碑课程/驾培',
    demandNoun: '培训辅导课程',
    supplyTrust: '专业师资耐心指导、收费公开透明，支持先体验试听或实地了解',
    demandTrust: '希望找清远本地教学规范、口碑好的老师或机构，欢迎发课程简介',
  },
  cat_10_life: {
    name: '本地生活',
    supplyNoun: '清远特色吃喝玩乐',
    demandNoun: '本地生活推荐',
    supplyTrust: '清远地道风味与贴心服务，交通便利环境舒适，同城邻里享专属礼遇',
    demandTrust: '想找清远本地口碑好、性价比高的好去处，欢迎商家和老乡推荐',
  },
};

function formatPricePhrase(input: SmartCopyInput): string {
  if (input.priceType === 'FREE') return '免费赠送';
  if (input.priceType === 'NEGOTIABLE') return '价格面议';
  const rawPrice = (input.price ?? '').trim();
  const unit = (input.priceUnit ?? '').trim();
  if (rawPrice) {
    return `${rawPrice}${unit || '元'}`;
  }
  return input.priceType === 'RANGE' ? '预算/区间可谈' : '价格实惠可详谈';
}

function summarizeAttributes(categoryKey: string, attributes?: Record<string, unknown>): Array<{ label: string; value: string }> {
  if (!attributes || typeof attributes !== 'object') return [];
  const schema = SchemaEngine.getSchema(categoryKey);
  const labelMap = new Map(schema.map((f) => [f.key, { label: f.label, unit: f.unit || '' }]));
  const rows: Array<{ label: string; value: string }> = [];

  for (const [k, rawVal] of Object.entries(attributes)) {
    if (k === 'intent' || rawVal === undefined || rawVal === null || rawVal === '') continue;
    const meta = labelMap.get(k);
    if (!meta) continue;
    const textVal = Array.isArray(rawVal)
      ? rawVal.filter((x) => typeof x === 'string' && x.trim()).join('、')
      : String(rawVal).trim();
    if (!textVal) continue;
    const withUnit = meta.unit && !textVal.endsWith(meta.unit) ? `${textVal}${meta.unit}` : textVal;
    rows.push({ label: meta.label, value: withUnit });
  }
  return rows;
}

/** 零成本结构化智能文案生成引擎（无需付费大模型额度，离线可用，秒出 3 种转化风格） */
export function generateSmartCopyVariants(input: SmartCopyInput): SmartCopyVariant[] {
  const catId = input.categoryId || input.category || '';
  const prefix = resolveCategoryPrefix(catId);
  const meta = CATEGORY_COPY_META[prefix] ?? {
    name: '同城信息',
    supplyNoun: '清远本地优质信息',
    demandNoun: '清远同城需求',
    supplyTrust: '清远同城真实信息，欢迎站内微聊或电话详询',
    demandTrust: '清远本地真实需求，有合适资源欢迎随时联系',
  };
  const isDemand = input.intent === 'DEMAND';
  const loc = (input.location ?? '').trim() || '清远本地';
  const shortLoc = loc.replace(/^广东省/, '').replace(/^清远市/, '') || '清远本地';
  const priceText = formatPricePhrase(input);
  const attrRows = summarizeAttributes(catId || prefix, input.attributes);
  const userTitle = (input.title ?? '').trim();
  const userDraft = (input.draft ?? '').trim();

  // 从属性提取核心短语用于拼标题
  const dep = typeof input.attributes?.departure === 'string' ? input.attributes.departure.trim() : '';
  const dst = typeof input.attributes?.destination === 'string' ? input.attributes.destination.trim() : '';
  const seats = input.attributes?.seats !== undefined && input.attributes?.seats !== '' ? `${input.attributes.seats}座` : '';
  const layout = typeof input.attributes?.layout === 'string' ? input.attributes.layout.trim() : '';
  const area = input.attributes?.area !== undefined && input.attributes?.area !== '' ? `${input.attributes.area}㎡` : '';
  const condition = typeof input.attributes?.condition === 'string' ? input.attributes.condition.trim() : '';
  const rentalMode = typeof input.attributes?.rental_mode === 'string' ? input.attributes.rental_mode.trim() : '';
  const vehicleModel = typeof input.attributes?.vehicle_model === 'string' ? input.attributes.vehicle_model.trim() : '';

  let autoCore = isDemand ? meta.demandNoun : meta.supplyNoun;
  if (prefix === 'cat_7_carpool' && (dep || dst)) {
    autoCore = `${dep || shortLoc}至${dst || '周边'}顺风车${seats ? ` ${isDemand ? '寻' : '余'}${seats}` : ''}`;
  } else if ((prefix === 'cat_5_rent' || prefix === 'cat_6_sale') && (layout || area)) {
    autoCore = `${layout}${area ? ` ${area}` : ''}${prefix === 'cat_5_rent' ? (isDemand ? '求租' : '好房直租') : isDemand ? '求购' : '业主直售'}`;
  } else if (prefix === 'cat_1_idle' && condition) {
    autoCore = `${condition}${isDemand ? '闲置求购' : '个人自用闲置'}`;
  } else if (prefix === 'cat_8_rental' && (rentalMode || vehicleModel)) {
    autoCore = `${vehicleModel || '优质车源'}${isDemand ? '诚心求租' : rentalMode || '直租'}`;
  }

  const baseTitle = (userTitle || `${shortLoc} ${autoCore}`).slice(0, 30);
  const urgentTag = isDemand ? '【急寻】' : '【急推】';
  const urgentTitle = `${urgentTag}${baseTitle.replace(/^【[^】]+】/, '')}`.slice(0, 30);
  const warmTitle = `${shortLoc}邻里推荐｜${baseTitle.replace(/^【[^】]+】/, '')}`.slice(0, 30);

  const attrBlock = attrRows.length > 0 ? attrRows.map((r) => `${r.label}：${r.value}`).join('；') : '';
  const attrBulletLines = attrRows.length > 0 ? attrRows.map((r) => `· ${r.label}：${r.value}`).join('\n') : '';
  const trustLine = isDemand ? meta.demandTrust : meta.supplyTrust;

  // 风格 1：标准专业版
  const standardParts: string[] = [
    `【${isDemand ? '需求概况' : '信息亮点'}】${baseTitle}`,
    ...(attrBlock ? [`【核心参数】${attrBlock}`] : []),
    ...(userDraft ? [`【补充说明】${userDraft}`] : []),
    `【位置与费用】所在区域：${shortLoc}；参考费用：${priceText}`,
    `【诚意说明】${trustLine}，有意请直接点击下方电话或微聊联系！`,
  ];

  // 风格 2：醒目急单版
  const urgentParts: string[] = [
    `${urgentTag}${shortLoc} ${autoCore}（${priceText}）`,
    ...(attrBulletLines ? [attrBulletLines] : []),
    ...(userDraft ? [`· 详情补充：${userDraft}`] : []),
    `· 响应说明：${trustLine}`,
    `看到就是还在，有需要的朋友请抓紧来电或发站内消息，先联先得！`,
  ];

  // 风格 3：邻里亲切版
  const warmParts: string[] = [
    `清远${shortLoc}的各位老乡大家好，${isDemand ? '诚心发一条需求信息' : '真诚分享一条本地真实信息'}：${baseTitle}。`,
    ...(attrBlock ? [`具体情况大概是：${attrBlock}。`] : []),
    ...(userDraft ? [userDraft] : []),
    `费用方面：${priceText}。${trustLine}。同城邻里讲究实在放心，欢迎随时打电话或微聊详聊！`,
  ];

  return [
    { style: '标准专业版', title: baseTitle, description: standardParts.join('\n') },
    { style: '醒目急单版', title: urgentTitle, description: urgentParts.join('\n') },
    { style: '邻里亲切版', title: warmTitle, description: warmParts.join('\n\n') },
  ];
}

/** POST /api/ai/recommend — 已加鉴权，且 AI 未开通时规范返回 503 */
router.post(
  '/recommend',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        query: z.string().trim().min(1).max(200).optional(),
        prompt: z.string().trim().min(1).max(200).optional(),
      })
      .parse(req.body ?? {});
    const q = body.query || body.prompt || '';
    const result = await getAiProvider().recommend(q);
    return ok(res, result);
  }),
);

/**
 * POST /api/ai/generate-description — 智能文案生成与润色
 * 当外部 LLM 未开通时自动切换为零成本结构化同城文案引擎，秒出 3 种高转化风格文案（永不报 503）
 */
router.post(
  '/generate-description',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        title: z.string().max(100).nullish(),
        draft: z.string().trim().max(2000).nullish(),
        category: z.string().max(64).nullish(),
        categoryId: z.string().max(64).nullish(),
        intent: z.enum(['SUPPLY', 'DEMAND']).optional().default('SUPPLY'),
        price: z.string().max(40).nullish(),
        priceType: z.enum(['EXACT', 'RANGE', 'NEGOTIABLE', 'FREE']).optional(),
        priceUnit: z.string().max(20).nullish(),
        location: z.string().max(80).nullish(),
        attributes: z.record(z.unknown()).optional(),
      })
      .parse(req.body ?? {});

    const provider = getAiProvider();
    if (provider.isEnabled()) {
      const text = await provider.generateText(body.draft || body.title || '');
      const title = body.title || '';
      return ok(res, {
        title,
        description: text,
        attributes: {},
        variants: [{ style: 'AI 精修版', title, description: text }],
      });
    }

    const variants = generateSmartCopyVariants(body);
    return ok(res, {
      title: variants[0].title,
      description: variants[0].description,
      attributes: {},
      variants,
    });
  }),
);

export default router;
