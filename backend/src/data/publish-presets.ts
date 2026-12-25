export interface PresetCoverItem {
  id: string;
  categoryPrefix: string;
  title: string;
  subtitle: string;
  url: string;
  tags: string[];
}

export interface PublishTemplateItem {
  id: string;
  categoryPrefix: string;
  intent: 'SUPPLY' | 'DEMAND';
  label: string;
  titlePattern: string;
  descriptionTemplate: string;
  defaultPriceType: 'EXACT' | 'RANGE' | 'NEGOTIABLE' | 'FREE';
  defaultPriceUnit: string;
  recommendedAttributes: Record<string, string | string[]>;
  recommendedPresetId: string;
}

export const PUBLISH_PRESET_COVERS: PresetCoverItem[] = [
  // 1. 个人闲置
  { id: 'preset_idle_3c', categoryPrefix: 'cat_1_idle', title: '数码3C闲置', subtitle: '手机电脑 · 同城面交', url: '/assets/presets/preset_idle_3c.webp', tags: ['数码', '手机', '电脑'] },
  { id: 'preset_idle_appliance', categoryPrefix: 'cat_1_idle', title: '家电家具转让', subtitle: '个人自用 · 诚心出', url: '/assets/presets/preset_idle_appliance.webp', tags: ['家电', '家具', '闲置'] },
  { id: 'preset_idle_clothing', categoryPrefix: 'cat_1_idle', title: '服饰母婴好物', subtitle: '品质闲置 · 邻里转让', url: '/assets/presets/preset_idle_clothing.webp', tags: ['服饰', '母婴', '箱包'] },

  // 2. 家政护理
  { id: 'preset_service_cleaning', categoryPrefix: 'cat_2_service', title: '日常/深度保洁', subtitle: '专业工具 · 洁净省心', url: '/assets/presets/preset_service_cleaning.webp', tags: ['保洁', '开荒', '家政'] },
  { id: 'preset_service_appliance', categoryPrefix: 'cat_2_service', title: '家电专业清洗', subtitle: '空调油烟机 · 高温除菌', url: '/assets/presets/preset_service_appliance.webp', tags: ['空调清洗', '油烟机', '洗衣机'] },
  { id: 'preset_service_nanny', categoryPrefix: 'cat_2_service', title: '保姆月嫂育儿', subtitle: '经验丰富 · 持证上岗', url: '/assets/presets/preset_service_nanny.webp', tags: ['保姆', '月嫂', '钟点工'] },

  // 3. 便民维修
  { id: 'preset_repair_plumbing', categoryPrefix: 'cat_3_repair', title: '水电管道疏通', subtitle: '快速上门 · 明码标价', url: '/assets/presets/preset_repair_plumbing.webp', tags: ['水电', '疏通', '管道'] },
  { id: 'preset_repair_lock', categoryPrefix: 'cat_3_repair', title: '极速开锁换锁', subtitle: '公安备案 · 24小时响应', url: '/assets/presets/preset_repair_lock.webp', tags: ['开锁', '换锁', '指纹锁'] },
  { id: 'preset_repair_appliance', categoryPrefix: 'cat_3_repair', title: '家电/房屋修缮', subtitle: '老师傅精修 · 售后质保', url: '/assets/presets/preset_repair_appliance.webp', tags: ['家电维修', '防水', '补漏'] },

  // 4. 农特生鲜
  { id: 'preset_fresh_fruit', categoryPrefix: 'cat_4_fresh', title: '清远高山鲜果', subtitle: '产地现摘 · 鲜甜直达', url: '/assets/presets/preset_fresh_fruit.webp', tags: ['水果', '蔬菜', '农户直供'] },
  { id: 'preset_fresh_chicken', categoryPrefix: 'cat_4_fresh', title: '清远走地鸡/肉禽', subtitle: '农户散养 · 现宰新鲜', url: '/assets/presets/preset_fresh_chicken.webp', tags: ['清远鸡', '土鸭', '肉禽'] },
  { id: 'preset_fresh_tea', categoryPrefix: 'cat_4_fresh', title: '英德红茶/农特干货', subtitle: '清远特产 · 原产直供', url: '/assets/presets/preset_fresh_tea.webp', tags: ['英德红茶', '干货', '特产'] },

  // 5. 房屋出租
  { id: 'preset_rent_apartment', categoryPrefix: 'cat_5_rent', title: '拎包入住精装房', subtitle: '采光充足 · 随时看房', url: '/assets/presets/preset_rent_apartment.webp', tags: ['整租', '合租', '拎包入住'] },
  { id: 'preset_rent_shop', categoryPrefix: 'cat_5_rent', title: '旺铺办公/厂房', subtitle: '黄金地段 · 业态不限', url: '/assets/presets/preset_rent_shop.webp', tags: ['商铺', '写字楼', '厂房'] },
  { id: 'preset_rent_parking', categoryPrefix: 'cat_5_rent', title: '小区车位出租', subtitle: '出入便捷 · 价格实惠', url: '/assets/presets/preset_rent_parking.webp', tags: ['车位', '地下车库'] },

  // 6. 二手房产
  { id: 'preset_sale_house', categoryPrefix: 'cat_6_sale', title: '阳光优质二手房', subtitle: '产权清晰 · 诚心出售', url: '/assets/presets/preset_sale_house.webp', tags: ['二手房', '学区房', '电梯房'] },
  { id: 'preset_sale_shop', categoryPrefix: 'cat_6_sale', title: '商铺写字楼/自建房', subtitle: '核心区位 · 投资自用', url: '/assets/presets/preset_sale_shop.webp', tags: ['商铺', '自建房', '厂房'] },

  // 7. 拼车
  { id: 'preset_carpool_sedan', categoryPrefix: 'cat_7_carpool', title: '城际舒适顺风车', subtitle: '清远至周边 · 准时出发', url: '/assets/presets/preset_carpool_sedan.webp', tags: ['车找人', '顺风车', '轿车'] },
  { id: 'preset_carpool_suv', categoryPrefix: 'cat_7_carpool', title: '宽敞SUV/商务出行', subtitle: '空间充裕 · 全程高速', url: '/assets/presets/preset_carpool_suv.webp', tags: ['SUV', '商务车', '人找车'] },
  { id: 'preset_carpool_freight', categoryPrefix: 'cat_7_carpool', title: '同城货运/顺路捎物', subtitle: '安全快捷 · 门到门送达', url: '/assets/presets/preset_carpool_freight.webp', tags: ['捎物', '搬家', '货车'] },

  // 8. 租车
  { id: 'preset_rental_fleet', categoryPrefix: 'cat_8_rental', title: '自驾轿车/SUV租车', subtitle: '车况准新 · 手续简便', url: '/assets/presets/preset_rental_fleet.webp', tags: ['自驾租车', '轿车', 'SUV'] },
  { id: 'preset_rental_wedding', categoryPrefix: 'cat_8_rental', title: '婚庆车队/商务包车', subtitle: '体面大气 · 带司接送', url: '/assets/presets/preset_rental_wedding.webp', tags: ['婚车', '商务包车', '代驾'] },
  { id: 'preset_rental_truck', categoryPrefix: 'cat_8_rental', title: '货车/大巴/工程车租赁', subtitle: '长短租灵活 · 随叫随到', url: '/assets/presets/preset_rental_truck.webp', tags: ['货车租赁', '工程车', '大巴'] },

  // 9. 教育培训
  { id: 'preset_edu_driving', categoryPrefix: 'cat_9_edu', title: '驾校报名/陪练', subtitle: '教练耐心 · 拿证省心', url: '/assets/presets/preset_edu_driving.webp', tags: ['驾校', '陪练', 'C1/C2'] },
  { id: 'preset_edu_skill', categoryPrefix: 'cat_9_edu', title: '技能培训/兴趣辅导', subtitle: '小班教学 · 免费试听', url: '/assets/presets/preset_edu_skill.webp', tags: ['技能', '兴趣班', '考证'] },

  // 10. 本地生活
  { id: 'preset_life_dining', categoryPrefix: 'cat_10_life', title: '清远农庄美食', subtitle: '地道风味 · 聚餐优选', url: '/assets/presets/preset_life_dining.webp', tags: ['农庄', '清远鸡', '聚餐'] },
  { id: 'preset_life_leisure', categoryPrefix: 'cat_10_life', title: '同城休闲/便民生活', subtitle: '周末好去处 · 邻里推荐', url: '/assets/presets/preset_life_leisure.webp', tags: ['休闲', '便民', '娱乐'] },
];

export const PUBLISH_TEMPLATES: PublishTemplateItem[] = [
  // 拼车
  {
    id: 'tpl_carpool_gz',
    categoryPrefix: 'cat_7_carpool',
    intent: 'SUPPLY',
    label: '清远↔广州顺风车',
    titlePattern: '明日早班 清远至广州白云/天河 舒适顺风车余3座',
    descriptionTemplate: '【出发路线】清远市区/乡镇出发 → 广州白云/天河（沿途高速口可接送）\n【发车时间】明天上午 08:30 准时出发\n【车辆情况】5座舒适家用车，车内整洁禁烟，后备箱空间充足\n【费用说明】合理分摊油费过路费，欢迎有需要的同城老乡提前联系留座！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/人',
    recommendedAttributes: { carType: '舒适轿车', departure: '清远市区', destination: '广州白云', departure_time: '明天 08:30', seats: '3', tripFeatures: ['全程高速', '禁烟车厢'] },
    recommendedPresetId: 'preset_carpool_sedan',
  },
  {
    id: 'tpl_carpool_hsr',
    categoryPrefix: 'cat_7_carpool',
    intent: 'SUPPLY',
    label: '乡镇↔高铁站接送',
    titlePattern: '顺路直达清远高铁站/长隆 门到门接送',
    descriptionTemplate: '【出行方向】本地乡镇直达清远高铁站 / 市区\n【发车时间】时间灵活可微调，不绕路不拼太多人\n【行李空间】SUV 大后备箱，可放多个大号行李箱\n【联系方式】点击下方电话或微聊确认上车地点。',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/人',
    recommendedAttributes: { carType: 'SUV/越野', departure: '本地乡镇', destination: '清远高铁站', departure_time: '今天下午 14:00', seats: '3', tripFeatures: ['门到门接送', '大后备箱'] },
    recommendedPresetId: 'preset_carpool_suv',
  },
  {
    id: 'tpl_carpool_passenger',
    categoryPrefix: 'cat_7_carpool',
    intent: 'DEMAND',
    label: '乘客急寻顺风车',
    titlePattern: '【人找车】求拼顺风车 1人无大行李 随时可走',
    descriptionTemplate: '【乘车人数】1-2人，随身仅背包，无大件行李\n【出发地点】清远本地（可配合车主就近上车）\n【目的地点】请注明目的地\n【期望时间】今天/明天出发均可，守时好沟通，有顺路车主请联系！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/人',
    recommendedAttributes: { carType: '舒适轿车', departure: '清远本地', destination: '清远市区', departure_time: '明天上午', seats: '1', tripFeatures: ['全程高速'] },
    recommendedPresetId: 'preset_carpool_sedan',
  },
  {
    id: 'tpl_carpool_freight',
    categoryPrefix: 'cat_7_carpool',
    intent: 'SUPPLY',
    label: '顺路捎物/小货车',
    titlePattern: '清远同城顺路捎带行李/包裹 门到门安全直达',
    descriptionTemplate: '【捎带范围】急件、土特产、家电小件、搬家行李均可\n【服务优势】专车直达不中转，当面交接安全放心\n【收费标准】按件/按距离实惠计费，欢迎来电询价。',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/次',
    recommendedAttributes: { carType: '小货车/卡车', departure: '清远本地', destination: '周边乡镇/市区', departure_time: '每日发车', seats: '1', tripFeatures: ['门到门接送', '大后备箱'] },
    recommendedPresetId: 'preset_carpool_freight',
  },

  // 家政护理
  {
    id: 'tpl_service_daily',
    categoryPrefix: 'cat_2_service',
    intent: 'SUPPLY',
    label: '家庭日常/深度保洁',
    titlePattern: '本地专业保洁阿姨上门 日常打扫/开荒深度保洁',
    descriptionTemplate: '【服务内容】全屋除尘、厨房重油污清洗、卫生间除垢、玻璃擦洗\n【服务优势】自带专业清洁工具与环保清洁剂，细致不敷衍\n【预约方式】清远同城提前预约准时上门，满意再付款！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/小时',
    recommendedAttributes: { service_type: '上门服务', billing: '按小时', serviceScope: ['自带工具', '专业消毒'] },
    recommendedPresetId: 'preset_service_cleaning',
  },
  {
    id: 'tpl_service_appliance',
    categoryPrefix: 'cat_2_service',
    intent: 'SUPPLY',
    label: '空调/油烟机清洗',
    titlePattern: '高温蒸汽精洗空调/油烟机/洗衣机 拆洗除菌',
    descriptionTemplate: '【清洗项目】挂机/柜机空调、抽油烟机、波轮/滚筒洗衣机、热水器\n【服务保障】全程接水防护不弄脏墙面，洗完立测制冷与风量\n【优惠活动】多台同时清洗享邻里优惠价！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/台',
    recommendedAttributes: { service_type: '上门服务', billing: '按次', serviceScope: ['自带工具', '专业消毒', '损坏包赔'] },
    recommendedPresetId: 'preset_service_appliance',
  },
  {
    id: 'tpl_service_need',
    categoryPrefix: 'cat_2_service',
    intent: 'DEMAND',
    label: '诚聘钟点工/保姆',
    titlePattern: '【急找阿姨】诚聘靠谱钟点工/做饭保洁阿姨',
    descriptionTemplate: '【工作内容】负责家里日常卫生打扫与做晚饭（家庭人口简单）\n【要求】本地人优先，爱干净、做饭合口味、有耐心\n【待遇】薪资按小时或按月结算均可面议，长期稳定！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/月',
    recommendedAttributes: { service_type: '上门服务', billing: '按月' },
    recommendedPresetId: 'preset_service_nanny',
  },

  // 便民维修
  {
    id: 'tpl_repair_plumbing',
    categoryPrefix: 'cat_3_repair',
    intent: 'SUPPLY',
    label: '水电疏通急修',
    titlePattern: '本地水电老师傅 30分钟上门 疏通下水道/修漏水电路',
    descriptionTemplate: '【主营项目】马桶地漏疏通、水管漏水暗管测漏、水龙头更换、电路跳闸排查\n【郑重承诺】先报价后施工，绝无隐形加价，修不好不收费\n【服务区域】清远全区县乡镇就近派单快速到达！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/次',
    recommendedAttributes: { repair_scope: '疏通管道、水电维修、换龙头开关', door_fee: '免费上门', guarantee: ['30分钟上门', '修不好不收费', '明码标价'] },
    recommendedPresetId: 'preset_repair_plumbing',
  },
  {
    id: 'tpl_repair_lock',
    categoryPrefix: 'cat_3_repair',
    intent: 'SUPPLY',
    label: '24小时极速开锁',
    titlePattern: '公安备案24小时极速开锁 换C级锁芯/安装指纹锁',
    descriptionTemplate: '【服务范围】防盗门无损开启、汽车开锁、保险柜、更换超C级防盗锁芯、指纹密码锁安装\n【安全保障】持证上门，核验身份，安全可靠！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/次',
    recommendedAttributes: { repair_scope: '无损开锁、更换C级锁芯、智能锁安装', door_fee: '收费上门(维修抵扣)', guarantee: ['30分钟上门', '质保90天', '明码标价'] },
    recommendedPresetId: 'preset_repair_lock',
  },
  {
    id: 'tpl_repair_need',
    categoryPrefix: 'cat_3_repair',
    intent: 'DEMAND',
    label: '家里急寻维修师傅',
    titlePattern: '【急修求助】家里家电/水电故障 寻附近靠谱师傅上门',
    descriptionTemplate: '【故障现象】请简述故障情况（如空调不制冷/洗手盆漏水/灯具不亮）\n【上门时间】今天下班后或周末全天在家\n【说明】请有经验的本地师傅联系报价。',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/次',
    recommendedAttributes: { repair_scope: '上门检修排查故障', door_fee: '免费上门' },
    recommendedPresetId: 'preset_repair_appliance',
  },

  // 农特生鲜
  {
    id: 'tpl_fresh_chicken',
    categoryPrefix: 'cat_4_fresh',
    intent: 'SUPPLY',
    label: '农户散养清远鸡',
    titlePattern: '自家果园散养清远走地鸡 现点现宰 肉质鲜甜',
    descriptionTemplate: '【养殖方式】山林果园散养180天以上，纯五谷杂粮喂养\n【重量规格】每只约 2.5~3.2 斤，可代宰杀清洗干净\n【配送方式】清远同城可送货上门或自提，吃过都说正宗！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/只',
    recommendedAttributes: { origin: '清远本地农户自家山场散养', spec: '约 2.8 斤/只', delivery: ['同城配送', '支持自提'] },
    recommendedPresetId: 'preset_fresh_chicken',
  },
  {
    id: 'tpl_fresh_fruit',
    categoryPrefix: 'cat_4_fresh',
    intent: 'SUPPLY',
    label: '现摘高山时令鲜果',
    titlePattern: '今日现摘清远高山鲜果 农家直供 甜度高不打蜡',
    descriptionTemplate: '【产地直供】自家果园清晨现摘，新鲜饱满\n【参考规格】5斤/10斤礼盒或散装均可，足斤足两\n【售后保障】同城当日送达，如有坏果拍照包赔！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/斤',
    recommendedAttributes: { origin: '清远本地果园直供', spec: '5斤/箱起', delivery: ['当日现摘', '同城配送', '坏果包赔'] },
    recommendedPresetId: 'preset_fresh_fruit',
  },
  {
    id: 'tpl_fresh_tea',
    categoryPrefix: 'cat_4_fresh',
    intent: 'SUPPLY',
    label: '英德红茶/山货干货',
    titlePattern: '正宗英德红茶英红九号/高山农家干货 礼盒自饮皆宜',
    descriptionTemplate: '【产品特色】茶汤金黄透亮、花果香浓郁耐泡 / 农家自然晒干无硫熏\n【支持试喝】同城老乡欢迎品鉴选购，送礼体面实惠！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/盒',
    recommendedAttributes: { origin: '清远英德原产地直供', spec: '250g/罐', delivery: ['支持自提', '同城配送'] },
    recommendedPresetId: 'preset_fresh_tea',
  },

  // 房屋出租
  {
    id: 'tpl_rent_owner',
    categoryPrefix: 'cat_5_rent',
    intent: 'SUPPLY',
    label: '房东直租精装房',
    titlePattern: '房东直租 无中介费 精装家电齐全 拎包入住',
    descriptionTemplate: '【房源概况】户型方正采光极佳，南北通透，小区安静安全\n【家私家电】空调、热水器、洗衣机、冰箱、床和衣柜齐全\n【周边配套】近菜市场、学校与公交站，生活出行方便\n【看房联系】本人房东直租无中介费，随时可约看房！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/月',
    recommendedAttributes: { layout: '2室1厅', area: '78', payment_method: '押二付一', facilities: ['空调', '热水器', '洗衣机', '冰箱', '可做饭'] },
    recommendedPresetId: 'preset_rent_apartment',
  },
  {
    id: 'tpl_rent_shop',
    categoryPrefix: 'cat_5_rent',
    intent: 'SUPPLY',
    label: '临街旺铺/办公招租',
    titlePattern: '临街黄金地段旺铺直租 人流量大 适合多种业态',
    descriptionTemplate: '【铺面优势】临主干道门头宽敞显眼，停车方便，水电齐全\n【适合行业】餐饮、便利店、美容美发、快递驿站、办公工作室等\n【租金面议】诚心出租，欢迎老板实地考察详谈！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/月',
    recommendedAttributes: { layout: '商铺/厂房', area: '60', payment_method: '押二付一', facilities: ['停车位'] },
    recommendedPresetId: 'preset_rent_shop',
  },
  {
    id: 'tpl_rent_seek',
    categoryPrefix: 'cat_5_rent',
    intent: 'DEMAND',
    label: '个人诚心求租',
    titlePattern: '【求租】个人上班族诚心求租 1-2房 爱惜房屋长租',
    descriptionTemplate: '【求租需求】个人/小家庭自住，干净整洁无不良嗜好，计划长租一年以上\n【期望条件】带空调热水器，采光好，有电梯或低楼层优先\n【预算范围】欢迎房东直接联系！',
    defaultPriceType: 'RANGE',
    defaultPriceUnit: '元/月',
    recommendedAttributes: { layout: '1室1厅', area: '50', payment_method: '押一付一', facilities: ['空调', '热水器', '宽带'] },
    recommendedPresetId: 'preset_rent_apartment',
  },

  // 二手房产
  {
    id: 'tpl_sale_owner',
    categoryPrefix: 'cat_6_sale',
    intent: 'SUPPLY',
    label: '业主诚心急售住宅',
    titlePattern: '业主直售 南北通透精装三房 满五唯一 拎包入住',
    descriptionTemplate: '【核心卖点】自住保养极好，采光无遮挡，证齐可按揭\n【周边配套】近优质学校、公园与商超，小区绿化高物业负责\n【出售原因】家庭置换诚心出售，看中价格可小谈！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '万元',
    recommendedAttributes: { layout: '3室2厅', area: '108', property_years: '70年住宅', decoration: '精装' },
    recommendedPresetId: 'preset_sale_house',
  },
  {
    id: 'tpl_sale_seek',
    categoryPrefix: 'cat_6_sale',
    intent: 'DEMAND',
    label: '诚心求购二手房',
    titlePattern: '【求购】自住刚需诚心求购清远优质3房 资金已备好',
    descriptionTemplate: '【购房意向】刚需自住，偏好电梯中高层、采光好、产权清晰的住宅\n【说明】有诚意出售的业主欢迎发资料与报价详聊！',
    defaultPriceType: 'RANGE',
    defaultPriceUnit: '万元',
    recommendedAttributes: { layout: '3室2厅', area: '100', property_years: '70年住宅', decoration: '精装' },
    recommendedPresetId: 'preset_sale_house',
  },

  // 租车
  {
    id: 'tpl_rental_selfdrive',
    categoryPrefix: 'cat_8_rental',
    intent: 'SUPPLY',
    label: '同城自驾租车',
    titlePattern: '清远本地自驾租车 经济轿车/SUV准新车 手续简便送车上门',
    descriptionTemplate: '【可租车型】朗逸/卡罗拉/凯美瑞/CR-V 等多款家用轿车与 SUV 可选\n【车况保障】定期4S店保养、含全险、车内整洁无异味\n【租车说明】支持按天/按周/按月长短租，清远本地送车上门或门店自取，欢迎来电询价！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/天',
    recommendedAttributes: { rental_mode: '自驾租车', vehicle_model: '经济轿车', billing_cycle: '按天计费', deposit_policy: ['送车上门', '含全险保障', '车况准新'] },
    recommendedPresetId: 'preset_rental_fleet',
  },
  {
    id: 'tpl_rental_charter',
    categoryPrefix: 'cat_8_rental',
    intent: 'SUPPLY',
    label: '商务代驾/婚庆包车',
    titlePattern: '清远7座商务MPV/婚庆车队包车 经验老司机准时接送',
    descriptionTemplate: '【服务项目】商务接待、机场高铁站包车接送、乡镇婚庆头车/车队、旅游包车\n【车辆与司机】车型体面大气，熟悉清远及珠三角路线，准时守约\n【计费方式】按趟或按天包干明码标价，提前预约享优惠！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/趟',
    recommendedAttributes: { rental_mode: '带司机包车', vehicle_model: '商务7座MPV', billing_cycle: '按趟/包干', deposit_policy: ['含全险保障', '手续简便'] },
    recommendedPresetId: 'preset_rental_wedding',
  },
  {
    id: 'tpl_rental_seek',
    categoryPrefix: 'cat_8_rental',
    intent: 'DEMAND',
    label: '个人/企业求租车辆',
    titlePattern: '【求租车】诚心求租舒适SUV/轿车自驾 证件齐全爱惜车辆',
    descriptionTemplate: '【用车需求】个人自驾出行/返乡探亲，预计租用 3-7 天\n【资质说明】本地常住驾龄丰富，爱惜车辆、按时归还\n【联系报价】有合适车源的本地车主或车行欢迎报价详聊！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/天',
    recommendedAttributes: { rental_mode: '自驾租车', vehicle_model: '舒适SUV', billing_cycle: '按天计费' },
    recommendedPresetId: 'preset_rental_fleet',
  },

  // 个人闲置
  {
    id: 'tpl_idle_sell',
    categoryPrefix: 'cat_1_idle',
    intent: 'SUPPLY',
    label: '个人自用闲置转让',
    titlePattern: '个人自用95新闲置好物 功能完好无暗病 同城面交',
    descriptionTemplate: '【物品状态】个人一手自用，成色很新，功能全部正常无拆修\n【转手原因】换新款/搬家闲置不用，低价转给有缘邻里\n【交易方式】支持清远同城当面验货交易，诚心要可小刀！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元',
    recommendedAttributes: { condition: '95新', trade_method: '同城面交', highlights: ['个人自用', '支持验货', '可小刀'] },
    recommendedPresetId: 'preset_idle_3c',
  },
  {
    id: 'tpl_idle_buy',
    categoryPrefix: 'cat_1_idle',
    intent: 'DEMAND',
    label: '同城高价求购闲置',
    titlePattern: '【同城求购】诚心收一台成色好的自用闲置 价格合适马上自提',
    descriptionTemplate: '【求购物品】请写明想买的物品型号/规格\n【成色要求】功能完好无大磕碰即可\n【交接方式】同城可上门自提，有闲置出手的朋友欢迎带价联系！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元',
    recommendedAttributes: { condition: '9成新', trade_method: '自提' },
    recommendedPresetId: 'preset_idle_appliance',
  },
  {
    id: 'tpl_idle_free',
    categoryPrefix: 'cat_1_idle',
    intent: 'SUPPLY',
    label: '邻里免费赠送',
    titlePattern: '【免费送】家里闲置完好物品免费送给有需要的邻里自提',
    descriptionTemplate: '【物品说明】九成新干净完好，留着占地方，免费送给有需要的朋友\n【领取方式】清远本地预约时间上门自提，先到先得！',
    defaultPriceType: 'FREE',
    defaultPriceUnit: '元',
    recommendedAttributes: { condition: '9成新', trade_method: '自提', highlights: ['个人自用'] },
    recommendedPresetId: 'preset_idle_clothing',
  },

  // 教育培训
  {
    id: 'tpl_edu_driving',
    categoryPrefix: 'cat_9_edu',
    intent: 'SUPPLY',
    label: '驾校报名/一对一陪练',
    titlePattern: '清远本地正规驾校C1/C2报名 费用透明拿证快/新手陪练',
    descriptionTemplate: '【开设班型】C1手动挡 / C2自动挡 / 拿证新手上路陪练\n【教学承诺】教练耐心不骂人、不吃拿卡要、练车时间灵活接送\n【咨询福利】同城报名立享优惠，支持先实地参观练车场！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/期',
    recommendedAttributes: { target_group: '驾校考证', class_mode: '一对一', features: ['随到随学', '本地口碑'] },
    recommendedPresetId: 'preset_edu_driving',
  },
  {
    id: 'tpl_edu_skill',
    categoryPrefix: 'cat_9_edu',
    intent: 'SUPPLY',
    label: '兴趣班/职业技能',
    titlePattern: '精品小班兴趣/技能培训 免费预约试听课',
    descriptionTemplate: '【课程介绍】专业师资手把手教学，零基础也能快速上手\n【开课时间】周末班 / 晚班 / 随到随学可选\n【试听福利】现在咨询即可免费预约体验课一节！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/节',
    recommendedAttributes: { target_group: '幼儿/小学', class_mode: '线下小班', features: ['免费试听', '小班教学'] },
    recommendedPresetId: 'preset_edu_skill',
  },

  // 本地生活
  {
    id: 'tpl_life_dining',
    categoryPrefix: 'cat_10_life',
    intent: 'SUPPLY',
    label: '本地农庄/特色美食',
    titlePattern: '清远地道农庄招牌菜 现点现做 免费停车包间可订',
    descriptionTemplate: '【招牌推荐】正宗清远走地鸡、山水豆腐、时令山野菜、农家特色煲\n【环境设施】宽敞大院免费停车，设有温馨包间，适合家庭聚餐/团建\n【营业时间】每日 10:00 - 22:00，欢迎提前预订留位！',
    defaultPriceType: 'EXACT',
    defaultPriceUnit: '元/人',
    recommendedAttributes: { business_hours: '10:00-22:00', highlights: ['免费停车', '农家风味', '包间可订'] },
    recommendedPresetId: 'preset_life_dining',
  },
  {
    id: 'tpl_life_leisure',
    categoryPrefix: 'cat_10_life',
    intent: 'SUPPLY',
    label: '同城便民/休闲好去处',
    titlePattern: '清远周末休闲好去处 环境舒适 邻里团建聚会优选',
    descriptionTemplate: '【服务亮点】环境整洁雅致，服务热情，价格亲民透明无隐形消费\n【欢迎到店】导航直达停车方便，同城老乡进店享专属优惠！',
    defaultPriceType: 'NEGOTIABLE',
    defaultPriceUnit: '元/次',
    recommendedAttributes: { business_hours: '09:00-22:00', highlights: ['免费停车', '亲子友好'] },
    recommendedPresetId: 'preset_life_leisure',
  },
];

export function resolveCategoryPrefix(categoryId?: string): string {
  if (!categoryId) return '';
  const prefixes = [
    'cat_1_idle',
    'cat_2_service',
    'cat_3_repair',
    'cat_4_fresh',
    'cat_5_rent',
    'cat_6_sale',
    'cat_7_carpool',
    'cat_8_rental',
    'cat_9_edu',
    'cat_10_life',
  ];
  for (const p of prefixes) {
    if (categoryId === p || categoryId.startsWith(`${p}_`)) return p;
  }
  return '';
}

export function getPresetsAndTemplates(categoryId?: string) {
  const prefix = resolveCategoryPrefix(categoryId);
  if (!prefix) {
    return {
      presets: PUBLISH_PRESET_COVERS,
      templates: PUBLISH_TEMPLATES,
    };
  }
  const matchedPresets = PUBLISH_PRESET_COVERS.filter((p) => p.categoryPrefix === prefix);
  const otherPresets = PUBLISH_PRESET_COVERS.filter((p) => p.categoryPrefix !== prefix);
  const matchedTemplates = PUBLISH_TEMPLATES.filter((t) => t.categoryPrefix === prefix);
  return {
    presets: [...matchedPresets, ...otherPresets],
    categoryPresets: matchedPresets,
    templates: matchedTemplates,
  };
}
