import 'dotenv/config';
import { prisma } from '../src/lib/prisma.js';
import { BUILTIN_SENSITIVE_WORDS } from '../src/services/dfa.js';
import { SchemaEngine } from '../src/services/schema_engine.js';
import { listCommercialSkus, splitCoinPackage } from '../src/services/payment.js';

const categoryTreeSeed = [
  {
    id: 'cat_1_idle',
    name: '个人闲置',
    iconUrl: '/assets/icons/3d_flat_digital.png',
    sortOrder: 1,
    isHot: true,
    children: [
      { id: 'cat_1_idle_3c', name: '数码3C', iconUrl: '/assets/icons/3d_flat_digital.png' },
      { id: 'cat_1_idle_clothing', name: '服饰箱包', iconUrl: '/assets/icons/3d_flat_clothing.png' },
      { id: 'cat_1_idle_appliance', name: '家电家具', iconUrl: '/assets/icons/3d_flat_appliance.png' },
      { id: 'cat_1_idle_baby', name: '母婴儿童', iconUrl: '/assets/icons/3d_flat_maternal.png' },
      { id: 'cat_1_idle_other', name: '其他闲置', iconUrl: '/assets/icons/3d_flat_secondhand.png' },
    ],
  },
  {
    id: 'cat_2_service',
    name: '家政护理',
    iconUrl: '/assets/icons/3d_flat_cleaning.png',
    sortOrder: 2,
    isHot: true,
    children: [
      { id: 'cat_2_service_daily', name: '日常保洁', iconUrl: '/assets/icons/3d_flat_service_daily.png' },
      { id: 'cat_2_service_deep', name: '深度保洁', iconUrl: '/assets/icons/3d_flat_cleaning.png' },
      { id: 'cat_2_service_appliance', name: '家电清洗', iconUrl: '/assets/icons/3d_flat_service_appliance.png' },
      { id: 'cat_2_service_nanny', name: '保姆钟点工', iconUrl: '/assets/icons/3d_flat_service_nanny.png' },
      { id: 'cat_2_service_maternity', name: '月嫂育儿', iconUrl: '/assets/icons/3d_flat_service_maternity.png' },
    ],
  },
  {
    id: 'cat_3_repair',
    name: '便民维修',
    iconUrl: '/assets/icons/3d_flat_main_electrical.png',
    sortOrder: 3,
    isHot: true,
    children: [
      { id: 'cat_3_repair_plumbing', name: '水电管道', iconUrl: '/assets/icons/3d_flat_main_pipe.png' },
      { id: 'cat_3_repair_lock', name: '开锁换锁', iconUrl: '/assets/icons/3d_flat_main_lock.png' },
      { id: 'cat_3_repair_appliance', name: '家电维修', iconUrl: '/assets/icons/3d_flat_main_appliance.png' },
      { id: 'cat_3_repair_house', name: '房屋修缮', iconUrl: '/assets/icons/3d_flat_main_waterproof.png' },
    ],
  },
  {
    id: 'cat_4_fresh',
    name: '农特生鲜',
    iconUrl: '/assets/icons/3d_flat_fresh_food.png',
    sortOrder: 4,
    isHot: false,
    children: [
      { id: 'cat_4_fresh_fruit', name: '清远鲜果', iconUrl: '/assets/icons/3d_flat_veg_fresh.png' },
      { id: 'cat_4_fresh_veg', name: '时令蔬菜', iconUrl: '/assets/icons/3d_flat_produce.png' },
      { id: 'cat_4_fresh_meat', name: '清远鸡/肉禽', iconUrl: '/assets/icons/3d_flat_veg_meat.png' },
      { id: 'cat_4_fresh_tea', name: '英德红茶/干货', iconUrl: '/assets/icons/3d_flat_veg_grocery.png' },
    ],
  },
  {
    id: 'cat_5_rent',
    name: '房屋出租',
    iconUrl: '/assets/icons/3d_flat_house_rent.png',
    sortOrder: 5,
    isHot: true,
    children: [
      { id: 'cat_5_rent_share', name: '整租合租', iconUrl: '/assets/icons/3d_flat_house_rent.png' },
      { id: 'cat_5_rent_office', name: '商铺办公', iconUrl: '/assets/icons/3d_flat_house_shop.png' },
      { id: 'cat_5_rent_warehouse', name: '厂房仓库', iconUrl: '/assets/icons/3d_flat_house_factory.png' },
      { id: 'cat_5_rent_parking', name: '车位出租', iconUrl: '/assets/icons/3d_flat_housing.png' },
    ],
  },
  {
    id: 'cat_6_sale',
    name: '二手房产',
    iconUrl: '/assets/icons/3d_flat_house_sale.png',
    sortOrder: 6,
    isHot: true,
    children: [
      { id: 'cat_6_sale_secondhand', name: '二手住宅', iconUrl: '/assets/icons/3d_flat_house_sale.png' },
      { id: 'cat_6_sale_office', name: '商铺写字楼', iconUrl: '/assets/icons/3d_flat_house_shop.png' },
      { id: 'cat_6_sale_land', name: '自建房/厂房', iconUrl: '/assets/icons/3d_flat_house_factory.png' },
    ],
  },
  {
    id: 'cat_7_carpool',
    name: '拼车',
    iconUrl: '/assets/icons/3d_flat_car_carpool_person.png',
    sortOrder: 7,
    isHot: true,
    children: [
      { id: 'cat_7_carpool_car2person', name: '车找人', iconUrl: '/assets/icons/3d_flat_car_carpool_person.png' },
      { id: 'cat_7_carpool_person2car', name: '人找车', iconUrl: '/assets/icons/3d_flat_car_suv.png' },
      { id: 'cat_7_carpool_intercity', name: '跨城顺风车', iconUrl: '/assets/icons/3d_flat_car_luxury.png' },
      { id: 'cat_7_carpool_freight', name: '顺路捎物', iconUrl: '/assets/icons/3d_flat_car_truck.png' },
    ],
  },
  {
    id: 'cat_8_rental',
    name: '租车',
    iconUrl: '/assets/icons/3d_flat_car_rental.png',
    sortOrder: 8,
    isHot: true,
    children: [
      { id: 'cat_8_rental_selfdrive', name: '自驾租车', iconUrl: '/assets/icons/3d_flat_car_rental.png' },
      { id: 'cat_8_rental_chauffeur', name: '代驾包车', iconUrl: '/assets/icons/3d_flat_car_bus.png' },
      { id: 'cat_8_rental_wedding', name: '婚庆租车', iconUrl: '/assets/icons/3d_flat_car_luxury.png' },
      { id: 'cat_8_rental_commercial', name: '货车/工程车', iconUrl: '/assets/icons/3d_flat_car_truck.png' },
    ],
  },
  {
    id: 'cat_9_edu',
    name: '教育培训',
    iconUrl: '/assets/icons/3d_flat_education.png',
    sortOrder: 9,
    isHot: false,
    children: [
      { id: 'cat_9_edu_driving', name: '驾校陪练', iconUrl: '/assets/icons/3d_flat_car_suv.png' },
      { id: 'cat_9_edu_skill', name: '职业技能', iconUrl: '/assets/icons/3d_flat_education.png' },
      { id: 'cat_9_edu_arts', name: '兴趣特长', iconUrl: '/assets/icons/3d_flat_sports.png' },
    ],
  },
  {
    id: 'cat_10_life',
    name: '本地生活',
    iconUrl: '/assets/icons/3d_flat_dining.png',
    sortOrder: 10,
    isHot: false,
    children: [
      { id: 'cat_10_life_dining', name: '农庄美食', iconUrl: '/assets/icons/3d_flat_dining.png' },
      { id: 'cat_10_life_leisure', name: '休闲娱乐', iconUrl: '/assets/icons/3d_flat_entertainment.png' },
      { id: 'cat_10_life_other', name: '同城便民', iconUrl: '/assets/icons/3d_flat_others.png' },
    ],
  },
];

async function main() {
  console.log('[Seed] Cleaning obsolete cat_8_job categories if present...');
  await prisma.category.deleteMany({
    where: {
      OR: [{ id: 'cat_8_job' }, { id: { startsWith: 'cat_8_job_' } }, { parentId: 'cat_8_job' }],
    },
  });

  console.log('[Seed] Initializing Qingyuan Life V2 categories & dynamic schemas...');
  for (const parent of categoryTreeSeed) {
    const parentSchema = JSON.stringify(SchemaEngine.getSchema(parent.id));
    await prisma.category.upsert({
      where: { id: parent.id },
      create: {
        id: parent.id,
        name: parent.name,
        iconUrl: parent.iconUrl,
        sortOrder: parent.sortOrder,
        isLeaf: false,
        isActive: true,
        isHot: parent.isHot,
        attributeSchema: parentSchema,
      },
      update: {
        name: parent.name,
        iconUrl: parent.iconUrl,
        sortOrder: parent.sortOrder,
        isHot: parent.isHot,
        attributeSchema: parentSchema,
      },
    });

    for (let i = 0; i < parent.children.length; i++) {
      const child = parent.children[i];
      const childSchema = JSON.stringify(SchemaEngine.getSchema(child.id));
      await prisma.category.upsert({
        where: { id: child.id },
        create: {
          id: child.id,
          name: child.name,
          iconUrl: child.iconUrl,
          parentId: parent.id,
          sortOrder: i + 1,
          isLeaf: true,
          isActive: true,
          attributeSchema: childSchema,
        },
        update: {
          name: child.name,
          iconUrl: child.iconUrl,
          parentId: parent.id,
          sortOrder: i + 1,
          isLeaf: true,
          attributeSchema: childSchema,
        },
      });
    }
  }

  console.log('[Seed] Initializing commercial coin packages...');
  const coinSkus = listCommercialSkus().filter((s) => s.orderType === 'COIN_RECHARGE');
  for (const sku of coinSkus) {
    const split = splitCoinPackage(sku.priceCents, sku.coinsGrant ?? 0);
    await prisma.rechargePackage.upsert({
      where: { skuCode: sku.skuCode },
      create: {
        skuCode: sku.skuCode,
        name: sku.name,
        priceCents: sku.priceCents,
        coinsAmount: split.baseCoins,
        bonusCoins: split.bonusCoins,
        isActive: true,
      },
      update: {
        name: sku.name,
        priceCents: sku.priceCents,
        coinsAmount: split.baseCoins,
        bonusCoins: split.bonusCoins,
        isActive: true,
      },
    });
  }

  console.log('[Seed] Initializing baseline sensitive word dictionary...');
  for (const w of BUILTIN_SENSITIVE_WORDS) {
    await prisma.sensitiveWord.upsert({
      where: { word: w.word },
      create: w,
      update: { category: w.category, level: w.level },
    });
  }

  console.log('[Seed] Initializing default system configs...');
  const defaultConfigs: Array<[string, string]> = [
    ['merchant_wechat_qr_name', '清远同城官方收款商户'],
    [
      'merchant_wechat_qr_note',
      '请使用微信扫描上方二维码完成付款，并在微信转账备注填写订单 6 位核对码；付款后点击“我已完成付款”，收款核实后立即为您开通会员！',
    ],
  ];
  for (const [key, value] of defaultConfigs) {
    await prisma.systemConfig.upsert({
      where: { key },
      create: { key, value },
      update: {},
    });
  }

  console.log('[Seed] Done.');
}

main()
  .catch((err) => {
    console.error('[Seed] Error:', err);
    process.exit(1);
  })
  .finally(() => prisma.$disconnect());
