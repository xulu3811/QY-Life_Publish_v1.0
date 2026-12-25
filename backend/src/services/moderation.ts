import { env } from '../config/env.js';
import { prisma } from '../lib/prisma.js';
import { emitAdminEvent } from './adminEvents.js';
import {
  dfaEngine,
  getSensitiveCategoryLabel,
  toSimplifiedChinese,
  type MatchedSensitiveWord,
} from './dfa.js';

export type ModerationStatus = 'PUBLISHED' | 'PENDING_MANUAL' | 'REJECTED';

export interface ModerationPatternHit {
  rule: string;
  category: string;
  level: number;
  detail: string;
}

export interface ModerationResult {
  pass: boolean;
  status: ModerationStatus;
  note?: string;
  matchedWords?: string[];
  categories?: string[];
  categoryLabels?: string[];
  patternHits?: ModerationPatternHit[];
  level?: number;
}

export interface ModerateOptions {
  /** 允许跳过姓名识别规则（如营业执照实名认证内部的法定联系人字段，非公开发布正文） */
  allowPersonalName?: boolean;
  /** 跳过高风险房产类目的先审后发规则（如聊天消息、昵称检测） */
  skipCategoryRiskCheck?: boolean;
}

/** 高风险行业类目（默认走先审后发人工队列） */
const HIGH_RISK_CATEGORY_PREFIXES = ['cat_5_rent', 'cat_6_sale'];

/** 英文/拼音粗口脏话（带词边界，避免误伤 USB、PDF 等正常词） */
const ASCII_PROFANITY_REGEX =
  /\b(nmsl|cnm|wcnm|tmd|mlgb|sb|fuck|fucker|motherfucker|bitch|shit|asshole|bastard|slut|whore|cunt)\b/gi;

/** 网络谣言恐慌煽动句式 */
const RUMOR_PATTERN_REGEX =
  /(?:紧急通知|内部消息|绝密通知|内部文件|速看即将删除|刚收到通知|内部人士透露).{0,24}(?:封城|戒严|军管|地震|有毒|投毒|倒闭|破产|挤兑|取不出钱|断水|断电|断网|囤粮|囤盐|暴乱|隐瞒|死亡人数|核污染)/g;

/** 冒充党政机关发布官方政策/通告句式 */
const OFFICIAL_IMPERSONATION_REGEX =
  /(?:受|经|按)(?:省委|市委|县委|镇党委|国务院|中央|公安部|财政部|民政部).{0,18}(?:委托|授权|批准|指示|文件|通知)/g;

/** 公民 18 位身份证号码（严格校验 ISO 7064:1983 MOD 11-2 校验码，避免误伤普通订单号/商品编码） */
const ID_CARD_CANDIDATE_REGEX = /(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)/g;

const ID_WEIGHTS = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
const ID_CHECK_CHARS = ['1', '0', 'X', '9', '8', '7', '6', '5', '4', '3', '2'];

function isValidChinaIdCard(id: string): boolean {
  if (id.length !== 18) return false;
  let sum = 0;
  for (let i = 0; i < 17; i++) {
    const digit = Number(id[i]);
    if (Number.isNaN(digit)) return false;
    sum += digit * ID_WEIGHTS[i];
  }
  return ID_CHECK_CHARS[sum % 11] === id[17].toUpperCase();
}

/** 合法同城服务称呼后缀（非真实全名，必须放行） */
const ALLOWED_HONORIFIC_SUFFIX_REGEX =
  /(?:师傅|师父|老师|阿姨|先生|女士|小姐|老板|经理|教练|医生|司机|店长|房东|大姐|大哥|大叔|大妈|大爷|同学|老乡|客服|本人|小姐姐|小哥哥)$/;

/** 常见非人名合规词（避免将常见业务词汇误判为姓名） */
const SAFE_NON_NAME_WORDS = new Set([
  '我们', '方式', '电话', '微信', '手机', '地址', '详谈', '看房', '咨询', '报价',
  '卖家', '买家', '商家', '客服', '房东', '车主', '本人', '联系', '师傅', '阿姨',
  '自用', '直租', '急售', '出售', '出租', '求购', '求租', '闲置', '合适', '靠谱',
  '本地', '同城', '清远', '清城', '清新', '连山', '连州', '连南', '英德', '佛冈',
  '阳山', '广州', '深圳', '佛山', '东莞', '珠海', '惠州', '韶关', '肇庆', '广东',
  '白云', '天河', '花都', '番禺', '南沙', '越秀', '海珠', '吉田', '凤城', '太保',
  '禾洞', '永和', '福堂', '上帅', '洲心', '东城', '横荷', '龙塘', '石角', '太和',
  '三坑', '山塘', '浸潭', '禾云', '顺风', '顺路', '家政', '保洁', '保姆', '月嫂',
  '维修', '水电', '管道', '开锁', '换锁', '家电', '家具', '房屋', '房子', '房源',
  '房产', '二手', '全新', '全套', '全险', '车况', '车位', '车辆', '轿车', '货车',
  '租车', '拼车', '包车', '代驾', '自驾', '婚庆', '驾校', '陪练', '培训', '辅导',
  '家教', '生鲜', '水果', '鲜果', '蔬菜', '时令', '肉禽', '红茶', '干货', '农庄',
  '美食', '休闲', '娱乐', '便民', '专业', '免费', '上门', '明码', '标价', '实惠',
  '优惠', '优质', '快速', '诚信', '诚心', '诚意', '长期', '短期', '整租', '合租',
  '精装', '毛坯', '拎包', '入住', '采光', '通风', '自提', '包邮', '安装', '清洗',
  '清洁', '修缮', '防水', '搬家', '搬运', '拉货', '正规', '正品', '正常', '安全',
  '安静', '方便', '周边', '周末', '时间', '明天', '今天', '上午', '下午', '晚上',
  '公司', '公寓', '商铺', '厂房', '仓库', '写字', '自建', '小区', '花园', '广场',
  '中心', '中介', '价格', '面议', '区间', '押金', '月租', '年租', '首付', '按揭',
  '全款', '过户', '产权', '清晰', '手续', '齐全', '空调', '冰箱', '洗衣', '热水',
  '电脑', '电视', '手机', '平板', '相机', '游戏', '耳机', '手表', '衣服', '鞋子',
  '箱包', '母婴', '童车', '钢琴', '吉他', '篮球', '羽毛', '舞蹈', '美术', '书法',
  '英语', '数学', '语文', '化学', '物理', '高薪', '高端', '高配', '高速', '高档',
  '高层', '高清', '白色', '黑色', '红色', '蓝色', '黄色', '绿色', '粉色', '紫色',
  '金毛', '泰迪', '柯基', '英短', '美短', '布偶', '蓝猫', '橘猫', '柴犬', '拉布',
  // 常见品牌/老字号/地名三字词
  '王老吉', '李锦记', '张小泉', '周大福', '周生生', '周黑鸭', '马自达', '马可波',
  '徐福记', '杨国福', '陈克明', '王致和', '吴裕泰', '张一元', '林清轩', '赵一鸣',
  '康师傅', '张亮麻', '白切鸡', '清远鸡', '走地鸡', '小三江', '连山壮', '英德红',
  '高德地', '华润万', '长安汽', '红木家', '蓝月亮', '小天鹅', '美的空', '格力空',
  '海尔冰', '林内热', '万和热', '万家乐', '方太油', '老板油', '苏泊尔', '九阳豆',
  '公牛插', '德力西', '欧普照', '雷士照', '马桶堵', '马路边', '马上有', '周杰伦',
  '高档小', '高分子', '大白菜', '小白菜', '黄金地', '金龙鱼', '白玉兰', '紫金花',
]);

/** 明确的人名语境引导词（如“姓名：XXX”“我叫XXX”“联系人：XXX”“曝光XXX骗子”） */
const EXPLICIT_NAME_CUE_REGEX =
  /(?:真实姓名|真实名字|姓名|真名|全名|大名|我叫|叫我|名叫|户主|法定代表人|法人|联系人|欠款人|失信人|老赖|被曝光人)\s*[：:是叫为]?\s*([\u4e00-\u9fa5]{2,4})/g;

/** 挂人/曝光/人肉/寻人语境下的人名匹配 */
const DOXXING_NAME_CUE_REGEX =
  /(?:曝光|挂一下|悬赏找|通缉|避雷|人肉|寻人启事|寻找失联)\s*[：:，,\s]{0,2}([赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严魏陶姜戚谢邹喻窦章苏潘葛范彭鲁韦马苗俞任袁柳鲍史唐费薛雷贺倪汤滕殷罗毕郝邬傅齐伍余顾孟尹姚邵汪祁毛禹狄臧戴宋庞熊纪舒屈项祝董梁杜阮闵贾娄郭梅林徐邱骆蔡樊胡凌霍卢莫裘缪应丁邓郁洪崔龚程陆荀甄储靳焦侯宁赖卓乔谭申桑阎廖耿寇聂冷辛曾饶关荆游][\u4e00-\u9fa5]{1,2})(?=[\s，,。！!（(]|骗|欠|借|偷|拐|住|电话|手机|微信|身份|男女|老赖|出轨|小三|滚)/g;

/** 明确单姓（排除了高/白/黄/金/石/田/方/常/安/全/正/公/水/车/房/家/时/明/万/华/夏/秋/冬/春/农/山/蓝/红/古/米/花/文/武/康/乐/皮/龙/凤/连/清/英/阳/佛/广/东/南/西/北/中/大/小/老/新/实/商/专/免/优/快/长/短/上/下/自/私/纯/精/特/好/保/代/顺/急/现/整/合/诚/本/同等高频业务前缀） */
const UNAMBIGUOUS_SURNAMES =
  '赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严魏陶姜戚谢邹喻窦章苏潘葛范彭鲁韦马苗俞任袁柳鲍史唐费薛雷贺倪汤滕殷罗毕郝邬傅齐伍余顾孟尹姚邵汪祁毛禹狄臧戴宋庞熊纪舒屈项祝董梁杜阮闵贾娄郭梅林徐邱骆蔡樊胡凌霍卢莫裘缪应丁邓郁洪崔龚程陆荀甄储靳焦侯宁赖卓乔谭申桑阎廖耿寇聂冷辛曾饶关荆游';

/** 高频中文名用字（用于独立三字真实姓名精准识别） */
const COMMON_GIVEN_NAME_CHARS =
  '伟芳娜敏静丽强磊军洋勇艳杰娟涛明超秀霞平刚桂英华玉萍红娥玲芬燕彩春菊兰凤洁梅琳素云莲真环雪荣爱妹香月莺媛瑞凡佳嘉琼勤珍贞莉娣璧璐娅琦晶妍茜秋珊莎锦倩婷姣婉娴瑾颖露瑶怡婵雁蓓仪荷丹蓉君琴蕊薇菁梦岚婕馨韵艺卿聪澜悦昭冰爽茗羽希欣滢柔凝晓欢芸菲伊舒影思建国志文德海波辉鹏飞宇浩博轩俊泽凯鑫成龙天康振阳晨辰航旭峰锋斌兵健松森庆福祥忠义仁礼智信永兴旺昌宏光亮耀哲睿铭锐豪毅恒远达顺富贵宝子梓涵皓诗语雨昊宣萱琪雅慧妮彤蕾莹雯娇茹小阿';

const STANDALONE_THREE_CHAR_NAME_REGEX = new RegExp(
  `(?:^|[\\s，,。；;：:、！？!?"'“”‘’（()）\\[\\]【】\\-|/])([${UNAMBIGUOUS_SURNAMES}][${COMMON_GIVEN_NAME_CHARS}]{2})(?=$|[\\s，,。；;：:、！？!?"'“”‘’（()）\\[\\]【】\\-|/]|转让|出租|出售|求购|求租|专业|承接|上门|直租|急售|急转|联系|电话|手机|微信|骗|欠)`,
  'g',
);

const NON_NAME_SUFFIX_WORDS = [
  '街道', '大道', '南路', '北路', '东路', '西路', '中路', '新村', '小区', '花园', '广场', '大厦',
  '农庄', '超市', '酒店', '宾馆', '饭店', '茶楼', '药房', '诊所', '医院', '小学', '中学', '大学',
  '学院', '驾校', '商行', '百货', '五金', '建材', '装饰', '物流', '快递', '科技', '电器', '家具',
  '汽修', '租车', '家政', '维修', '搬家', '培训', '生鲜', '果园', '养殖', '空调', '冰箱', '洗衣',
  '热水', '管道', '水电', '开锁', '换锁', '保洁', '保姆', '月嫂', '顺风', '拼车', '房东', '业主',
  '车主', '公司', '公寓', '商铺', '厂房', '仓库', '手机', '电话', '微信', '地址', '价格', '费用',
];

function isSafeNonPersonalName(candidate: string): boolean {
  if (!candidate) return true;
  if (ALLOWED_HONORIFIC_SUFFIX_REGEX.test(candidate)) return true;
  if (SAFE_NON_NAME_WORDS.has(candidate)) return true;
  if (candidate.length >= 2 && SAFE_NON_NAME_WORDS.has(candidate.slice(0, 2))) return true;
  if (candidate.length >= 2 && SAFE_NON_NAME_WORDS.has(candidate.slice(-2))) return true;
  for (const suffix of NON_NAME_SUFFIX_WORDS) {
    if (candidate.endsWith(suffix) || candidate.includes(suffix)) return true;
  }
  return false;
}

/** 结构化合规模式检测（身份证号、真实姓名披露/开盒、ASCII/拼音脏话、恐慌谣言句式、冒充党政官方） */
export function detectPatternViolations(
  rawText: string,
  options: ModerateOptions = {},
): ModerationPatternHit[] {
  if (!rawText) return [];
  const simplified = toSimplifiedChinese(rawText.normalize('NFKC'));
  const hits: ModerationPatternHit[] = [];
  const dedup = new Set<string>();

  const pushHit = (hit: ModerationPatternHit) => {
    const key = `${hit.category}:${hit.rule}:${hit.detail}`;
    if (!dedup.has(key)) {
      dedup.add(key);
      hits.push(hit);
    }
  };

  // 1. 公民 18 位身份证号码检测（严格校验位，防误伤）
  ID_CARD_CANDIDATE_REGEX.lastIndex = 0;
  let idMatch: RegExpExecArray | null;
  while ((idMatch = ID_CARD_CANDIDATE_REGEX.exec(simplified)) !== null) {
    const idVal = idMatch[0];
    if (isValidChinaIdCard(idVal)) {
      pushHit({
        rule: 'ID_CARD_DISCLOSURE',
        category: 'PERSONAL_NAME',
        level: 3,
        detail: `${idVal.slice(0, 6)}********${idVal.slice(-4)}`,
      });
    }
  }

  // 2. 冒充党政机关发布官方文件/通知
  OFFICIAL_IMPERSONATION_REGEX.lastIndex = 0;
  let officialMatch: RegExpExecArray | null;
  while ((officialMatch = OFFICIAL_IMPERSONATION_REGEX.exec(simplified)) !== null) {
    pushHit({
      rule: 'OFFICIAL_IMPERSONATION',
      category: 'POLITICS',
      level: 3,
      detail: officialMatch[0],
    });
  }

  // 3. 恐慌煽动类网络谣言句式
  RUMOR_PATTERN_REGEX.lastIndex = 0;
  let rumorMatch: RegExpExecArray | null;
  while ((rumorMatch = RUMOR_PATTERN_REGEX.exec(simplified)) !== null) {
    pushHit({
      rule: 'PANIC_RUMOR_PATTERN',
      category: 'RUMOR',
      level: 2,
      detail: rumorMatch[0].slice(0, 24),
    });
  }

  // 4. 英文/拼音字母脏话（词边界精准匹配）
  ASCII_PROFANITY_REGEX.lastIndex = 0;
  let profanityMatch: RegExpExecArray | null;
  while ((profanityMatch = ASCII_PROFANITY_REGEX.exec(simplified)) !== null) {
    pushHit({
      rule: 'ASCII_PROFANITY',
      category: 'PROFANITY',
      level: 2,
      detail: profanityMatch[0].toLowerCase(),
    });
  }

  // 5. 个人真实姓名与开盒曝光检测
  if (!options.allowPersonalName) {
    EXPLICIT_NAME_CUE_REGEX.lastIndex = 0;
    let cueMatch: RegExpExecArray | null;
    while ((cueMatch = EXPLICIT_NAME_CUE_REGEX.exec(simplified)) !== null) {
      const candidate = cueMatch[1];
      if (!isSafeNonPersonalName(candidate)) {
        pushHit({
          rule: 'EXPLICIT_PERSONAL_NAME',
          category: 'PERSONAL_NAME',
          level: 2,
          detail: candidate,
        });
      }
    }

    DOXXING_NAME_CUE_REGEX.lastIndex = 0;
    let doxMatch: RegExpExecArray | null;
    while ((doxMatch = DOXXING_NAME_CUE_REGEX.exec(simplified)) !== null) {
      const candidate = doxMatch[1];
      if (!isSafeNonPersonalName(candidate)) {
        pushHit({
          rule: 'DOXXING_PERSONAL_NAME',
          category: 'PERSONAL_NAME',
          level: 3,
          detail: candidate,
        });
      }
    }

    STANDALONE_THREE_CHAR_NAME_REGEX.lastIndex = 0;
    let nameMatch: RegExpExecArray | null;
    while ((nameMatch = STANDALONE_THREE_CHAR_NAME_REGEX.exec(simplified)) !== null) {
      const candidate = nameMatch[1];
      if (!isSafeNonPersonalName(candidate)) {
        pushHit({
          rule: 'STANDALONE_PERSONAL_NAME',
          category: 'PERSONAL_NAME',
          level: 2,
          detail: candidate,
        });
      }
    }
  }

  return hits;
}

/** 递归提取结构化表单字段（如 attributes JSONB、标签数组等）中的全部可读文本 */
export function extractTextValues(input: unknown, depth = 0): string[] {
  if (depth > 5 || input === null || input === undefined) return [];
  if (typeof input === 'string') {
    const trimmed = input.trim();
    return trimmed ? [trimmed] : [];
  }
  if (Array.isArray(input)) {
    const out: string[] = [];
    for (const item of input) {
      out.push(...extractTextValues(item, depth + 1));
    }
    return out;
  }
  if (typeof input === 'object') {
    const out: string[] = [];
    for (const val of Object.values(input as Record<string, unknown>)) {
      out.push(...extractTextValues(val, depth + 1));
    }
    return out;
  }
  return [];
}

function buildViolationNote(level: number, categoryLabels: string[], matchedTokens: string[]): string {
  const catText = categoryLabels.length > 0 ? `【${categoryLabels.join('、')}】` : '';
  if (level >= 3) {
    return `内容涉及${catText}高危违法违规信息，严禁发布`;
  }
  if (level >= 2) {
    const hasPersonalNameOnly = categoryLabels.length === 1 && categoryLabels[0] === '姓名与隐私';
    if (hasPersonalNameOnly) {
      return `内容涉及【姓名与隐私】保护限制，请勿包含个人真实姓名或证件信息（建议改用“王师傅/李女士”等称呼）`;
    }
    return `内容涉及${catText}违法违规敏感词，严禁发布`;
  }
  return `命中人工复审关键词（${matchedTokens.slice(0, 5).join('、')}），已转入人工审核`;
}

/**
 * 商业级 L1 归一化 DFA 敏感词 + 结构化合规规则引擎 + 风险类目分级策略
 * 注意：按产品配置，AI 审核默认关闭（AI_MODERATION_ENABLED=false），全链路纯本地毫秒级零外网依赖
 */
export function moderateContent(
  title: string,
  description: string,
  categoryId?: string,
  options: ModerateOptions = {},
): ModerationResult {
  if (!env.contentModerationEnabled) {
    return {
      pass: true,
      status: 'PUBLISHED',
      matchedWords: [],
      categories: [],
      categoryLabels: [],
      patternHits: [],
      level: 0,
    };
  }

  const combined = `${title || ''} ${description || ''}`.trim();
  const dfa = dfaEngine.match(combined);
  const patternHits = detectPatternViolations(combined, options);

  // 合并 DFA 词库命中与结构化模式命中
  const dfaWords: MatchedSensitiveWord[] = options.allowPersonalName
    ? dfa.words.filter((w) => w.category !== 'PERSONAL_NAME' || w.level >= 3)
    : dfa.words;

  const categorySet = new Set<string>();
  const matchedTokens: string[] = [];
  let maxLevel = 0;

  for (const w of dfaWords) {
    categorySet.add(w.category);
    matchedTokens.push(w.word);
    if (w.level > maxLevel) maxLevel = w.level;
  }
  for (const p of patternHits) {
    categorySet.add(p.category);
    matchedTokens.push(`${p.rule}:${p.detail}`);
    if (p.level > maxLevel) maxLevel = p.level;
  }

  const categories = Array.from(categorySet);
  const categoryLabels = categories.map((c) => getSensitiveCategoryLabel(c));

  if (matchedTokens.length > 0) {
    if (maxLevel >= 2) {
      return {
        pass: false,
        status: 'REJECTED',
        note: buildViolationNote(maxLevel, categoryLabels, matchedTokens),
        matchedWords: matchedTokens,
        categories,
        categoryLabels,
        patternHits,
        level: maxLevel,
      };
    }
    return {
      pass: true,
      status: 'PENDING_MANUAL',
      note: buildViolationNote(1, categoryLabels, matchedTokens),
      matchedWords: matchedTokens,
      categories,
      categoryLabels,
      patternHits,
      level: 1,
    };
  }

  if (
    !options.skipCategoryRiskCheck &&
    categoryId &&
    HIGH_RISK_CATEGORY_PREFIXES.some((prefix) => categoryId.startsWith(prefix))
  ) {
    return {
      pass: true,
      status: 'PENDING_MANUAL',
      note: '该高敏类目信息需经人工审核后展示',
      matchedWords: [],
      categories: [],
      categoryLabels: [],
      patternHits: [],
      level: 1,
    };
  }

  return {
    pass: true,
    status: 'PUBLISHED',
    matchedWords: [],
    categories: [],
    categoryLabels: [],
    patternHits: [],
    level: 0,
  };
}

/** 对多字段结构化发布内容（标题、正文、地址、话题、微信号、动态属性 JSONB）执行全量联合审核 */
export function moderateStructuredPost(params: {
  title?: string | null;
  description?: string | null;
  streetAddress?: string | null;
  topic?: string | null;
  contactWechat?: string | null;
  attributes?: unknown;
  categoryId?: string;
}): ModerationResult {
  const extraParts: string[] = [];
  if (params.streetAddress?.trim()) extraParts.push(params.streetAddress.trim());
  if (params.topic?.trim()) extraParts.push(params.topic.trim());
  if (params.contactWechat?.trim()) extraParts.push(params.contactWechat.trim());
  extraParts.push(...extractTextValues(params.attributes));

  const mergedDesc = [params.description ?? '', ...extraParts].filter(Boolean).join('\n');
  return moderateContent(params.title ?? '', mergedDesc, params.categoryId);
}

/** 统一写入违规审核日志，并在触发 Level 3 高危红线（涉政/涉恐/暴力/色情/赌博/身份证泄密等）时向管理端推送实时告警 */
export async function recordModerationHit(params: {
  userId?: string | null;
  action: string;
  content: string;
  result: ModerationResult;
  targetId?: string;
}): Promise<void> {
  const { userId, action, content, result, targetId } = params;
  const matched = result.matchedWords ?? [];
  if (matched.length === 0) return;

  const level = result.level ?? 1;
  const cats = result.categoryLabels?.length ? `[${result.categoryLabels.join('/')}] ` : '';
  const matchedSummary = `${cats}${matched.join(',')}`.slice(0, 480);

  if (userId && process.env.NODE_ENV !== 'test') {
    await prisma.moderationLog
      .create({
        data: {
          userId,
          action,
          content: content.slice(0, 500),
          matchedWords: matchedSummary,
          level,
          result: result.status,
        },
      })
      .catch(() => {});
  }

  if (level >= 3) {
    emitAdminEvent({
      type: 'MODERATION_ALERT',
      channel: 'AUDIT_PENDING',
      severity: 'CRITICAL',
      title: `拦截高危违法违规内容（${result.categoryLabels?.join('、') || '高危敏感词'}）`,
      body: `场景 ${action} 触发 L3 红线拦截：${matched.slice(0, 4).join('、')}`,
      route: 'governance/words',
      targetId,
      payload: {
        action,
        userId: userId ?? null,
        level,
        categories: result.categories ?? [],
        categoryLabels: result.categoryLabels ?? [],
        matchedWords: matched.slice(0, 8),
      },
    });
  }
}

/** 预留 AI 审核扩展钩子：当前 AI_MODERATION_ENABLED=false 时零网络开销直接返回 */
export async function triggerAiReviewIfEnabled(_postId: string): Promise<void> {
  if (!env.aiModerationEnabled) {
    return;
  }
}
