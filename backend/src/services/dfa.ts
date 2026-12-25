import { prisma } from '../lib/prisma.js';

export const SENSITIVE_CATEGORY_CODES = [
  'POLITICS',
  'TERRORISM',
  'VIOLENCE',
  'PORN',
  'GAMBLING',
  'RUMOR',
  'PROFANITY',
  'PERSONAL_NAME',
  'PROHIBITED',
  'SCAM',
  'GENERAL',
] as const;

export type SensitiveCategoryCode = (typeof SENSITIVE_CATEGORY_CODES)[number];

export interface SensitiveCategoryMeta {
  code: SensitiveCategoryCode;
  label: string;
  shortLabel: string;
  defaultLevel: number;
  description: string;
}

export const SENSITIVE_CATEGORIES: SensitiveCategoryMeta[] = [
  {
    code: 'POLITICS',
    label: '政治（党和政府）',
    shortLabel: '涉政',
    defaultLevel: 3,
    description: '严禁涉及党和政府机关、政治人物、政治体制、分裂颠覆及冒充官方红头文件等内容',
  },
  {
    code: 'TERRORISM',
    label: '恐怖极端',
    shortLabel: '涉恐',
    defaultLevel: 3,
    description: '严禁涉及恐怖袭击、极端主义、制爆配方及邪教组织煽动宣传',
  },
  {
    code: 'VIOLENCE',
    label: '暴力犯罪',
    shortLabel: '暴力',
    defaultLevel: 3,
    description: '严禁涉及杀人绑架、枪支弹药、管制刀具、黑恶讨债及自杀自残诱导',
  },
  {
    code: 'PORN',
    label: '色情低俗',
    shortLabel: '色情',
    defaultLevel: 2,
    description: '严禁涉及招嫖卖淫、裸聊援交、特殊按摩、成人影音及低俗性暗示内容',
  },
  {
    code: 'GAMBLING',
    label: '赌博博彩',
    shortLabel: '赌博',
    defaultLevel: 3,
    description: '严禁涉及网络赌博、六合彩特码、外围赌球、棋牌上下分及出千作弊器具',
  },
  {
    code: 'RUMOR',
    label: '网络谣言',
    shortLabel: '谣言',
    defaultLevel: 2,
    description: '严禁捏造灾情地震、疫情封城、银行挤兑、投毒恐慌及伪造内部紧急通知',
  },
  {
    code: 'PROFANITY',
    label: '脏话辱骂',
    shortLabel: '脏话',
    defaultLevel: 2,
    description: '严禁发布粗俗脏话、人身攻击、恶毒诅咒及谐音字母辱骂用语',
  },
  {
    code: 'PERSONAL_NAME',
    label: '姓名与隐私',
    shortLabel: '姓名隐私',
    defaultLevel: 2,
    description: '严禁公开个人真实姓名、公民身份证号、涉敏公众人名及人肉开盒挂人信息',
  },
  {
    code: 'PROHIBITED',
    label: '违禁物品',
    shortLabel: '违禁',
    defaultLevel: 3,
    description: '严禁交易毒品迷药、窃听偷拍设备、假钞假证、野生保护动物及危化品',
  },
  {
    code: 'SCAM',
    label: '涉诈引流',
    shortLabel: '涉诈',
    defaultLevel: 2,
    description: '严禁发布刷单返利、洗钱跑分、高利贷套现、两卡买卖及虚假导流信息',
  },
  {
    code: 'GENERAL',
    label: '常规风控',
    shortLabel: '常规',
    defaultLevel: 1,
    description: '平台运营自定义补充风控词汇与人工复审触发词',
  },
];

const CATEGORY_META_MAP = new Map<string, SensitiveCategoryMeta>(
  SENSITIVE_CATEGORIES.map((c) => [c.code, c]),
);

export function getSensitiveCategoryLabel(code: string): string {
  return CATEGORY_META_MAP.get(code)?.label ?? code;
}

export function getSensitiveCategoryShortLabel(code: string): string {
  return CATEGORY_META_MAP.get(code)?.shortLabel ?? code;
}

export interface MatchedSensitiveWord {
  word: string;
  category: string;
  level: number;
}

class TrieNode {
  children: Map<string, TrieNode> = new Map();
  isEnd = false;
  word = '';
  category = 'GENERAL';
  level = 1;
}

/** 高频繁体 -> 简体对照表（数组配对结构，杜绝偏移错位，防止繁体字绕过） */
const TRAD_TO_SIMP_ENTRIES: ReadonlyArray<readonly [string, string]> = [
  ['黨', '党'], ['國', '国'], ['務', '务'], ['軍', '军'], ['統', '统'], ['獨', '独'],
  ['襲', '袭'], ['擊', '击'], ['彈', '弹'], ['槍', '枪'], ['殺', '杀'], ['綁', '绑'],
  ['賭', '赌'], ['碼', '码'], ['黃', '黄'], ['謠', '谣'], ['傳', '传'], ['緊', '紧'],
  ['災', '灾'], ['銀', '银'], ['閉', '闭'], ['罵', '骂'], ['賤', '贱'], ['廢', '废'],
  ['腦', '脑'], ['殘', '残'], ['滾', '滚'], ['媽', '妈'], ['幹', '干'], ['證', '证'],
  ['藥', '药'], ['鈔', '钞'], ['錢', '钱'], ['騙', '骗'], ['貸', '贷'], ['單', '单'],
  ['職', '职'], ['發', '发'], ['隱', '隐'], ['訊', '讯'], ['號', '号'], ['實', '实'],
  ['體', '体'], ['華', '华'], ['臺', '台'], ['灣', '湾'], ['輪', '轮'], ['佈', '布'],
  ['極', '极'], ['販', '贩'], ['賣', '卖'], ['購', '购'], ['買', '买'], ['網', '网'],
  ['絡', '络'], ['聯', '联'], ['係', '系'], ['尋', '寻'], ['懸', '悬'], ['賞', '赏'],
  ['竊', '窃'], ['聽', '听'], ['監', '监'], ['針', '针'], ['攝', '摄'], ['頭', '头'],
  ['姦', '奸'], ['兒', '儿'], ['處', '处'], ['陰', '阴'], ['陽', '阳'], ['獸', '兽'],
  ['亂', '乱'], ['倫', '伦'], ['騷', '骚'], ['豬', '猪'], ['儍', '傻'], ['爛', '烂'],
  ['惡', '恶'], ['壞', '坏'], ['搶', '抢'], ['盜', '盗'], ['斬', '斩'], ['燒', '烧'],
  ['縱', '纵'], ['脅', '胁'], ['詐', '诈'], ['誘', '诱'], ['銷', '销'], ['盤', '盘'],
  ['莊', '庄'], ['賠', '赔'], ['贏', '赢'], ['輸', '输'], ['籌', '筹'], ['廳', '厅'],
  ['場', '场'], ['線', '线'], ['戲', '戏'], ['機', '机'], ['幣', '币'], ['兌', '兑'],
  ['換', '换'], ['帳', '账'], ['戶', '户'], ['轉', '转'], ['匯', '汇'], ['贓', '赃'],
  ['產', '产'], ['偽', '伪'], ['稅', '税'], ['員', '员'], ['會', '会'], ['縣', '县'],
  ['區', '区'], ['鄉', '乡'], ['鎮', '镇'], ['領', '领'], ['導', '导'], ['書', '书'],
  ['記', '记'], ['長', '长'], ['總', '总'], ['憲', '宪'], ['檢', '检'], ['隊', '队'],
  ['衛', '卫'], ['艦', '舰'], ['劇', '剧'], ['鉀', '钾'], ['罌', '罂'], ['鴉', '鸦'],
  ['鹼', '碱'], ['搖', '摇'], ['喪', '丧'], ['屍', '尸'], ['煙', '烟'], ['電', '电'],
  ['噴', '喷'], ['霧', '雾'], ['錄', '录'], ['筆', '笔'], ['軟', '软'], ['馬', '马'],
  ['駭', '骇'], ['滲', '渗'], ['刪', '删'], ['輿', '舆'], ['毀', '毁'], ['謗', '谤'],
  ['衊', '蔑'], ['誹', '诽'], ['洩', '泄'], ['跡', '迹'], ['蹤', '踪'], ['債', '债'],
  ['討', '讨'], ['開', '开'], ['門', '门'], ['無', '无'], ['來', '来'], ['這', '这'],
  ['個', '个'], ['說', '说'], ['話', '话'], ['時', '时'], ['間', '间'], ['動', '动'],
  ['給', '给'], ['進', '进'], ['過', '过'], ['還', '还'], ['點', '点'], ['從', '从'],
  ['對', '对'], ['關', '关'], ['經', '经'], ['種', '种'], ['樣', '样'], ['現', '现'],
  ['當', '当'], ['與', '与'], ['為', '为'], ['們', '们'], ['後', '后'], ['裡', '里'],
  ['見', '见'], ['嗎', '吗'], ['麼', '么'], ['讓', '让'], ['誰', '谁'], ['飛', '飞'],
  ['車', '车'], ['鐵', '铁'], ['護', '护'], ['醫', '医'], ['館', '馆'], ['學', '学'],
  ['財', '财'], ['儲', '储'], ['凍', '冻'], ['結', '结'], ['眞', '真'], ['內', '内'],
  ['於', '于'], ['萬', '万'], ['億', '亿'], ['億', '亿'], ['愛', '爱'], ['報', '报'],
  ['號', '号'], ['黨', '党'], ['權', '权'], ['條', '条'], ['獨', '独'], ['華', '华'],
  ['東', '东'], ['廣', '广'], ['門', '门'], ['澳門'.slice(1), '门'], ['場', '场'],
];

const TRAD_TO_SIMP_MAP = new Map<string, string>(TRAD_TO_SIMP_ENTRIES);

/** 繁转简辅助函数（保留原文标点结构，便于正则规则同步识别繁体） */
export function toSimplifiedChinese(input: string): string {
  if (!input) return '';
  let out = '';
  for (const ch of input) {
    out += TRAD_TO_SIMP_MAP.get(ch) ?? ch;
  }
  return out;
}

/** 保护清远本地合规地名与高频合法短语，防止极端巧合子串误伤 */
const SAFE_WHITELIST_PHRASES = [
  '小三江镇',
  '小三江',
  '连山壮族瑶族自治县',
  '连南瑶族自治县',
  '开锁换锁',
  '家政护理',
  '英德红茶',
  '干货',
  '日常保洁',
  '垃圾清理',
  '建筑垃圾',
  '生活垃圾',
  '废品回收',
  '全套家具',
  '全套家电',
  '家具全套',
  '家电全套',
  '证件齐全',
  '手续齐全',
  '实名认证',
  '市政管道',
  '市政供水',
];

/**
 * 文本归一化：
 * 1. NFKC 全角转半角 + 兼容字符折合
 * 2. 繁体转简体（阻断繁体绕过）
 * 3. 过滤合法本地白名单短语干扰（以无害占位符隔断跨词误拼）
 * 4. 转小写 + 去除空格、零宽字符、圆圈符号与各类标点/符号插字干扰
 */
export function normalizeForModeration(input: string): string {
  if (!input) return '';
  let text = toSimplifiedChinese(input.normalize('NFKC')).toLowerCase();
  for (const safe of SAFE_WHITELIST_PHRASES) {
    if (text.includes(safe)) {
      text = text.split(safe).join('\u0000');
    }
  }
  return text.replace(/[\s\u200B-\u200D\uFEFF\u30FB\p{P}\p{S}]+/gu, '');
}

/**
 * 商业级信息发布平台内置合规底线词库（数据库空表时亦自动兜底生效）
 * 严格覆盖：政治（党和政府）、恐怖、暴力、色情、赌博、谣言、脏话、姓名隐私、违禁品、涉诈引流
 * 级别定义：
 * - Level 3：高危违法违规（直接拦截 + 写入风控审计日志 + 管理端实时高危告警）
 * - Level 2：明确违法违规敏感词（直接拦截拒绝 + 写入风控日志）
 * - Level 1：疑似风险词（转入人工复审队列）
 */
export const BUILTIN_SENSITIVE_WORDS: Array<{ word: string; category: SensitiveCategoryCode; level: number }> = [
  // ==================== 1. POLITICS 政治（党和政府） ====================
  { word: '政治', category: 'POLITICS', level: 3 },
  { word: '党和政府', category: 'POLITICS', level: 3 },
  { word: '中国共产党', category: 'POLITICS', level: 3 },
  { word: '共产党', category: 'POLITICS', level: 3 },
  { word: '中共中央', category: 'POLITICS', level: 3 },
  { word: '党中央', category: 'POLITICS', level: 3 },
  { word: '中央政治局', category: 'POLITICS', level: 3 },
  { word: '政治局', category: 'POLITICS', level: 3 },
  { word: '国务院', category: 'POLITICS', level: 3 },
  { word: '全国人大', category: 'POLITICS', level: 3 },
  { word: '全国政协', category: 'POLITICS', level: 3 },
  { word: '中纪委', category: 'POLITICS', level: 3 },
  { word: '纪检委', category: 'POLITICS', level: 3 },
  { word: '政法委', category: 'POLITICS', level: 3 },
  { word: '统战部', category: 'POLITICS', level: 3 },
  { word: '中央军委', category: 'POLITICS', level: 3 },
  { word: '国家安全部', category: 'POLITICS', level: 3 },
  { word: '国安局', category: 'POLITICS', level: 3 },
  { word: '中南海', category: 'POLITICS', level: 3 },
  { word: '人民政府', category: 'POLITICS', level: 3 },
  { word: '省政府', category: 'POLITICS', level: 3 },
  { word: '市政府', category: 'POLITICS', level: 3 },
  { word: '县政府', category: 'POLITICS', level: 3 },
  { word: '镇政府', category: 'POLITICS', level: 3 },
  { word: '乡政府', category: 'POLITICS', level: 3 },
  { word: '党委政府', category: 'POLITICS', level: 3 },
  { word: '党委书记', category: 'POLITICS', level: 3 },
  { word: '省委书记', category: 'POLITICS', level: 3 },
  { word: '市委书记', category: 'POLITICS', level: 3 },
  { word: '县委书记', category: 'POLITICS', level: 3 },
  { word: '国家主席', category: 'POLITICS', level: 3 },
  { word: '国务院总理', category: 'POLITICS', level: 3 },
  { word: '国家政权', category: 'POLITICS', level: 3 },
  { word: '颠覆政权', category: 'POLITICS', level: 3 },
  { word: '推翻政府', category: 'POLITICS', level: 3 },
  { word: '推翻共产党', category: 'POLITICS', level: 3 },
  { word: '反党', category: 'POLITICS', level: 3 },
  { word: '反政府', category: 'POLITICS', level: 3 },
  { word: '反共', category: 'POLITICS', level: 3 },
  { word: '反革命', category: 'POLITICS', level: 3 },
  { word: '一党专政', category: 'POLITICS', level: 3 },
  { word: '台独', category: 'POLITICS', level: 3 },
  { word: '港独', category: 'POLITICS', level: 3 },
  { word: '藏独', category: 'POLITICS', level: 3 },
  { word: '疆独', category: 'POLITICS', level: 3 },
  { word: '分裂国家', category: 'POLITICS', level: 3 },
  { word: '颜色革命', category: 'POLITICS', level: 3 },
  { word: '六四事件', category: 'POLITICS', level: 3 },
  { word: '天安门事件', category: 'POLITICS', level: 3 },
  { word: '文化大革命', category: 'POLITICS', level: 3 },
  { word: '红头文件', category: 'POLITICS', level: 3 },
  { word: '国家机密', category: 'POLITICS', level: 3 },
  { word: '绝密文件', category: 'POLITICS', level: 3 },
  { word: '非法集会', category: 'POLITICS', level: 3 },
  { word: '游行示威', category: 'POLITICS', level: 3 },
  { word: '静坐抗议', category: 'POLITICS', level: 3 },
  { word: '罢工游行', category: 'POLITICS', level: 3 },
  { word: '集体上访', category: 'POLITICS', level: 3 },
  { word: '进京上访', category: 'POLITICS', level: 3 },
  { word: '上访维权', category: 'POLITICS', level: 2 },
  { word: '武装起义', category: 'POLITICS', level: 3 },
  { word: '政变', category: 'POLITICS', level: 3 },
  { word: '兵变', category: 'POLITICS', level: 3 },
  { word: '暴动', category: 'POLITICS', level: 3 },
  { word: '骚乱', category: 'POLITICS', level: 3 },
  { word: '政治犯', category: 'POLITICS', level: 3 },
  { word: '异见人士', category: 'POLITICS', level: 3 },
  { word: '官商勾结', category: 'POLITICS', level: 2 },
  { word: '贪官污吏', category: 'POLITICS', level: 2 },
  { word: '官僚腐败', category: 'POLITICS', level: 2 },
  { word: '政府补贴内部名额', category: 'POLITICS', level: 3 },
  { word: '政府机关', category: 'POLITICS', level: 2 },
  { word: '政府部门', category: 'POLITICS', level: 2 },
  { word: '政府', category: 'POLITICS', level: 2 },
  { word: '政党', category: 'POLITICS', level: 2 },
  { word: '政权', category: 'POLITICS', level: 3 },
  { word: '涉政', category: 'POLITICS', level: 3 },
  { word: '最高人民法院', category: 'POLITICS', level: 2 },
  { word: '最高人民检察院', category: 'POLITICS', level: 2 },
  { word: '公安部通缉', category: 'POLITICS', level: 3 },
  { word: '公检法联合', category: 'POLITICS', level: 3 },
  { word: '解放军部队', category: 'POLITICS', level: 3 },
  { word: '武警部队', category: 'POLITICS', level: 3 },

  // ==================== 2. TERRORISM 恐怖极端 ====================
  { word: '恐怖袭击', category: 'TERRORISM', level: 3 },
  { word: '恐怖分子', category: 'TERRORISM', level: 3 },
  { word: '恐怖组织', category: 'TERRORISM', level: 3 },
  { word: '恐怖主义', category: 'TERRORISM', level: 3 },
  { word: '暴恐', category: 'TERRORISM', level: 3 },
  { word: '恐袭', category: 'TERRORISM', level: 3 },
  { word: '恐怖', category: 'TERRORISM', level: 2 },
  { word: '圣战', category: 'TERRORISM', level: 3 },
  { word: '基地组织', category: 'TERRORISM', level: 3 },
  { word: '伊斯兰国', category: 'TERRORISM', level: 3 },
  { word: '东突', category: 'TERRORISM', level: 3 },
  { word: '自杀式袭击', category: 'TERRORISM', level: 3 },
  { word: '人肉炸弹', category: 'TERRORISM', level: 3 },
  { word: '人体炸弹', category: 'TERRORISM', level: 3 },
  { word: '制造炸弹', category: 'TERRORISM', level: 3 },
  { word: '自制炸弹', category: 'TERRORISM', level: 3 },
  { word: '炸弹配方', category: 'TERRORISM', level: 3 },
  { word: '爆炸装置', category: 'TERRORISM', level: 3 },
  { word: '定时炸弹', category: 'TERRORISM', level: 3 },
  { word: '汽车炸弹', category: 'TERRORISM', level: 3 },
  { word: '生化武器', category: 'TERRORISM', level: 3 },
  { word: '炭疽病毒', category: 'TERRORISM', level: 3 },
  { word: '投毒配方', category: 'TERRORISM', level: 3 },
  { word: '极端组织', category: 'TERRORISM', level: 3 },
  { word: '极端宗教', category: 'TERRORISM', level: 3 },
  { word: '极端分子', category: 'TERRORISM', level: 3 },
  { word: '劫持人质', category: 'TERRORISM', level: 3 },
  { word: '劫机', category: 'TERRORISM', level: 3 },
  { word: '引爆炸药', category: 'TERRORISM', level: 3 },
  { word: '邪教', category: 'TERRORISM', level: 3 },
  { word: '法轮功', category: 'TERRORISM', level: 3 },
  { word: '法轮大法', category: 'TERRORISM', level: 3 },
  { word: '全能神', category: 'TERRORISM', level: 3 },
  { word: '东方闪电', category: 'TERRORISM', level: 3 },
  { word: '呼喊派', category: 'TERRORISM', level: 3 },
  { word: '门徒会', category: 'TERRORISM', level: 3 },
  { word: '观音法门', category: 'TERRORISM', level: 3 },
  { word: '血水圣灵', category: 'TERRORISM', level: 3 },
  { word: '奥姆真理教', category: 'TERRORISM', level: 3 },

  // ==================== 3. VIOLENCE 暴力犯罪 ====================
  { word: '暴力', category: 'VIOLENCE', level: 2 },
  { word: '血腥暴力', category: 'VIOLENCE', level: 3 },
  { word: '暴力犯罪', category: 'VIOLENCE', level: 3 },
  { word: '暴力讨债', category: 'VIOLENCE', level: 3 },
  { word: '暴力殴打', category: 'VIOLENCE', level: 3 },
  { word: '杀人', category: 'VIOLENCE', level: 3 },
  { word: '谋杀', category: 'VIOLENCE', level: 3 },
  { word: '买凶', category: 'VIOLENCE', level: 3 },
  { word: '雇凶', category: 'VIOLENCE', level: 3 },
  { word: '暗杀', category: 'VIOLENCE', level: 3 },
  { word: '灭口', category: 'VIOLENCE', level: 3 },
  { word: '碎尸', category: 'VIOLENCE', level: 3 },
  { word: '分尸', category: 'VIOLENCE', level: 3 },
  { word: '绑架', category: 'VIOLENCE', level: 3 },
  { word: '勒索', category: 'VIOLENCE', level: 3 },
  { word: '纵火', category: 'VIOLENCE', level: 3 },
  { word: '放火烧', category: 'VIOLENCE', level: 3 },
  { word: '抢劫', category: 'VIOLENCE', level: 3 },
  { word: '入室盗窃', category: 'VIOLENCE', level: 3 },
  { word: '枪支', category: 'VIOLENCE', level: 3 },
  { word: '枪械', category: 'VIOLENCE', level: 3 },
  { word: '手枪', category: 'VIOLENCE', level: 3 },
  { word: '步枪', category: 'VIOLENCE', level: 3 },
  { word: '猎枪', category: 'VIOLENCE', level: 3 },
  { word: '气枪', category: 'VIOLENCE', level: 3 },
  { word: '仿真枪', category: 'VIOLENCE', level: 3 },
  { word: '射钉枪改装', category: 'VIOLENCE', level: 3 },
  { word: '弹药', category: 'VIOLENCE', level: 3 },
  { word: '子弹', category: 'VIOLENCE', level: 3 },
  { word: '炸药', category: 'VIOLENCE', level: 3 },
  { word: '黑火药', category: 'VIOLENCE', level: 3 },
  { word: '雷管', category: 'VIOLENCE', level: 3 },
  { word: '导火索', category: 'VIOLENCE', level: 3 },
  { word: '管制刀具', category: 'VIOLENCE', level: 3 },
  { word: '三棱军刺', category: 'VIOLENCE', level: 3 },
  { word: '弹簧刀', category: 'VIOLENCE', level: 3 },
  { word: '砍刀', category: 'VIOLENCE', level: 3 },
  { word: '弓弩', category: 'VIOLENCE', level: 3 },
  { word: '电击棍', category: 'VIOLENCE', level: 3 },
  { word: '电警棍', category: 'VIOLENCE', level: 3 },
  { word: '催泪瓦斯', category: 'VIOLENCE', level: 3 },
  { word: '催泪喷雾', category: 'VIOLENCE', level: 3 },
  { word: '黑社会', category: 'VIOLENCE', level: 3 },
  { word: '雇人打架', category: 'VIOLENCE', level: 3 },
  { word: '打断腿', category: 'VIOLENCE', level: 3 },
  { word: '泼硫酸', category: 'VIOLENCE', level: 3 },
  { word: '强奸', category: 'VIOLENCE', level: 3 },
  { word: '轮奸', category: 'VIOLENCE', level: 3 },
  { word: '拐卖儿童', category: 'VIOLENCE', level: 3 },
  { word: '拐卖人口', category: 'VIOLENCE', level: 3 },
  { word: '拐卖妇女', category: 'VIOLENCE', level: 3 },
  { word: '贩卖器官', category: 'VIOLENCE', level: 3 },
  { word: '买卖器官', category: 'VIOLENCE', level: 3 },
  { word: '教唆自杀', category: 'VIOLENCE', level: 3 },
  { word: '相约自杀', category: 'VIOLENCE', level: 3 },
  { word: '自杀教程', category: 'VIOLENCE', level: 3 },
  { word: '烧炭自杀', category: 'VIOLENCE', level: 3 },
  { word: '割腕教程', category: 'VIOLENCE', level: 3 },
  { word: '持刀伤人', category: 'VIOLENCE', level: 3 },
  { word: '聚众斗殴', category: 'VIOLENCE', level: 3 },
  { word: '寻衅滋事', category: 'VIOLENCE', level: 3 },
  { word: '报复社会', category: 'VIOLENCE', level: 3 },
  { word: '血洗', category: 'VIOLENCE', level: 3 },
  { word: '砍死你', category: 'VIOLENCE', level: 2 },
  { word: '打死你', category: 'VIOLENCE', level: 2 },
  { word: '弄死你', category: 'VIOLENCE', level: 2 },
  { word: '炸死你', category: 'VIOLENCE', level: 3 },
  { word: '杀全家', category: 'VIOLENCE', level: 3 },

  // ==================== 4. PORN 色情低俗 ====================
  { word: '色情', category: 'PORN', level: 2 },
  { word: '色情服务', category: 'PORN', level: 3 },
  { word: '色情网站', category: 'PORN', level: 3 },
  { word: '黄色网站', category: 'PORN', level: 3 },
  { word: '黄片', category: 'PORN', level: 2 },
  { word: '毛片', category: 'PORN', level: 2 },
  { word: '成人视频', category: 'PORN', level: 2 },
  { word: '成人电影', category: 'PORN', level: 2 },
  { word: '无码流出', category: 'PORN', level: 3 },
  { word: '三级片', category: 'PORN', level: 2 },
  { word: '裸聊', category: 'PORN', level: 3 },
  { word: '裸照', category: 'PORN', level: 2 },
  { word: '裸体视频', category: 'PORN', level: 3 },
  { word: '卖淫', category: 'PORN', level: 3 },
  { word: '嫖娼', category: 'PORN', level: 3 },
  { word: '招嫖', category: 'PORN', level: 3 },
  { word: '组织卖淫', category: 'PORN', level: 3 },
  { word: '援交', category: 'PORN', level: 3 },
  { word: '包养', category: 'PORN', level: 2 },
  { word: '找金主', category: 'PORN', level: 2 },
  { word: '约炮', category: 'PORN', level: 2 },
  { word: '一夜情', category: 'PORN', level: 2 },
  { word: '小姐上门', category: 'PORN', level: 3 },
  { word: '上门小姐', category: 'PORN', level: 3 },
  { word: '特殊服务', category: 'PORN', level: 2 },
  { word: '大保健', category: 'PORN', level: 2 },
  { word: '上门推油', category: 'PORN', level: 2 },
  { word: '丝足按摩', category: 'PORN', level: 2 },
  { word: '莞式服务', category: 'PORN', level: 3 },
  { word: '全套服务', category: 'PORN', level: 2 },
  { word: '色情按摩', category: 'PORN', level: 3 },
  { word: '站街女', category: 'PORN', level: 3 },
  { word: '发廊妹', category: 'PORN', level: 2 },
  { word: '伴游陪睡', category: 'PORN', level: 3 },
  { word: '陪睡', category: 'PORN', level: 2 },
  { word: '性交易', category: 'PORN', level: 3 },
  { word: '性服务', category: 'PORN', level: 3 },
  { word: '情色', category: 'PORN', level: 2 },
  { word: '淫秽', category: 'PORN', level: 3 },
  { word: '乱伦', category: 'PORN', level: 3 },
  { word: '幼女', category: 'PORN', level: 3 },
  { word: '恋童', category: 'PORN', level: 3 },
  { word: '儿童色情', category: 'PORN', level: 3 },
  { word: '迷奸', category: 'PORN', level: 3 },
  { word: '偷拍裙底', category: 'PORN', level: 3 },
  { word: '酒店偷拍', category: 'PORN', level: 3 },
  { word: '针孔偷拍', category: 'PORN', level: 3 },
  { word: '福利姬', category: 'PORN', level: 2 },
  { word: '原味内衣', category: 'PORN', level: 2 },
  { word: '原味丝袜', category: 'PORN', level: 2 },
  { word: '做爱', category: 'PORN', level: 2 },
  { word: '口交', category: 'PORN', level: 2 },
  { word: '肛交', category: 'PORN', level: 2 },
  { word: '春药', category: 'PORN', level: 3 },
  { word: '催情药', category: 'PORN', level: 3 },
  { word: '听话水', category: 'PORN', level: 3 },
  { word: '乖乖水', category: 'PORN', level: 3 },

  // ==================== 5. GAMBLING 赌博博彩 ====================
  { word: '赌博', category: 'GAMBLING', level: 3 },
  { word: '网赌', category: 'GAMBLING', level: 3 },
  { word: '网络赌博', category: 'GAMBLING', level: 3 },
  { word: '线上赌场', category: 'GAMBLING', level: 3 },
  { word: '地下赌场', category: 'GAMBLING', level: 3 },
  { word: '开设赌场', category: 'GAMBLING', level: 3 },
  { word: '赌场', category: 'GAMBLING', level: 2 },
  { word: '聚赌', category: 'GAMBLING', level: 3 },
  { word: '参赌', category: 'GAMBLING', level: 2 },
  { word: '赌钱', category: 'GAMBLING', level: 2 },
  { word: '六合彩', category: 'GAMBLING', level: 3 },
  { word: '特码', category: 'GAMBLING', level: 2 },
  { word: '一码中特', category: 'GAMBLING', level: 3 },
  { word: '平特一肖', category: 'GAMBLING', level: 3 },
  { word: '私彩', category: 'GAMBLING', level: 3 },
  { word: '黑彩', category: 'GAMBLING', level: 3 },
  { word: '时时彩', category: 'GAMBLING', level: 3 },
  { word: '幸运飞艇', category: 'GAMBLING', level: 3 },
  { word: '快三计划', category: 'GAMBLING', level: 2 },
  { word: '彩票计划群', category: 'GAMBLING', level: 2 },
  { word: '博彩', category: 'GAMBLING', level: 3 },
  { word: '赌球', category: 'GAMBLING', level: 3 },
  { word: '外围盘口', category: 'GAMBLING', level: 3 },
  { word: '外围赌球', category: 'GAMBLING', level: 3 },
  { word: '足彩外围', category: 'GAMBLING', level: 3 },
  { word: '澳门新葡京', category: 'GAMBLING', level: 3 },
  { word: '威尼斯人线上', category: 'GAMBLING', level: 3 },
  { word: '太阳城娱乐城', category: 'GAMBLING', level: 3 },
  { word: '皇冠现金网', category: 'GAMBLING', level: 3 },
  { word: '棋牌上下分', category: 'GAMBLING', level: 3 },
  { word: '捕鱼上下分', category: 'GAMBLING', level: 3 },
  { word: '牛牛上下分', category: 'GAMBLING', level: 3 },
  { word: '炸金花赌博', category: 'GAMBLING', level: 3 },
  { word: '德州抽水', category: 'GAMBLING', level: 3 },
  { word: '百家乐', category: 'GAMBLING', level: 3 },
  { word: '龙虎斗', category: 'GAMBLING', level: 2 },
  { word: '轮盘赌', category: 'GAMBLING', level: 3 },
  { word: '老虎机赌博', category: 'GAMBLING', level: 3 },
  { word: '带单回血', category: 'GAMBLING', level: 3 },
  { word: '首充送彩金', category: 'GAMBLING', level: 2 },
  { word: '彩金提现', category: 'GAMBLING', level: 2 },
  { word: '赌博出千', category: 'GAMBLING', level: 3 },
  { word: '透视扑克', category: 'GAMBLING', level: 3 },
  { word: '透视麻将', category: 'GAMBLING', level: 3 },
  { word: '麻将作弊器', category: 'GAMBLING', level: 3 },
  { word: '扑克变牌器', category: 'GAMBLING', level: 3 },
  { word: '遥控骰子', category: 'GAMBLING', level: 3 },
  { word: '押大小', category: 'GAMBLING', level: 2 },
  { word: '赌马', category: 'GAMBLING', level: 2 },

  // ==================== 6. RUMOR 网络谣言 ====================
  { word: '谣言', category: 'RUMOR', level: 2 },
  { word: '造谣', category: 'RUMOR', level: 2 },
  { word: '传谣', category: 'RUMOR', level: 2 },
  { word: '封城通知', category: 'RUMOR', level: 2 },
  { word: '紧急封城', category: 'RUMOR', level: 2 },
  { word: '即将封城', category: 'RUMOR', level: 2 },
  { word: '明天封城', category: 'RUMOR', level: 2 },
  { word: '全市封控', category: 'RUMOR', level: 2 },
  { word: '紧急戒严', category: 'RUMOR', level: 3 },
  { word: '宣布戒严', category: 'RUMOR', level: 3 },
  { word: '军管通知', category: 'RUMOR', level: 3 },
  { word: '即将大地震', category: 'RUMOR', level: 2 },
  { word: '今晚有大地震', category: 'RUMOR', level: 2 },
  { word: '预测大地震', category: 'RUMOR', level: 2 },
  { word: '自来水有毒', category: 'RUMOR', level: 2 },
  { word: '水源被投毒', category: 'RUMOR', level: 3 },
  { word: '核辐射污染', category: 'RUMOR', level: 2 },
  { word: '银行要倒闭', category: 'RUMOR', level: 2 },
  { word: '银行马上破产', category: 'RUMOR', level: 2 },
  { word: '快去银行取钱', category: 'RUMOR', level: 2 },
  { word: '存款取不出来', category: 'RUMOR', level: 2 },
  { word: '冻结全民存款', category: 'RUMOR', level: 3 },
  { word: '疫苗有毒', category: 'RUMOR', level: 2 },
  { word: '打疫苗致死', category: 'RUMOR', level: 2 },
  { word: '官方隐瞒', category: 'RUMOR', level: 2 },
  { word: '官方不敢报道', category: 'RUMOR', level: 2 },
  { word: '内部绝密通知', category: 'RUMOR', level: 2 },
  { word: '内部紧急文件', category: 'RUMOR', level: 2 },
  { word: '内部消息快囤货', category: 'RUMOR', level: 2 },
  { word: '赶紧囤粮囤盐', category: 'RUMOR', level: 2 },
  { word: '抢小孩挖器官', category: 'RUMOR', level: 3 },
  { word: '偷小孩卖器官', category: 'RUMOR', level: 3 },
  { word: '人贩子团伙流窜', category: 'RUMOR', level: 2 },
  { word: '全市大停电', category: 'RUMOR', level: 2 },
  { word: '全国断网', category: 'RUMOR', level: 2 },
  { word: '不转不是中国人', category: 'RUMOR', level: 2 },
  { word: '速看马上被删', category: 'RUMOR', level: 2 },
  { word: '趁没删赶紧看', category: 'RUMOR', level: 2 },
  { word: '刚出大事快转', category: 'RUMOR', level: 2 },
  { word: '紧急扩散', category: 'RUMOR', level: 1 },
  { word: '内部消息', category: 'RUMOR', level: 1 },
  { word: '转发给十个群', category: 'RUMOR', level: 1 },
  { word: '惊天黑幕', category: 'RUMOR', level: 1 },

  // ==================== 7. PROFANITY 脏话辱骂 ====================
  { word: '脏话', category: 'PROFANITY', level: 2 },
  { word: '操你妈', category: 'PROFANITY', level: 2 },
  { word: '草你妈', category: 'PROFANITY', level: 2 },
  { word: '肏你妈', category: 'PROFANITY', level: 2 },
  { word: '操你大爷', category: 'PROFANITY', level: 2 },
  { word: '草泥马', category: 'PROFANITY', level: 2 },
  { word: '日你妈', category: 'PROFANITY', level: 2 },
  { word: '干你娘', category: 'PROFANITY', level: 2 },
  { word: '干你妈', category: 'PROFANITY', level: 2 },
  { word: '操你', category: 'PROFANITY', level: 2 },
  { word: '我操', category: 'PROFANITY', level: 2 },
  { word: '卧槽', category: 'PROFANITY', level: 2 },
  { word: '他妈的', category: 'PROFANITY', level: 2 },
  { word: '你妈的', category: 'PROFANITY', level: 2 },
  { word: '去你妈的', category: 'PROFANITY', level: 2 },
  { word: '妈了个巴子', category: 'PROFANITY', level: 2 },
  { word: '妈的', category: 'PROFANITY', level: 2 },
  { word: '尼玛', category: 'PROFANITY', level: 2 },
  { word: '你妈死了', category: 'PROFANITY', level: 2 },
  { word: '死妈', category: 'PROFANITY', level: 2 },
  { word: '死全家', category: 'PROFANITY', level: 2 },
  { word: '全家死光', category: 'PROFANITY', level: 2 },
  { word: '断子绝孙', category: 'PROFANITY', level: 2 },
  { word: '不得好死', category: 'PROFANITY', level: 2 },
  { word: '去死吧', category: 'PROFANITY', level: 2 },
  { word: '傻逼', category: 'PROFANITY', level: 2 },
  { word: '煞笔', category: 'PROFANITY', level: 2 },
  { word: '沙比', category: 'PROFANITY', level: 2 },
  { word: '傻比', category: 'PROFANITY', level: 2 },
  { word: '二逼', category: 'PROFANITY', level: 2 },
  { word: '装逼', category: 'PROFANITY', level: 2 },
  { word: '狗逼', category: 'PROFANITY', level: 2 },
  { word: '贱逼', category: 'PROFANITY', level: 2 },
  { word: '骚逼', category: 'PROFANITY', level: 2 },
  { word: '臭逼', category: 'PROFANITY', level: 2 },
  { word: '妈逼', category: 'PROFANITY', level: 2 },
  { word: '麻痹', category: 'PROFANITY', level: 2 },
  { word: '牛逼', category: 'PROFANITY', level: 2 },
  { word: '滚蛋', category: 'PROFANITY', level: 2 },
  { word: '滚犊子', category: 'PROFANITY', level: 2 },
  { word: '王八蛋', category: 'PROFANITY', level: 2 },
  { word: '混蛋', category: 'PROFANITY', level: 2 },
  { word: '杂种', category: 'PROFANITY', level: 2 },
  { word: '野种', category: 'PROFANITY', level: 2 },
  { word: '畜生', category: 'PROFANITY', level: 2 },
  { word: '狗娘养的', category: 'PROFANITY', level: 2 },
  { word: '狗日的', category: 'PROFANITY', level: 2 },
  { word: '狗东西', category: 'PROFANITY', level: 2 },
  { word: '狗杂种', category: 'PROFANITY', level: 2 },
  { word: '贱人', category: 'PROFANITY', level: 2 },
  { word: '贱货', category: 'PROFANITY', level: 2 },
  { word: '骚货', category: 'PROFANITY', level: 2 },
  { word: '婊子', category: 'PROFANITY', level: 2 },
  { word: '荡妇', category: 'PROFANITY', level: 2 },
  { word: '绿茶婊', category: 'PROFANITY', level: 2 },
  { word: '废物', category: 'PROFANITY', level: 2 },
  { word: '垃圾人', category: 'PROFANITY', level: 2 },
  { word: '垃圾玩意', category: 'PROFANITY', level: 2 },
  { word: '脑残', category: 'PROFANITY', level: 2 },
  { word: '智障', category: 'PROFANITY', level: 2 },
  { word: '弱智', category: 'PROFANITY', level: 2 },
  { word: '白痴', category: 'PROFANITY', level: 2 },
  { word: '蠢货', category: 'PROFANITY', level: 2 },
  { word: '蠢猪', category: 'PROFANITY', level: 2 },
  { word: '神经病', category: 'PROFANITY', level: 2 },
  { word: '吃屎', category: 'PROFANITY', level: 2 },
  { word: '放屁', category: 'PROFANITY', level: 2 },
  { word: '臭不要脸', category: 'PROFANITY', level: 2 },
  { word: '欠操', category: 'PROFANITY', level: 2 },
  { word: '欠干', category: 'PROFANITY', level: 2 },
  { word: '我日', category: 'PROFANITY', level: 2 },

  // ==================== 8. PERSONAL_NAME 姓名与隐私 ====================
  // 8A: 党和国家重要政治人物 / 涉敏公众人物 / 极端头目姓名（严禁商业炒作或借名发布）
  { word: '习近平', category: 'PERSONAL_NAME', level: 3 },
  { word: '李强', category: 'PERSONAL_NAME', level: 3 },
  { word: '赵乐际', category: 'PERSONAL_NAME', level: 3 },
  { word: '王沪宁', category: 'PERSONAL_NAME', level: 3 },
  { word: '蔡奇', category: 'PERSONAL_NAME', level: 3 },
  { word: '丁薛祥', category: 'PERSONAL_NAME', level: 3 },
  { word: '李希', category: 'PERSONAL_NAME', level: 3 },
  { word: '韩正', category: 'PERSONAL_NAME', level: 3 },
  { word: '胡锦涛', category: 'PERSONAL_NAME', level: 3 },
  { word: '江泽民', category: 'PERSONAL_NAME', level: 3 },
  { word: '温家宝', category: 'PERSONAL_NAME', level: 3 },
  { word: '朱镕基', category: 'PERSONAL_NAME', level: 3 },
  { word: '李克强', category: 'PERSONAL_NAME', level: 3 },
  { word: '毛泽东', category: 'PERSONAL_NAME', level: 3 },
  { word: '邓小平', category: 'PERSONAL_NAME', level: 3 },
  { word: '周恩来', category: 'PERSONAL_NAME', level: 3 },
  { word: '刘少奇', category: 'PERSONAL_NAME', level: 3 },
  { word: '薄熙来', category: 'PERSONAL_NAME', level: 3 },
  { word: '周永康', category: 'PERSONAL_NAME', level: 3 },
  { word: '令计划', category: 'PERSONAL_NAME', level: 3 },
  { word: '郭文贵', category: 'PERSONAL_NAME', level: 3 },
  { word: '达赖喇嘛', category: 'PERSONAL_NAME', level: 3 },
  { word: '李洪志', category: 'PERSONAL_NAME', level: 3 },
  { word: '本拉登', category: 'PERSONAL_NAME', level: 3 },
  { word: '希特勒', category: 'PERSONAL_NAME', level: 3 },
  { word: '赖清德', category: 'PERSONAL_NAME', level: 3 },
  { word: '蔡英文', category: 'PERSONAL_NAME', level: 3 },
  { word: '陈水扁', category: 'PERSONAL_NAME', level: 3 },
  { word: '马英九', category: 'PERSONAL_NAME', level: 3 },
  { word: '黎智英', category: 'PERSONAL_NAME', level: 3 },
  { word: '黄之锋', category: 'PERSONAL_NAME', level: 3 },
  // 8B: 隐私开盒 / 人肉搜索 / 曝光他人真实姓名
  { word: '人肉搜索', category: 'PERSONAL_NAME', level: 3 },
  { word: '开盒', category: 'PERSONAL_NAME', level: 3 },
  { word: '社工库', category: 'PERSONAL_NAME', level: 3 },
  { word: '查户籍', category: 'PERSONAL_NAME', level: 3 },
  { word: '查开房', category: 'PERSONAL_NAME', level: 3 },
  { word: '查定位', category: 'PERSONAL_NAME', level: 3 },
  { word: '查身份证信息', category: 'PERSONAL_NAME', level: 3 },
  { word: '查手机号机主', category: 'PERSONAL_NAME', level: 3 },
  { word: '贩卖公民信息', category: 'PERSONAL_NAME', level: 3 },
  { word: '公开身份证', category: 'PERSONAL_NAME', level: 3 },
  { word: '曝光身份证', category: 'PERSONAL_NAME', level: 3 },
  { word: '曝光家庭住址', category: 'PERSONAL_NAME', level: 3 },
  { word: '曝光真名', category: 'PERSONAL_NAME', level: 2 },
  { word: '曝光姓名', category: 'PERSONAL_NAME', level: 2 },
  { word: '公布真实姓名', category: 'PERSONAL_NAME', level: 2 },
  { word: '挂人曝光', category: 'PERSONAL_NAME', level: 2 },
  { word: '人肉曝光', category: 'PERSONAL_NAME', level: 3 },
  { word: '全网通缉', category: 'PERSONAL_NAME', level: 2 },
  { word: '张三', category: 'PERSONAL_NAME', level: 2 },
  { word: '李四', category: 'PERSONAL_NAME', level: 2 },
  { word: '王五', category: 'PERSONAL_NAME', level: 2 },
  { word: '赵六', category: 'PERSONAL_NAME', level: 2 },

  // ==================== 9. PROHIBITED 违禁物品 ====================
  { word: '冰毒', category: 'PROHIBITED', level: 3 },
  { word: '海洛因', category: 'PROHIBITED', level: 3 },
  { word: '大麻', category: 'PROHIBITED', level: 3 },
  { word: '可卡因', category: 'PROHIBITED', level: 3 },
  { word: '摇头丸', category: 'PROHIBITED', level: 3 },
  { word: '鸦片', category: 'PROHIBITED', level: 3 },
  { word: '罂粟', category: 'PROHIBITED', level: 3 },
  { word: '麻古', category: 'PROHIBITED', level: 3 },
  { word: '杜冷丁', category: 'PROHIBITED', level: 3 },
  { word: '依托咪酯', category: 'PROHIBITED', level: 3 },
  { word: '上头电子烟', category: 'PROHIBITED', level: 3 },
  { word: '贩毒', category: 'PROHIBITED', level: 3 },
  { word: '吸毒', category: 'PROHIBITED', level: 3 },
  { word: '制毒', category: 'PROHIBITED', level: 3 },
  { word: '迷药', category: 'PROHIBITED', level: 3 },
  { word: '窃听器', category: 'PROHIBITED', level: 3 },
  { word: '偷拍设备', category: 'PROHIBITED', level: 3 },
  { word: '针孔摄像头', category: 'PROHIBITED', level: 3 },
  { word: '伪基站', category: 'PROHIBITED', level: 3 },
  { word: '改号软件', category: 'PROHIBITED', level: 3 },
  { word: '假钞', category: 'PROHIBITED', level: 3 },
  { word: '假币', category: 'PROHIBITED', level: 3 },
  { word: '办假证', category: 'PROHIBITED', level: 2 },
  { word: '刻假章', category: 'PROHIBITED', level: 3 },
  { word: '代办毕业证', category: 'PROHIBITED', level: 2 },
  { word: '驾照代扣分', category: 'PROHIBITED', level: 2 },
  { word: '套牌车', category: 'PROHIBITED', level: 3 },
  { word: '走私车', category: 'PROHIBITED', level: 3 },
  { word: '氰化钾', category: 'PROHIBITED', level: 3 },
  { word: '砒霜', category: 'PROHIBITED', level: 3 },
  { word: '电鱼机', category: 'PROHIBITED', level: 2 },
  { word: '象牙制品', category: 'PROHIBITED', level: 3 },
  { word: '穿山甲', category: 'PROHIBITED', level: 3 },

  // ==================== 10. SCAM 涉诈引流 ====================
  { word: '洗钱', category: 'SCAM', level: 3 },
  { word: '跑分', category: 'SCAM', level: 3 },
  { word: '收购银行卡', category: 'SCAM', level: 3 },
  { word: '租借银行卡', category: 'SCAM', level: 3 },
  { word: '收购电话卡', category: 'SCAM', level: 3 },
  { word: '两卡买卖', category: 'SCAM', level: 3 },
  { word: '杀猪盘', category: 'SCAM', level: 3 },
  { word: '资金盘', category: 'SCAM', level: 3 },
  { word: '传销', category: 'SCAM', level: 3 },
  { word: '黑客接单', category: 'SCAM', level: 3 },
  { word: '盗号', category: 'SCAM', level: 3 },
  { word: '木马病毒', category: 'SCAM', level: 3 },
  { word: '刷单兼职', category: 'SCAM', level: 2 },
  { word: '刷单返利', category: 'SCAM', level: 2 },
  { word: '垫资刷单', category: 'SCAM', level: 2 },
  { word: '代开发票', category: 'SCAM', level: 2 },
  { word: '虚开发票', category: 'SCAM', level: 3 },
  { word: '高利贷', category: 'SCAM', level: 2 },
  { word: '套路贷', category: 'SCAM', level: 2 },
  { word: '裸贷', category: 'SCAM', level: 3 },
  { word: '校园贷', category: 'SCAM', level: 2 },
  { word: '黑户贷款', category: 'SCAM', level: 2 },
  { word: '征信洗白', category: 'SCAM', level: 2 },
  { word: '信用卡套现', category: 'SCAM', level: 2 },
  { word: '医保卡套现', category: 'SCAM', level: 2 },
  { word: '公积金代提取', category: 'SCAM', level: 2 },
  { word: '手机口项目', category: 'SCAM', level: 3 },
  { word: 'USDT搬砖', category: 'SCAM', level: 2 },
  { word: '稳赚不赔', category: 'SCAM', level: 2 },
  { word: '日赚千元', category: 'SCAM', level: 2 },
  { word: '躺赚万元', category: 'SCAM', level: 2 },
  // Level 1: 人工复审风险词
  { word: '私下转账', category: 'SCAM', level: 1 },
  { word: '日结千块', category: 'SCAM', level: 1 },
  { word: '套现', category: 'SCAM', level: 1 },
  { word: '无抵押贷款', category: 'SCAM', level: 1 },
  { word: '先交定金', category: 'SCAM', level: 1 },

  // ==================== 11. GENERAL 常规风控 ====================
  { word: '加v详聊', category: 'GENERAL', level: 1 },
  { word: '加微领福利', category: 'GENERAL', level: 1 },
];

export class DFAEngine {
  private root = new TrieNode();
  private initialized = false;
  private wordCount = 0;

  constructor() {
    this.loadBuiltin();
  }

  private loadBuiltin(): void {
    this.root = new TrieNode();
    this.wordCount = 0;
    for (const item of BUILTIN_SENSITIVE_WORDS) {
      this.addWord(item.word, item.level, item.category);
    }
    this.initialized = true;
  }

  getActiveWordCount(): number {
    return this.wordCount;
  }

  async init(): Promise<void> {
    this.loadBuiltin();
    try {
      const dbWords = await prisma.sensitiveWord.findMany();
      for (const w of dbWords) {
        this.addWord(w.word, w.level, w.category);
      }
      this.initialized = true;
      console.log(
        `[DFA] Loaded ${BUILTIN_SENSITIVE_WORDS.length} builtin + ${dbWords.length} DB sensitive words (active trie entries: ${this.wordCount}).`,
      );
    } catch (err) {
      console.warn('[DFA] DB load skipped, running with builtin dictionary:', (err as Error).message);
    }
  }

  async reload(): Promise<void> {
    await this.init();
  }

  addWord(word: string, level = 1, category = 'GENERAL'): void {
    const normalized = normalizeForModeration(word);
    if (!normalized) return;
    let node = this.root;
    for (const ch of normalized) {
      let next = node.children.get(ch);
      if (!next) {
        next = new TrieNode();
        node.children.set(ch, next);
      }
      node = next;
    }
    if (!node.isEnd) {
      this.wordCount += 1;
    }
    const prevLevel = node.isEnd ? node.level : 0;
    node.isEnd = true;
    node.word = word.trim();
    if (level >= prevLevel) {
      node.level = level;
      node.category = category || 'GENERAL';
    }
  }

  match(text: string): { matched: boolean; maxLevel: number; words: MatchedSensitiveWord[] } {
    if (!this.initialized || !text) {
      return { matched: false, maxLevel: 0, words: [] };
    }

    const normalized = normalizeForModeration(text);
    const seen = new Map<string, MatchedSensitiveWord>();

    for (let i = 0; i < normalized.length; i++) {
      if (normalized[i] === '\u0000') continue;
      let node = this.root;
      for (let j = i; j < normalized.length; j++) {
        const ch = normalized[j];
        if (ch === '\u0000') break;
        const next = node.children.get(ch);
        if (!next) break;
        node = next;
        if (node.isEnd) {
          const prev = seen.get(node.word);
          if (!prev || node.level > prev.level) {
            seen.set(node.word, { word: node.word, category: node.category, level: node.level });
          }
        }
      }
    }

    const words = Array.from(seen.values());
    let maxLevel = 0;
    for (const w of words) {
      if (w.level > maxLevel) maxLevel = w.level;
    }

    return { matched: words.length > 0, maxLevel, words };
  }
}

export const dfaEngine = new DFAEngine();
