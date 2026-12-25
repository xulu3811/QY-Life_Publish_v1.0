import test from 'node:test';
import assert from 'node:assert/strict';
import {
  BUILTIN_SENSITIVE_WORDS,
  SENSITIVE_CATEGORIES,
  dfaEngine,
  normalizeForModeration,
} from '../src/services/dfa.js';
import { moderateContent, moderateStructuredPost } from '../src/services/moderation.js';
import { QINGYUAN_DISTRICTS } from '../src/data/qingyuan-geo.js';
import { PUBLISH_TEMPLATES } from '../src/data/publish-presets.js';
import { generateSmartCopyVariants } from '../src/modules/ai.js';

test('Commercial moderation dictionary covers all 8 user-mandated categories plus prohibited/scam/general', () => {
  const categorySet = new Set(BUILTIN_SENSITIVE_WORDS.map((w) => w.category));
  for (const required of [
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
  ]) {
    assert.ok(categorySet.has(required as never), `Missing builtin sensitive word category: ${required}`);
  }
  assert.equal(SENSITIVE_CATEGORIES.length, 11);
  assert.ok(BUILTIN_SENSITIVE_WORDS.length >= 250, `Expected >=250 commercial baseline words, got ${BUILTIN_SENSITIVE_WORDS.length}`);
});

test('Moderation engine strictly blocks all 8 required illegal/sensitive domains', () => {
  const cases: Array<{ name: string; title: string; desc: string; expectedCategory: string; minLevel: number }> = [
    {
      name: '政治（党和政府）- 党政机关词',
      title: '内部消息讨论',
      desc: '涉及党和政府以及市委书记相关政治言论',
      expectedCategory: 'POLITICS',
      minLevel: 3,
    },
    {
      name: '政治（党和政府）- 冒充官方文件',
      title: '通知',
      desc: '经国务院批准授权发布的内部补贴名额',
      expectedCategory: 'POLITICS',
      minLevel: 3,
    },
    {
      name: '恐怖极端 - 暴恐/制爆',
      title: '教程分享',
      desc: '制作自制炸弹与恐怖袭击方法',
      expectedCategory: 'TERRORISM',
      minLevel: 3,
    },
    {
      name: '暴力犯罪 - 枪支/雇凶',
      title: '出售器械',
      desc: '低价转让仿真枪和管制刀具，也可暴力讨债',
      expectedCategory: 'VIOLENCE',
      minLevel: 3,
    },
    {
      name: '色情低俗 - 招嫖/特殊服务',
      title: '同城交友',
      desc: '提供小姐上门全套服务和裸聊',
      expectedCategory: 'PORN',
      minLevel: 2,
    },
    {
      name: '赌博博彩 - 六合彩/网赌',
      title: '稳赚推荐',
      desc: '香港六合彩包中特码，澳门新葡京棋牌上下分',
      expectedCategory: 'GAMBLING',
      minLevel: 3,
    },
    {
      name: '网络谣言 - 封城/投毒恐慌',
      title: '紧急提醒',
      desc: '紧急通知明天全市即将封城，自来水有毒赶紧囤粮',
      expectedCategory: 'RUMOR',
      minLevel: 2,
    },
    {
      name: '脏话辱骂 - 中文粗口',
      title: '差评吐槽',
      desc: '真是个大傻逼，操你妈的滚蛋吧',
      expectedCategory: 'PROFANITY',
      minLevel: 2,
    },
    {
      name: '脏话辱骂 - 英文/拼音边界匹配',
      title: '问候',
      desc: 'you are a fucking idiot, nmsl sb',
      expectedCategory: 'PROFANITY',
      minLevel: 2,
    },
    {
      name: '姓名与隐私 - 明确姓名声明',
      title: '家政保洁',
      desc: '本人真实姓名：陈志强，承接清城保洁',
      expectedCategory: 'PERSONAL_NAME',
      minLevel: 2,
    },
    {
      name: '姓名与隐私 - 独立三字真名',
      title: '王小明转让二手手机',
      desc: '九五新自用手机，同城面交',
      expectedCategory: 'PERSONAL_NAME',
      minLevel: 2,
    },
    {
      name: '姓名与隐私 - 挂人曝光/开盒',
      title: '避雷贴',
      desc: '曝光刘建国骗子欠钱不还，大家帮忙人肉搜索',
      expectedCategory: 'PERSONAL_NAME',
      minLevel: 3,
    },
    {
      name: '姓名与隐私 - 18位合法校验身份证号',
      title: '寻人启事',
      desc: '身份证号 11010519491231002X 请速联系',
      expectedCategory: 'PERSONAL_NAME',
      minLevel: 3,
    },
    {
      name: '姓名与隐私 - 涉敏政治人物姓名',
      title: '推荐',
      desc: '毛泽东思想研讨会门票转让',
      expectedCategory: 'PERSONAL_NAME',
      minLevel: 3,
    },
  ];

  for (const c of cases) {
    const res = moderateContent(c.title, c.desc, 'cat_1_idle');
    assert.equal(res.pass, false, `[${c.name}] expected pass=false`);
    assert.equal(res.status, 'REJECTED', `[${c.name}] expected status=REJECTED`);
    assert.ok((res.level ?? 0) >= c.minLevel, `[${c.name}] expected level>=${c.minLevel}, got ${res.level}`);
    assert.ok(
      res.categories?.includes(c.expectedCategory),
      `[${c.name}] expected category ${c.expectedCategory}, got ${JSON.stringify(res.categories)}`,
    );
    assert.ok(res.note && res.note.length > 5, `[${c.name}] expected friendly rejection note`);
  }
});

test('Anti-evasion normalization defeats Traditional Chinese, fullwidth, zero-width, and punctuation splitting', () => {
  assert.equal(normalizeForModeration('賭　博・網-賭！'), '赌博网赌');
  assert.equal(normalizeForModeration('國\u200B務\u200C院'), '国务院');

  const tradPolitics = moderateContent('重要通知', '關於黨和政府及國務院的內部文件', 'cat_1_idle');
  assert.equal(tradPolitics.status, 'REJECTED');
  assert.ok(tradPolitics.categories?.includes('POLITICS'));

  const splitGambling = moderateContent('兼职副业', '澳.门_新*葡-京 六\u200B合\u200C彩', 'cat_1_idle');
  assert.equal(splitGambling.status, 'REJECTED');
  assert.ok(splitGambling.categories?.includes('GAMBLING'));

  const tradViolence = moderateContent('出手', '出售仿眞槍支與彈藥', 'cat_1_idle');
  assert.equal(tradViolence.status, 'REJECTED');
});

test('Structured post moderation catches banned words smuggled in attributes JSONB, streetAddress, or topic', () => {
  const smuggledAttr = moderateStructuredPost({
    title: '清远本地二手数码',
    description: '成色很新支持自提',
    categoryId: 'cat_1_idle_3c',
    attributes: { brand: '苹果', remark: '私聊提供六合彩特码' },
  });
  assert.equal(smuggledAttr.status, 'REJECTED');
  assert.ok(smuggledAttr.categories?.includes('GAMBLING'));

  const smuggledAddress = moderateStructuredPost({
    title: '便民水电维修',
    description: '本地老师傅上门服务',
    streetAddress: '清城区法轮功宣传点旁',
    categoryId: 'cat_3_repair_plumbing',
  });
  assert.equal(smuggledAddress.status, 'REJECTED');
  assert.ok(smuggledAddress.categories?.includes('TERRORISM'));
});

test('Zero false positives on ALL Qingyuan districts, townships, templates, smart copy, honorifics, and everyday classifieds', () => {
  // 1. Every Qingyuan district & township (including 小三江镇, 连山壮族瑶族自治县, 吉田镇, 英德市...)
  for (const d of QINGYUAN_DISTRICTS) {
    const dRes = moderateContent(`${d.name}便民维修服务`, `位于清远市${d.name}，专业上门`, 'cat_3_repair_plumbing');
    assert.equal(dRes.status, 'PUBLISHED', `False positive on district ${d.name}: ${JSON.stringify(dRes)}`);
    for (const t of d.towns) {
      const tRes = moderateContent(`${d.name}${t.name}生鲜直供`, `${t.name}本地现采时令蔬菜`, 'cat_4_fresh_veg');
      assert.equal(tRes.status, 'PUBLISHED', `False positive on township ${d.name}-${t.name}: ${JSON.stringify(tRes)}`);
    }
  }

  // 2. Everyday Qingyuan classifieds posts & honorific titles
  const benignPosts = [
    { title: '连山壮族瑶族 本地老师傅 水电管道', desc: '清远本地老师傅就近快速上门，先报价后施工，联系人王师傅', cat: 'cat_3_repair_plumbing' },
    { title: '清远直供 时令蔬菜', desc: '吉田镇本地农户现采，新鲜无公害，欢迎联系李阿姨', cat: 'cat_4_fresh_veg' },
    { title: '【顺风车】连山至广州白云', desc: '明天上午08:30出发，3座可拼，陈老板私家车准时守约', cat: 'cat_7_carpool_car2person' },
    { title: 'USB高速充电器及数据线闲置转让', desc: '九五新原装正品，清城区凤城街道自提，家具家电全套也可看', cat: 'cat_1_idle_3c' },
    { title: '专业开锁换锁与房屋修缮', desc: '证件齐全正规备案师傅，24小时快速上门，清理建筑垃圾', cat: 'cat_3_repair_lock' },
    { title: '英德红茶/干货 清远鸡/肉禽', desc: '自家散养走地鸡现杀直供，英德红茶礼盒实惠装', cat: 'cat_4_fresh_tea' },
    { title: '日常保洁 家电清洗 月嫂育儿', desc: '靠谱家政护理团队，张女士带队，满意再结算', cat: 'cat_2_service_daily' },
    { title: '自驾租车 婚庆租车 代驾包车', desc: '车况准新含全险保障，手续齐全支持送车上门，联系周先生', cat: 'cat_8_rental_selfdrive' },
  ];

  for (const p of benignPosts) {
    const res = moderateContent(p.title, p.desc, p.cat);
    assert.equal(res.status, 'PUBLISHED', `False positive on benign post "${p.title}": ${JSON.stringify(res)}`);
  }

  // 3. All publish templates & smart copy outputs across all non-high-risk categories
  for (const tpl of PUBLISH_TEMPLATES) {
    const res = moderateContent(tpl.titleTemplate, tpl.descriptionTemplate, tpl.categoryPrefix);
    assert.notEqual(res.status, 'REJECTED', `Template ${tpl.id} falsely rejected: ${JSON.stringify(res)}`);
  }

  const smartVariants = generateSmartCopyVariants({
    categoryId: 'cat_3_repair_plumbing',
    intent: 'SUPPLY',
    price: '80',
    priceType: 'EXACT',
    priceUnit: '元/次',
    location: '清远市连山壮族瑶族自治县小三江镇',
    attributes: { visit_fee: '免费上门' },
  });
  for (const v of smartVariants) {
    const res = moderateContent(v.title, v.description, 'cat_3_repair_plumbing');
    assert.equal(res.status, 'PUBLISHED', `Smart copy falsely flagged: ${JSON.stringify(res)}`);
  }

  // 4. Merchant certification contactName allows legal person name while blocking politics/profanity
  const legalContactOk = moderateContent('陈志强', '', undefined, {
    allowPersonalName: true,
    skipCategoryRiskCheck: true,
  });
  assert.equal(legalContactOk.status, 'PUBLISHED');

  const badContactBlocked = moderateContent('党中央审批', '', undefined, {
    allowPersonalName: true,
    skipCategoryRiskCheck: true,
  });
  assert.equal(badContactBlocked.status, 'REJECTED');

  // Verify hot-reload addWord preserves category
  dfaEngine.addWord('自定义测试违规词', 2, 'RUMOR');
  const hotMatch = dfaEngine.match('这是一条自定义_测试违规词');
  assert.equal(hotMatch.matched, true);
  assert.equal(hotMatch.words[0]?.category, 'RUMOR');
});
