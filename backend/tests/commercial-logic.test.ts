import test from 'node:test';
import assert from 'node:assert/strict';
import { QINGYUAN_DISTRICTS, matchNearestTownship } from '../src/data/qingyuan-geo.js';
import { dfaEngine, normalizeForModeration } from '../src/services/dfa.js';
import { moderateContent } from '../src/services/moderation.js';
import { SchemaEngine } from '../src/services/schema_engine.js';
import { COMMERCIAL_SKUS, generateOutTradeNo, generatePayRemarkCode, getCommercialSku, PC_PER_YUAN, splitCoinPackage } from '../src/services/payment.js';
import { resolveEffectiveTier, MONTHLY_FREE_LIMIT } from '../src/middleware/quota.js';
import { PUBLISH_PRESET_COVERS, PUBLISH_TEMPLATES, getPresetsAndTemplates } from '../src/data/publish-presets.js';
import { generateSmartCopyVariants } from '../src/modules/ai.js';

test('Qingyuan offline geo dictionary covers all 8 districts & ~85 townships and resolves coordinates accurately', () => {
  assert.equal(QINGYUAN_DISTRICTS.length, 8);
  const totalTowns = QINGYUAN_DISTRICTS.reduce((sum, d) => sum + d.towns.length, 0);
  assert.ok(totalTowns >= 80, `Expected >= 80 townships, got ${totalTowns}`);

  // Near Lianshan Jitian Town (24.575, 112.096)
  const lianshan = matchNearestTownship(24.576, 112.095);
  assert.equal(lianshan.city, '清远市');
  assert.equal(lianshan.district, '连山壮族瑶族自治县');
  assert.equal(lianshan.town, '吉田镇');
  assert.ok(lianshan.distanceKm < 2);

  // Near Qingcheng Fengcheng Subdistrict (23.702, 113.059)
  const qingcheng = matchNearestTownship(23.701, 113.060);
  assert.equal(qingcheng.district, '清城区');
  assert.equal(qingcheng.town, '凤城街道');
});

test('Normalized DFA engine catches obfuscated words and routes level 1/2/3 correctly without AI', () => {
  assert.equal(normalizeForModeration('刷　单・兼-职！'), '刷单兼职');

  const highRisk = moderateContent('高薪日结', '诚招 刷-单_兼*职 居家赚钱', 'cat_1_idle');
  assert.equal(highRisk.status, 'REJECTED');
  assert.equal(highRisk.pass, false);

  const level1 = moderateContent('闲置转让', '可 私 下 转 账 优惠', 'cat_1_idle');
  assert.equal(level1.status, 'PENDING_MANUAL');
  assert.equal(level1.level, 1);

  const highRiskCategory = moderateContent('三室两厅精装', '清城区凤城街道拎包入住', 'cat_5_rent_share');
  assert.equal(highRiskCategory.status, 'PENDING_MANUAL');

  const normalIdle = moderateContent('九五新折叠自行车', '清远凤城自提，成色很好', 'cat_1_idle_sports');
  assert.equal(normalIdle.status, 'PUBLISHED');

  dfaEngine.addWord('测试热更新词', 2);
  const hotHit = dfaEngine.match('包含测试_热更新词的内容');
  assert.equal(hotHit.matched, true);
  assert.equal(hotHit.maxLevel, 2);
});

test('SchemaEngine resolves schemas for sub-categories and validates required/enum fields', () => {
  const rentSchema = SchemaEngine.resolveCategorySchema('cat_5_rent_share', '[]');
  assert.ok(rentSchema.length >= 4);
  assert.ok(rentSchema.some((f) => f.key === 'layout' && f.filterable === true));

  const missingCheck = SchemaEngine.validateAttributes('cat_5_rent_share', { layout: '2室1厅' }, '[]', true);
  assert.equal(missingCheck.valid, false);
  assert.ok(missingCheck.missingFields.includes('建筑面积'));

  const badEnum = SchemaEngine.validateAttributes(
    'cat_5_rent_share',
    { layout: '火星别墅', area: 80, payment_method: '押二付一' },
    '[]',
    true,
  );
  assert.equal(badEnum.valid, false);
  assert.ok(badEnum.invalidFields.includes('户型'));

  const okCheck = SchemaEngine.validateAttributes(
    'cat_5_rent_share',
    { layout: '2室1厅', area: 85, payment_method: '押二付一', facilities: ['空调', '宽带'] },
    '[]',
    true,
  );
  assert.equal(okCheck.valid, true);
});

test('Commercial SKU pricing uses integer cents and generates unambiguous WeChat QR remark codes', () => {
  for (const sku of Object.values(COMMERCIAL_SKUS)) {
    assert.ok(Number.isInteger(sku.priceCents) && sku.priceCents > 0, `SKU ${sku.skuCode} must use positive integer cents`);
  }
  assert.equal(getCommercialSku('vip_month')?.priceCents, 1990);
  assert.equal(getCommercialSku('merchant_vip_month')?.priceCents, 9900);
  assert.equal(getCommercialSku('nonexistent'), null);

  const remark = generatePayRemarkCode();
  assert.match(remark, /^QY[2-9A-HJ-NP-Z]{6}$/);
  const tradeNo = generateOutTradeNo();
  assert.match(tradeNo, /^QYL\d+[0-9A-F]{8}$/);

  // 10 PC = 1 元人民币 充值套餐拆分验算
  assert.equal(PC_PER_YUAN, 10);
  const p10 = splitCoinPackage(COMMERCIAL_SKUS.coin_10.priceCents, COMMERCIAL_SKUS.coin_10.coinsGrant!);
  assert.deepEqual(p10, { baseCoins: 100, bonusCoins: 0, totalCoins: 100, saveYuan: 0, exchangeRate: 10 });
  const p50 = splitCoinPackage(COMMERCIAL_SKUS.coin_50.priceCents, COMMERCIAL_SKUS.coin_50.coinsGrant!);
  assert.deepEqual(p50, { baseCoins: 500, bonusCoins: 50, totalCoins: 550, saveYuan: 5, exchangeRate: 10 });
  const p100 = splitCoinPackage(COMMERCIAL_SKUS.coin_100.priceCents, COMMERCIAL_SKUS.coin_100.coinsGrant!);
  assert.deepEqual(p100, { baseCoins: 1000, bonusCoins: 200, totalCoins: 1200, saveYuan: 20, exchangeRate: 10 });
});

test('Membership tier resolution enforces expiry and supports merchant VIP tiers', () => {
  const future = new Date(Date.now() + 86_400_000);
  const past = new Date(Date.now() - 86_400_000);

  assert.equal(resolveEffectiveTier({ membershipTier: 'merchant_vip_month', membershipUntil: future }), 'merchant_vip_month');
  assert.equal(MONTHLY_FREE_LIMIT.merchant_vip_month, 50);
  assert.equal(resolveEffectiveTier({ membershipTier: 'vip', membershipUntil: past }), 'free');
  assert.equal(resolveEffectiveTier({ membershipTier: 'premium', membershipUntil: null }), 'free');
});

test('Publish V2.1 presets, templates, unified schemas, and smart copywriting engine stay 100% consistent', () => {
  assert.equal(PUBLISH_PRESET_COVERS.length, 27);
  const presetIds = new Set(PUBLISH_PRESET_COVERS.map((p) => p.id));

  for (const tpl of PUBLISH_TEMPLATES) {
    assert.ok(presetIds.has(tpl.recommendedPresetId), `Template ${tpl.id} points to unknown preset ${tpl.recommendedPresetId}`);
    const check = SchemaEngine.validateAttributes(tpl.categoryPrefix, tpl.recommendedAttributes, '[]', true);
    assert.equal(
      check.valid,
      true,
      `Template ${tpl.id} attributes invalid: missing=${check.missingFields.join(',')} invalid=${check.invalidFields.join(',')}`,
    );
  }

  // Obsolete cat_8_job schema removed completely
  assert.deepEqual(SchemaEngine.getSchema('cat_8_job'), []);

  const carpoolBundle = getPresetsAndTemplates('cat_7_carpool_car2person');
  assert.ok(carpoolBundle.presets.length === 27);
  assert.ok((carpoolBundle.categoryPresets?.length ?? 0) === 3);
  assert.ok(carpoolBundle.templates.length >= 3);

  const rentalBundle = getPresetsAndTemplates('cat_8_rental_selfdrive');
  assert.ok(rentalBundle.presets.length === 27);
  assert.ok((rentalBundle.categoryPresets?.length ?? 0) === 3);
  assert.ok(rentalBundle.templates.length >= 3);

  const rentalCheck = SchemaEngine.validateAttributes(
    'cat_8_rental_selfdrive',
    { rental_mode: '自驾租车', vehicle_model: '经济轿车', billing_cycle: '按天计费', deposit_policy: ['送车上门', '含全险保障'] },
    '[]',
    true,
  );
  assert.equal(rentalCheck.valid, true);

  const variants = generateSmartCopyVariants({
    categoryId: 'cat_7_carpool_car2person',
    intent: 'SUPPLY',
    price: '60',
    priceType: 'EXACT',
    priceUnit: '元/人',
    location: '清远市连山壮族瑶族自治县吉田镇',
    attributes: {
      carType: '舒适轿车',
      departure: '连山吉田',
      destination: '广州白云',
      departure_time: '明天上午08:30',
      seats: '3',
    },
  });
  assert.equal(variants.length, 3);
  assert.ok(variants[0].description.includes('连山吉田'));
  assert.ok(variants[0].description.includes('广州白云'));
  assert.ok(variants[0].description.includes('60元/人'));

  const rentalVariants = generateSmartCopyVariants({
    categoryId: 'cat_8_rental_selfdrive',
    intent: 'SUPPLY',
    price: '168',
    priceType: 'EXACT',
    priceUnit: '元/天',
    location: '清远市清城区凤城街道',
    attributes: {
      rental_mode: '自驾租车',
      vehicle_model: '舒适SUV',
      billing_cycle: '按天计费',
      deposit_policy: ['送车上门', '含全险保障'],
    },
  });
  assert.equal(rentalVariants.length, 3);
  assert.ok(rentalVariants[0].title.includes('舒适SUV'));
  assert.ok(rentalVariants[0].description.includes('168元/天'));
});
