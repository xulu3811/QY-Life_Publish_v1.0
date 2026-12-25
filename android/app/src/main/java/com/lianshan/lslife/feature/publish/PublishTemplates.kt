package com.qingyuan.lslife.feature.publish

import com.qingyuan.lslife.core.network.PresetCoverItem
import com.qingyuan.lslife.core.network.PublishTemplateItem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class PublishCategoryMeta(
    val prefix: String,
    val displayName: String,
    val supplyLabel: String,
    val demandLabel: String,
    val titleHintSupply: String,
    val titleHintDemand: String,
    val descHintSupply: String,
    val descHintDemand: String,
    val defaultPriceUnit: String,
    val priceFieldLabel: String,
)

private val CATEGORY_PREFIXES = listOf(
    "cat_1_idle",
    "cat_2_service",
    "cat_3_repair",
    "cat_4_fresh",
    "cat_5_rent",
    "cat_6_sale",
    "cat_7_carpool",
    "cat_8_rental",
    "cat_9_edu",
    "cat_10_life",
)

fun resolveCategoryPrefix(categoryId: String?): String {
    val raw = categoryId?.trim()?.lowercase().orEmpty()
    if (raw.isEmpty()) return ""
    for (p in CATEGORY_PREFIXES) {
        if (raw == p || raw.startsWith("${p}_")) return p
    }
    return ""
}

val CATEGORY_META_MAP: Map<String, PublishCategoryMeta> = listOf(
    PublishCategoryMeta(
        prefix = "cat_1_idle",
        displayName = "个人闲置",
        supplyLabel = "我来转让",
        demandLabel = "同城求购",
        titleHintSupply = "例：95新折叠自行车 / 自用手机诚心出",
        titleHintDemand = "例：求购一台成色好的家用冰箱/电动车",
        descHintSupply = "说明物品成色、入手时间、功能状态、转手原因与清远自提/面交方式...",
        descHintDemand = "说明想求购的型号规格、期望成色、心理预算与交接地点...",
        defaultPriceUnit = "元",
        priceFieldLabel = "转让/预算价",
    ),
    PublishCategoryMeta(
        prefix = "cat_2_service",
        displayName = "家政护理",
        supplyLabel = "提供服务",
        demandLabel = "预约找阿姨",
        titleHintSupply = "例：清远本地保洁阿姨上门 / 空调深度清洗",
        titleHintDemand = "例：急聘靠谱做饭保洁钟点工阿姨",
        descHintSupply = "介绍服务项目、清洁工具、收费标准、服务区域及预约说明...",
        descHintDemand = "说明家庭面积/工作内容、上门时段要求与期望待遇...",
        defaultPriceUnit = "元/次",
        priceFieldLabel = "服务参考价",
    ),
    PublishCategoryMeta(
        prefix = "cat_3_repair",
        displayName = "便民维修",
        supplyLabel = "师傅接单",
        demandLabel = "家里急修求助",
        titleHintSupply = "例：本地水电老师傅 30分钟上门 疏通/开锁/家电维修",
        titleHintDemand = "例：家里水管漏水/空调不制冷，寻附近师傅上门",
        descHintSupply = "说明擅长维修项目、上门范围、报价透明承诺及质保说明...",
        descHintDemand = "简述设备故障现象、所在乡镇/小区及方便上门的时间...",
        defaultPriceUnit = "元/次",
        priceFieldLabel = "检修/参考价",
    ),
    PublishCategoryMeta(
        prefix = "cat_4_fresh",
        displayName = "农特生鲜",
        supplyLabel = "产地供应",
        demandLabel = "生鲜求购",
        titleHintSupply = "例：自家散养清远走地鸡 / 今日现摘高山鲜果",
        titleHintDemand = "例：求购清远本地农家土鸡/英德红茶/山货",
        descHintSupply = "描述产地来源、种植/养殖方式、参考重量规格与自提/同城配送说明...",
        descHintDemand = "说明采购品类、数量规格、期望交付时间及价格预算...",
        defaultPriceUnit = "元/斤",
        priceFieldLabel = "参考单价",
    ),
    PublishCategoryMeta(
        prefix = "cat_5_rent",
        displayName = "房屋出租",
        supplyLabel = "房东/中介出租",
        demandLabel = "个人求租",
        titleHintSupply = "例：房东直租 精装2室1厅 家电齐全 拎包入住",
        titleHintDemand = "例：上班族求租凤城/小市 1-2房 长租爱惜房",
        descHintSupply = "介绍小区/乡镇位置、楼层采光、家电配套、周边交通及看房时间...",
        descHintDemand = "说明租住人数、意向片区、户型配套需求及预计入住时间...",
        defaultPriceUnit = "元/月",
        priceFieldLabel = "月租金",
    ),
    PublishCategoryMeta(
        prefix = "cat_6_sale",
        displayName = "二手房产",
        supplyLabel = "房源出售",
        demandLabel = "诚心求购",
        titleHintSupply = "例：业主直售 南北通透精装3房 产权清晰随时看房",
        titleHintDemand = "例：刚需自住求购清远电梯三房 预算到位",
        descHintSupply = "介绍楼盘位置、采光朝向、装修保养、学位交通配套与出售原因...",
        descHintDemand = "说明目标片区、户型楼层偏好、是否按揭及购房预算范围...",
        defaultPriceUnit = "万元",
        priceFieldLabel = "总价/预算",
    ),
    PublishCategoryMeta(
        prefix = "cat_7_carpool",
        displayName = "拼车",
        supplyLabel = "车找人 / 车主",
        demandLabel = "人找车 / 乘客",
        titleHintSupply = "例：明日08:30 连山至广州白云 舒适轿车余3座",
        titleHintDemand = "例：求拼明天上午回清远市区顺风车 1人无大行李",
        descHintSupply = "写明出发地、途径点、目的地、发车时间、车型空间及分摊费用...",
        descHintDemand = "写明乘车人数、行李情况、期望上车点及灵活出发时段...",
        defaultPriceUnit = "元/人",
        priceFieldLabel = "分摊车费",
    ),
    PublishCategoryMeta(
        prefix = "cat_8_rental",
        displayName = "租车",
        supplyLabel = "车源出租",
        demandLabel = "诚心求租车",
        titleHintSupply = "例：清远自驾租车 准新轿车/SUV 送车上门含全险",
        titleHintDemand = "例：诚心求租舒适SUV/7座商务车自驾 3-7天",
        descHintSupply = "写明可租车型、车龄车况、租赁方式、日租/月租价格及押金取车说明...",
        descHintDemand = "写明意向车型、预计租期、用车用途、提车区域及预算范围...",
        defaultPriceUnit = "元/天",
        priceFieldLabel = "租车参考价",
    ),
    PublishCategoryMeta(
        prefix = "cat_9_edu",
        displayName = "教育培训",
        supplyLabel = "招生/课程",
        demandLabel = "找老师/课程",
        titleHintSupply = "例：本地驾校C1/C2报名 / 精品小班兴趣课免费试听",
        titleHintDemand = "例：寻清远本地一对一陪练教练/少儿兴趣班",
        descHintSupply = "介绍课程体系、师资亮点、开班时间、试听福利及上课地址...",
        descHintDemand = "说明学习目标、年龄段/基础情况及期望上课时段...",
        defaultPriceUnit = "元/期",
        priceFieldLabel = "课程费用",
    ),
    PublishCategoryMeta(
        prefix = "cat_10_life",
        displayName = "本地生活",
        supplyLabel = "商家/好店推荐",
        demandLabel = "同城求助/探店",
        titleHintSupply = "例：清远地道农庄走地鸡 免费停车包间可订",
        titleHintDemand = "例：求推荐清远周末家庭聚餐农庄/团建好去处",
        descHintSupply = "介绍招牌特色、环境设施、营业时间、到店优惠与导航位置...",
        descHintDemand = "说明人数规模、区域偏好与预算要求，欢迎本地老乡推荐...",
        defaultPriceUnit = "元/人",
        priceFieldLabel = "人均/参考价",
    ),
).associateBy { it.prefix }

private val DEFAULT_CATEGORY_META = PublishCategoryMeta(
    prefix = "",
    displayName = "同城分类",
    supplyLabel = "我来提供",
    demandLabel = "同城求助",
    titleHintSupply = "填写清晰吸引人的标题（最多30字）...",
    titleHintDemand = "写明您的核心需求与所在区域...",
    descHintSupply = "详细描述服务/物品亮点、所在位置与交易说明，越清晰回复越快...",
    descHintDemand = "详细描述您的需求细节、时间要求与预算范围...",
    defaultPriceUnit = "元",
    priceFieldLabel = "价格/费用",
)

fun getCategoryMeta(categoryId: String?): PublishCategoryMeta {
    val prefix = resolveCategoryPrefix(categoryId)
    return CATEGORY_META_MAP[prefix] ?: DEFAULT_CATEGORY_META
}

val CATEGORY_FILTER_TABS: List<Pair<String, String>> = listOf(
    "" to "全部",
    "cat_7_carpool" to "拼车",
    "cat_8_rental" to "租车",
    "cat_1_idle" to "闲置",
    "cat_2_service" to "家政",
    "cat_3_repair" to "维修",
    "cat_4_fresh" to "生鲜",
    "cat_5_rent" to "租房",
    "cat_6_sale" to "房产",
    "cat_9_edu" to "培训",
    "cat_10_life" to "生活",
)

/** 与服务端 backend/src/data/publish-presets.ts 100% 同步的 27 张 3D 预设封面离线镜像（0ms 秒开） */
val OFFLINE_PRESET_COVERS: List<PresetCoverItem> = listOf(
    PresetCoverItem("preset_idle_3c", "cat_1_idle", "数码3C闲置", "手机电脑 · 同城面交", "/assets/presets/preset_idle_3c.webp", listOf("数码", "手机", "电脑")),
    PresetCoverItem("preset_idle_appliance", "cat_1_idle", "家电家具转让", "个人自用 · 诚心出", "/assets/presets/preset_idle_appliance.webp", listOf("家电", "家具", "闲置")),
    PresetCoverItem("preset_idle_clothing", "cat_1_idle", "服饰母婴好物", "品质闲置 · 邻里转让", "/assets/presets/preset_idle_clothing.webp", listOf("服饰", "母婴", "箱包")),

    PresetCoverItem("preset_service_cleaning", "cat_2_service", "日常/深度保洁", "专业工具 · 洁净省心", "/assets/presets/preset_service_cleaning.webp", listOf("保洁", "开荒", "家政")),
    PresetCoverItem("preset_service_appliance", "cat_2_service", "家电专业清洗", "空调油烟机 · 高温除菌", "/assets/presets/preset_service_appliance.webp", listOf("空调清洗", "油烟机")),
    PresetCoverItem("preset_service_nanny", "cat_2_service", "保姆月嫂育儿", "经验丰富 · 持证上岗", "/assets/presets/preset_service_nanny.webp", listOf("保姆", "月嫂", "钟点工")),

    PresetCoverItem("preset_repair_plumbing", "cat_3_repair", "水电管道疏通", "快速上门 · 明码标价", "/assets/presets/preset_repair_plumbing.webp", listOf("水电", "疏通", "管道")),
    PresetCoverItem("preset_repair_lock", "cat_3_repair", "极速开锁换锁", "公安备案 · 24小时响应", "/assets/presets/preset_repair_lock.webp", listOf("开锁", "换锁", "指纹锁")),
    PresetCoverItem("preset_repair_appliance", "cat_3_repair", "家电/房屋修缮", "老师傅精修 · 售后质保", "/assets/presets/preset_repair_appliance.webp", listOf("家电维修", "防水")),

    PresetCoverItem("preset_fresh_fruit", "cat_4_fresh", "清远高山鲜果", "产地现摘 · 鲜甜直达", "/assets/presets/preset_fresh_fruit.webp", listOf("水果", "蔬菜", "农户直供")),
    PresetCoverItem("preset_fresh_chicken", "cat_4_fresh", "清远走地鸡/肉禽", "农户散养 · 现宰新鲜", "/assets/presets/preset_fresh_chicken.webp", listOf("清远鸡", "土鸭", "肉禽")),
    PresetCoverItem("preset_fresh_tea", "cat_4_fresh", "英德红茶/农特干货", "清远特产 · 原产直供", "/assets/presets/preset_fresh_tea.webp", listOf("英德红茶", "干货")),

    PresetCoverItem("preset_rent_apartment", "cat_5_rent", "拎包入住精装房", "采光充足 · 随时看房", "/assets/presets/preset_rent_apartment.webp", listOf("整租", "合租", "拎包入住")),
    PresetCoverItem("preset_rent_shop", "cat_5_rent", "旺铺办公/厂房", "黄金地段 · 业态不限", "/assets/presets/preset_rent_shop.webp", listOf("商铺", "写字楼", "厂房")),
    PresetCoverItem("preset_rent_parking", "cat_5_rent", "小区车位出租", "出入便捷 · 价格实惠", "/assets/presets/preset_rent_parking.webp", listOf("车位", "地下车库")),

    PresetCoverItem("preset_sale_house", "cat_6_sale", "阳光优质二手房", "产权清晰 · 诚心出售", "/assets/presets/preset_sale_house.webp", listOf("二手房", "学区房", "电梯房")),
    PresetCoverItem("preset_sale_shop", "cat_6_sale", "商铺写字楼/自建房", "核心区位 · 投资自用", "/assets/presets/preset_sale_shop.webp", listOf("商铺", "自建房", "厂房")),

    PresetCoverItem("preset_carpool_sedan", "cat_7_carpool", "城际舒适顺风车", "清远至周边 · 准时出发", "/assets/presets/preset_carpool_sedan.webp", listOf("车找人", "顺风车", "轿车")),
    PresetCoverItem("preset_carpool_suv", "cat_7_carpool", "宽敞SUV/商务出行", "空间充裕 · 全程高速", "/assets/presets/preset_carpool_suv.webp", listOf("SUV", "商务车", "人找车")),
    PresetCoverItem("preset_carpool_freight", "cat_7_carpool", "同城货运/顺路捎物", "安全快捷 · 门到门送达", "/assets/presets/preset_carpool_freight.webp", listOf("捎物", "搬家", "货车")),

    PresetCoverItem("preset_rental_fleet", "cat_8_rental", "自驾轿车/SUV租车", "车况准新 · 手续简便", "/assets/presets/preset_rental_fleet.webp", listOf("自驾租车", "轿车", "SUV")),
    PresetCoverItem("preset_rental_wedding", "cat_8_rental", "婚庆车队/商务包车", "体面大气 · 带司接送", "/assets/presets/preset_rental_wedding.webp", listOf("婚车", "商务包车", "代驾")),
    PresetCoverItem("preset_rental_truck", "cat_8_rental", "货车/大巴/工程车租赁", "长短租灵活 · 随叫随到", "/assets/presets/preset_rental_truck.webp", listOf("货车租赁", "工程车", "大巴")),

    PresetCoverItem("preset_edu_driving", "cat_9_edu", "驾校报名/陪练", "教练耐心 · 拿证省心", "/assets/presets/preset_edu_driving.webp", listOf("驾校", "陪练", "C1/C2")),
    PresetCoverItem("preset_edu_skill", "cat_9_edu", "技能培训/兴趣辅导", "小班教学 · 免费试听", "/assets/presets/preset_edu_skill.webp", listOf("技能", "兴趣班", "考证")),

    PresetCoverItem("preset_life_dining", "cat_10_life", "清远农庄美食", "地道风味 · 聚餐优选", "/assets/presets/preset_life_dining.webp", listOf("农庄", "清远鸡", "聚餐")),
    PresetCoverItem("preset_life_leisure", "cat_10_life", "同城休闲/便民生活", "周末好去处 · 邻里推荐", "/assets/presets/preset_life_leisure.webp", listOf("休闲", "便民", "娱乐")),
)

private fun attrObj(vararg pairs: Pair<String, Any>): JsonObject = buildJsonObject {
    pairs.forEach { (k, v) ->
        when (v) {
            is String -> put(k, v)
            is List<*> -> put(k, buildJsonArray { v.forEach { if (it != null) add(JsonPrimitive(it.toString())) } })
            else -> put(k, v.toString())
        }
    }
}

/** 10 大类目高频转化场景模版（离线可用，联网自动与服务端合并同步） */
val OFFLINE_PUBLISH_TEMPLATES: List<PublishTemplateItem> = listOf(
    // 拼车
    PublishTemplateItem(
        id = "tpl_carpool_gz",
        categoryPrefix = "cat_7_carpool",
        intent = "SUPPLY",
        label = "清远至广州顺风车",
        titlePattern = "明日早班 清远至广州白云/天河 舒适顺风车余3座",
        descriptionTemplate = "【出发路线】清远市区/乡镇出发 → 广州白云/天河（沿途高速口可接送）\n【发车时间】明天上午 08:30 准时出发\n【车辆情况】5座舒适家用车，车内整洁禁烟，后备箱空间充足\n【费用说明】合理分摊油费过路费，欢迎有需要的同城老乡提前联系留座！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/人",
        recommendedAttributes = attrObj("carType" to "舒适轿车", "departure" to "清远市区", "destination" to "广州白云", "departure_time" to "明天 08:30", "seats" to "3", "tripFeatures" to listOf("全程高速", "禁烟车厢")),
        recommendedPresetId = "preset_carpool_sedan",
    ),
    PublishTemplateItem(
        id = "tpl_carpool_hsr",
        categoryPrefix = "cat_7_carpool",
        intent = "SUPPLY",
        label = "乡镇至高铁站接送",
        titlePattern = "顺路直达清远高铁站/长隆 门到门接送",
        descriptionTemplate = "【出行方向】本地乡镇直达清远高铁站 / 市区\n【发车时间】时间灵活可微调，不绕路不拼太多人\n【行李空间】SUV 大后备箱，可放多个大号行李箱\n【联系方式】点击下方电话或微聊确认上车地点。",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/人",
        recommendedAttributes = attrObj("carType" to "SUV/越野", "departure" to "本地乡镇", "destination" to "清远高铁站", "departure_time" to "今天下午 14:00", "seats" to "3", "tripFeatures" to listOf("门到门接送", "大后备箱")),
        recommendedPresetId = "preset_carpool_suv",
    ),
    PublishTemplateItem(
        id = "tpl_carpool_passenger",
        categoryPrefix = "cat_7_carpool",
        intent = "DEMAND",
        label = "乘客急寻顺风车",
        titlePattern = "【人找车】求拼顺风车 1人无大行李 随时可走",
        descriptionTemplate = "【乘车人数】1-2人，随身仅背包，无大件行李\n【出发地点】清远本地（可配合车主就近上车）\n【目的地点】请注明目的地\n【期望时间】今天/明天出发均可，守时好沟通，有顺路车主请联系！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/人",
        recommendedAttributes = attrObj("carType" to "舒适轿车", "departure" to "清远本地", "destination" to "清远市区", "departure_time" to "明天上午", "seats" to "1", "tripFeatures" to listOf("全程高速")),
        recommendedPresetId = "preset_carpool_sedan",
    ),
    PublishTemplateItem(
        id = "tpl_carpool_freight",
        categoryPrefix = "cat_7_carpool",
        intent = "SUPPLY",
        label = "顺路捎物/小货车",
        titlePattern = "清远同城顺路捎带行李/包裹 门到门安全直达",
        descriptionTemplate = "【捎带范围】急件、土特产、家电小件、搬家行李均可\n【服务优势】专车直达不中转，当面交接安全放心\n【收费标准】按件/按距离实惠计费，欢迎来电询价。",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/次",
        recommendedAttributes = attrObj("carType" to "小货车/卡车", "departure" to "清远本地", "destination" to "周边乡镇/市区", "departure_time" to "每日发车", "seats" to "1", "tripFeatures" to listOf("门到门接送", "大后备箱")),
        recommendedPresetId = "preset_carpool_freight",
    ),
    // 个人闲置
    PublishTemplateItem(
        id = "tpl_idle_sell",
        categoryPrefix = "cat_1_idle",
        intent = "SUPPLY",
        label = "个人自用闲置转让",
        titlePattern = "个人自用95新闲置好物 功能完好无暗病 同城面交",
        descriptionTemplate = "【物品状态】个人一手自用，成色很新，功能全部正常无拆修\n【转手原因】换新款/搬家闲置不用，低价转给有缘邻里\n【交易方式】支持清远同城当面验货交易，诚心要可小刀！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元",
        recommendedAttributes = attrObj("condition" to "95新", "trade_method" to "同城面交", "highlights" to listOf("个人自用", "支持验货", "可小刀")),
        recommendedPresetId = "preset_idle_3c",
    ),
    PublishTemplateItem(
        id = "tpl_idle_buy",
        categoryPrefix = "cat_1_idle",
        intent = "DEMAND",
        label = "同城高价求购闲置",
        titlePattern = "【同城求购】诚心收一台成色好的自用闲置 马上自提",
        descriptionTemplate = "【求购物品】请写明想买的物品型号/规格\n【成色要求】功能完好无大磕碰即可\n【交接方式】同城可上门自提，有闲置出手的朋友欢迎带价联系！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元",
        recommendedAttributes = attrObj("condition" to "9成新", "trade_method" to "自提"),
        recommendedPresetId = "preset_idle_appliance",
    ),
    PublishTemplateItem(
        id = "tpl_idle_free",
        categoryPrefix = "cat_1_idle",
        intent = "SUPPLY",
        label = "邻里免费赠送",
        titlePattern = "【免费送】家里闲置完好物品免费送给有需要的邻里自提",
        descriptionTemplate = "【物品说明】九成新干净完好，留着占地方，免费送给有需要的朋友\n【领取方式】清远本地预约时间上门自提，先到先得！",
        defaultPriceType = "FREE",
        defaultPriceUnit = "元",
        recommendedAttributes = attrObj("condition" to "9成新", "trade_method" to "自提", "highlights" to listOf("个人自用")),
        recommendedPresetId = "preset_idle_clothing",
    ),
    // 家政护理
    PublishTemplateItem(
        id = "tpl_service_daily",
        categoryPrefix = "cat_2_service",
        intent = "SUPPLY",
        label = "家庭日常/深度保洁",
        titlePattern = "本地专业保洁阿姨上门 日常打扫/开荒深度保洁",
        descriptionTemplate = "【服务内容】全屋除尘、厨房重油污清洗、卫生间除垢、玻璃擦洗\n【服务优势】自带专业清洁工具与环保清洁剂，细致不敷衍\n【预约方式】清远同城提前预约准时上门，满意再付款！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/小时",
        recommendedAttributes = attrObj("service_type" to "上门服务", "billing" to "按小时", "serviceScope" to listOf("自带工具", "专业消毒")),
        recommendedPresetId = "preset_service_cleaning",
    ),
    PublishTemplateItem(
        id = "tpl_service_appliance",
        categoryPrefix = "cat_2_service",
        intent = "SUPPLY",
        label = "空调/油烟机清洗",
        titlePattern = "高温蒸汽精洗空调/油烟机/洗衣机 拆洗除菌",
        descriptionTemplate = "【清洗项目】挂机/柜机空调、抽油烟机、波轮/滚筒洗衣机、热水器\n【服务保障】全程接水防护不弄脏墙面，洗完立测制冷与风量\n【优惠活动】多台同时清洗享邻里优惠价！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/台",
        recommendedAttributes = attrObj("service_type" to "上门服务", "billing" to "按次", "serviceScope" to listOf("自带工具", "专业消毒", "损坏包赔")),
        recommendedPresetId = "preset_service_appliance",
    ),
    PublishTemplateItem(
        id = "tpl_service_need",
        categoryPrefix = "cat_2_service",
        intent = "DEMAND",
        label = "诚聘钟点工/保姆",
        titlePattern = "【急找阿姨】诚聘靠谱钟点工/做饭保洁阿姨",
        descriptionTemplate = "【工作内容】负责家里日常卫生打扫与做晚饭（家庭人口简单）\n【要求】本地人优先，爱干净、做饭合口味、有耐心\n【待遇】薪资按小时或按月结算均可面议，长期稳定！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/月",
        recommendedAttributes = attrObj("service_type" to "上门服务", "billing" to "按月"),
        recommendedPresetId = "preset_service_nanny",
    ),
    // 便民维修
    PublishTemplateItem(
        id = "tpl_repair_plumbing",
        categoryPrefix = "cat_3_repair",
        intent = "SUPPLY",
        label = "水电疏通急修",
        titlePattern = "本地水电老师傅 30分钟上门 疏通下水道/修漏水",
        descriptionTemplate = "【主营项目】马桶地漏疏通、水管漏水暗管测漏、水龙头更换、电路跳闸排查\n【郑重承诺】先报价后施工，绝无隐形加价，修不好不收费\n【服务区域】清远全区县乡镇就近派单快速到达！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/次",
        recommendedAttributes = attrObj("repair_scope" to "疏通管道、水电维修、换龙头开关", "door_fee" to "免费上门", "guarantee" to listOf("30分钟上门", "修不好不收费", "明码标价")),
        recommendedPresetId = "preset_repair_plumbing",
    ),
    PublishTemplateItem(
        id = "tpl_repair_lock",
        categoryPrefix = "cat_3_repair",
        intent = "SUPPLY",
        label = "24小时极速开锁",
        titlePattern = "公安备案24小时极速开锁 换C级锁芯/安装指纹锁",
        descriptionTemplate = "【服务范围】防盗门无损开启、汽车开锁、保险柜、更换超C级防盗锁芯、指纹密码锁安装\n【安全保障】持证上门，核验身份，安全可靠！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/次",
        recommendedAttributes = attrObj("repair_scope" to "无损开锁、更换C级锁芯、智能锁安装", "door_fee" to "收费上门(维修抵扣)", "guarantee" to listOf("30分钟上门", "质保90天", "明码标价")),
        recommendedPresetId = "preset_repair_lock",
    ),
    PublishTemplateItem(
        id = "tpl_repair_need",
        categoryPrefix = "cat_3_repair",
        intent = "DEMAND",
        label = "家里急寻维修师傅",
        titlePattern = "【急修求助】家里家电/水电故障 寻附近靠谱师傅上门",
        descriptionTemplate = "【故障现象】请简述故障情况（如空调不制冷/洗手盆漏水/灯具不亮）\n【上门时间】今天下班后或周末全天在家\n【说明】请有经验的本地师傅联系报价。",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/次",
        recommendedAttributes = attrObj("repair_scope" to "上门检修排查故障", "door_fee" to "免费上门"),
        recommendedPresetId = "preset_repair_appliance",
    ),
    // 农特生鲜
    PublishTemplateItem(
        id = "tpl_fresh_chicken",
        categoryPrefix = "cat_4_fresh",
        intent = "SUPPLY",
        label = "农户散养清远鸡",
        titlePattern = "自家果园散养清远走地鸡 现点现宰 肉质鲜甜",
        descriptionTemplate = "【养殖方式】山林果园散养180天以上，纯五谷杂粮喂养\n【重量规格】每只约 2.5~3.2 斤，可代宰杀清洗干净\n【配送方式】清远同城可送货上门或自提，吃过都说正宗！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/只",
        recommendedAttributes = attrObj("origin" to "清远本地农户自家山场散养", "spec" to "约 2.8 斤/只", "delivery" to listOf("同城配送", "支持自提")),
        recommendedPresetId = "preset_fresh_chicken",
    ),
    PublishTemplateItem(
        id = "tpl_fresh_fruit",
        categoryPrefix = "cat_4_fresh",
        intent = "SUPPLY",
        label = "现摘高山时令鲜果",
        titlePattern = "今日现摘清远高山鲜果 农家直供 甜度高不打蜡",
        descriptionTemplate = "【产地直供】自家果园清晨现摘，新鲜饱满\n【参考规格】5斤/10斤礼盒或散装均可，足斤足两\n【售后保障】同城当日送达，如有坏果拍照包赔！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/斤",
        recommendedAttributes = attrObj("origin" to "清远本地果园直供", "spec" to "5斤/箱起", "delivery" to listOf("当日现摘", "同城配送", "坏果包赔")),
        recommendedPresetId = "preset_fresh_fruit",
    ),
    // 房屋出租
    PublishTemplateItem(
        id = "tpl_rent_owner",
        categoryPrefix = "cat_5_rent",
        intent = "SUPPLY",
        label = "房东直租精装房",
        titlePattern = "房东直租 无中介费 精装家电齐全 拎包入住",
        descriptionTemplate = "【房源概况】户型方正采光极佳，南北通透，小区安静安全\n【家私家电】空调、热水器、洗衣机、冰箱、床和衣柜齐全\n【周边配套】近菜市场、学校与公交站，生活出行方便\n【看房联系】本人房东直租无中介费，随时可约看房！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/月",
        recommendedAttributes = attrObj("layout" to "2室1厅", "area" to "78", "payment_method" to "押二付一", "facilities" to listOf("空调", "热水器", "洗衣机", "冰箱", "可做饭")),
        recommendedPresetId = "preset_rent_apartment",
    ),
    PublishTemplateItem(
        id = "tpl_rent_seek",
        categoryPrefix = "cat_5_rent",
        intent = "DEMAND",
        label = "个人诚心求租",
        titlePattern = "【求租】个人上班族诚心求租 1-2房 爱惜房屋长租",
        descriptionTemplate = "【求租需求】个人/小家庭自住，干净整洁无不良嗜好，计划长租一年以上\n【期望条件】带空调热水器，采光好，有电梯或低楼层优先\n【预算范围】欢迎房东直接联系！",
        defaultPriceType = "RANGE",
        defaultPriceUnit = "元/月",
        recommendedAttributes = attrObj("layout" to "1室1厅", "area" to "50", "payment_method" to "押一付一", "facilities" to listOf("空调", "热水器", "宽带")),
        recommendedPresetId = "preset_rent_apartment",
    ),
    // 二手房产
    PublishTemplateItem(
        id = "tpl_sale_owner",
        categoryPrefix = "cat_6_sale",
        intent = "SUPPLY",
        label = "业主诚心急售住宅",
        titlePattern = "业主直售 南北通透精装三房 满五唯一 拎包入住",
        descriptionTemplate = "【核心卖点】自住保养极好，采光无遮挡，证齐可按揭\n【周边配套】近优质学校、公园与商超，小区绿化高物业负责\n【出售原因】家庭置换诚心出售，看中价格可小谈！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "万元",
        recommendedAttributes = attrObj("layout" to "3室2厅", "area" to "108", "property_years" to "70年住宅", "decoration" to "精装"),
        recommendedPresetId = "preset_sale_house",
    ),
    PublishTemplateItem(
        id = "tpl_sale_seek",
        categoryPrefix = "cat_6_sale",
        intent = "DEMAND",
        label = "诚心求购二手房",
        titlePattern = "【求购】自住刚需诚心求购清远优质3房 资金已备好",
        descriptionTemplate = "【购房意向】刚需自住，偏好电梯中高层、采光好、产权清晰的住宅\n【说明】有诚意出售的业主欢迎发资料与报价详聊！",
        defaultPriceType = "RANGE",
        defaultPriceUnit = "万元",
        recommendedAttributes = attrObj("layout" to "3室2厅", "area" to "100", "property_years" to "70年住宅", "decoration" to "精装"),
        recommendedPresetId = "preset_sale_house",
    ),
    // 租车
    PublishTemplateItem(
        id = "tpl_rental_selfdrive",
        categoryPrefix = "cat_8_rental",
        intent = "SUPPLY",
        label = "同城自驾租车",
        titlePattern = "清远本地自驾租车 经济轿车/SUV准新车 送车上门",
        descriptionTemplate = "【可租车型】朗逸/卡罗拉/凯美瑞/CR-V 等多款家用轿车与 SUV 可选\n【车况保障】定期4S店保养、含全险、车内整洁无异味\n【租车说明】支持按天/按周/按月长短租，清远本地送车上门或门店自取，欢迎来电询价！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/天",
        recommendedAttributes = attrObj("rental_mode" to "自驾租车", "vehicle_model" to "经济轿车", "billing_cycle" to "按天计费", "deposit_policy" to listOf("送车上门", "含全险保障", "车况准新")),
        recommendedPresetId = "preset_rental_fleet",
    ),
    PublishTemplateItem(
        id = "tpl_rental_charter",
        categoryPrefix = "cat_8_rental",
        intent = "SUPPLY",
        label = "商务代驾/婚庆包车",
        titlePattern = "清远7座商务MPV/婚庆车队包车 老司机准时接送",
        descriptionTemplate = "【服务项目】商务接待、机场高铁站包车接送、乡镇婚庆头车/车队、旅游包车\n【车辆与司机】车型体面大气，熟悉清远及珠三角路线，准时守约\n【计费方式】按趟或按天包干明码标价，提前预约享优惠！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/趟",
        recommendedAttributes = attrObj("rental_mode" to "带司机包车", "vehicle_model" to "商务7座MPV", "billing_cycle" to "按趟/包干", "deposit_policy" to listOf("含全险保障", "手续简便")),
        recommendedPresetId = "preset_rental_wedding",
    ),
    PublishTemplateItem(
        id = "tpl_rental_seek",
        categoryPrefix = "cat_8_rental",
        intent = "DEMAND",
        label = "个人/企业求租车辆",
        titlePattern = "【求租车】诚心求租舒适SUV/轿车自驾 证件齐全",
        descriptionTemplate = "【用车需求】个人自驾出行/返乡探亲，预计租用 3-7 天\n【资质说明】本地常住驾龄丰富，爱惜车辆、按时归还\n【联系报价】有合适车源的本地车主或车行欢迎报价详聊！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/天",
        recommendedAttributes = attrObj("rental_mode" to "自驾租车", "vehicle_model" to "舒适SUV", "billing_cycle" to "按天计费"),
        recommendedPresetId = "preset_rental_fleet",
    ),
    // 教育培训
    PublishTemplateItem(
        id = "tpl_edu_driving",
        categoryPrefix = "cat_9_edu",
        intent = "SUPPLY",
        label = "驾校报名/一对一陪练",
        titlePattern = "清远本地正规驾校C1/C2报名 费用透明拿证快",
        descriptionTemplate = "【开设班型】C1手动挡 / C2自动挡 / 拿证新手上路陪练\n【教学承诺】教练耐心不骂人、不吃拿卡要、练车时间灵活接送\n【咨询福利】同城报名立享优惠，支持先实地参观练车场！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/期",
        recommendedAttributes = attrObj("target_group" to "驾校考证", "class_mode" to "一对一", "features" to listOf("随到随学", "本地口碑")),
        recommendedPresetId = "preset_edu_driving",
    ),
    PublishTemplateItem(
        id = "tpl_edu_skill",
        categoryPrefix = "cat_9_edu",
        intent = "SUPPLY",
        label = "兴趣班/职业技能",
        titlePattern = "精品小班兴趣/技能培训 免费预约试听课",
        descriptionTemplate = "【课程介绍】专业师资手把手教学，零基础也能快速上手\n【开课时间】周末班 / 晚班 / 随到随学可选\n【试听福利】现在咨询即可免费预约体验课一节！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/节",
        recommendedAttributes = attrObj("target_group" to "幼儿/小学", "class_mode" to "线下小班", "features" to listOf("免费试听", "小班教学")),
        recommendedPresetId = "preset_edu_skill",
    ),
    // 本地生活
    PublishTemplateItem(
        id = "tpl_life_dining",
        categoryPrefix = "cat_10_life",
        intent = "SUPPLY",
        label = "本地农庄/特色美食",
        titlePattern = "清远地道农庄招牌菜 现点现做 免费停车包间可订",
        descriptionTemplate = "【招牌推荐】正宗清远走地鸡、山水豆腐、时令山野菜、农家特色煲\n【环境设施】宽敞大院免费停车，设有温馨包间，适合家庭聚餐/团建\n【营业时间】每日 10:00 - 22:00，欢迎提前预订留位！",
        defaultPriceType = "EXACT",
        defaultPriceUnit = "元/人",
        recommendedAttributes = attrObj("business_hours" to "10:00-22:00", "highlights" to listOf("免费停车", "农家风味", "包间可订")),
        recommendedPresetId = "preset_life_dining",
    ),
    PublishTemplateItem(
        id = "tpl_life_leisure",
        categoryPrefix = "cat_10_life",
        intent = "SUPPLY",
        label = "同城便民/休闲好去处",
        titlePattern = "清远周末休闲好去处 环境舒适 邻里团建聚会优选",
        descriptionTemplate = "【服务亮点】环境整洁雅致，服务热情，价格亲民透明无隐形消费\n【欢迎到店】导航直达停车方便，同城老乡进店享专属优惠！",
        defaultPriceType = "NEGOTIABLE",
        defaultPriceUnit = "元/次",
        recommendedAttributes = attrObj("business_hours" to "09:00-22:00", "highlights" to listOf("免费停车", "亲子友好")),
        recommendedPresetId = "preset_life_leisure",
    ),
)

/** 一键智能拼标题（结合分类、供需、核心属性、乡镇与价格，严格截断在 30 字内） */
fun buildSmartTitle(
    categoryId: String?,
    categoryName: String?,
    intent: String,
    attributes: Map<String, Any>,
    locationRegion: String,
    price: String,
    priceType: String,
    priceUnit: String,
): String {
    val prefix = resolveCategoryPrefix(categoryId)
    val isDemand = intent == "DEMAND"
    val shortLoc = locationRegion
        .split("-")
        .filter { it.isNotBlank() && it != "广东省" && it != "清远市" }
        .lastOrNull()
        ?.take(6)
        ?: "清远"

    fun strAttr(key: String) = attributes[key]?.toString()?.trim().orEmpty()
    val priceSuffix = when (priceType) {
        "FREE" -> " 免费送"
        "NEGOTIABLE" -> ""
        else -> if (price.isNotBlank()) " ${price}${priceUnit.ifBlank { "元" }}" else ""
    }

    val assembled = when (prefix) {
        "cat_7_carpool" -> {
            val dep = strAttr("departure").ifBlank { shortLoc }
            val dst = strAttr("destination").ifBlank { "周边" }
            val time = strAttr("departure_time")
            val seats = strAttr("seats")
            val tag = if (isDemand) "【人找车】" else "【顺风车】"
            val seatPart = if (seats.isNotBlank()) (if (isDemand) " 寻${seats}座" else " 余${seats}座") else ""
            val timePart = if (time.isNotBlank()) " ${time.take(8)}" else ""
            "$tag${dep}至${dst}$timePart$seatPart"
        }
        "cat_5_rent", "cat_6_sale" -> {
            val layout = strAttr("layout")
            val area = strAttr("area")
            val action = if (prefix == "cat_5_rent") {
                if (isDemand) "诚心求租" else "好房直租"
            } else {
                if (isDemand) "诚心求购" else "业主直售"
            }
            val areaPart = if (area.isNotBlank()) " ${area}㎡" else ""
            "$shortLoc $action ${layout.ifBlank { "优质房源" }}$areaPart$priceSuffix"
        }
        "cat_1_idle" -> {
            val cond = strAttr("condition")
            val trade = strAttr("trade_method")
            val lead = if (isDemand) "【同城求购】$shortLoc" else "$shortLoc 个人自用"
            "$lead ${cond.ifBlank { "95新" }}${categoryName?.take(6) ?: "闲置"} ${trade.ifBlank { "面交" }}$priceSuffix"
        }
        "cat_2_service" -> {
            val st = strAttr("service_type")
            val lead = if (isDemand) "【急找阿姨】$shortLoc" else "$shortLoc 专业${categoryName ?: "家政"}"
            "$lead ${st.ifBlank { "上门服务" }}$priceSuffix"
        }
        "cat_3_repair" -> {
            val scope = strAttr("repair_scope").take(10)
            val door = strAttr("door_fee")
            val lead = if (isDemand) "【急修】$shortLoc" else "$shortLoc 本地老师傅"
            "$lead ${scope.ifBlank { categoryName ?: "便民维修" }} $door"
        }
        "cat_4_fresh" -> {
            val origin = strAttr("origin").take(8)
            val spec = strAttr("spec").take(6)
            val lead = if (isDemand) "【求购】$shortLoc" else "${origin.ifBlank { shortLoc }}直供"
            "$lead ${categoryName ?: "农特生鲜"} $spec$priceSuffix"
        }
        "cat_8_rental" -> {
            val mode = strAttr("rental_mode")
            val model = strAttr("vehicle_model")
            val lead = if (isDemand) "【求租车】$shortLoc" else "$shortLoc ${mode.ifBlank { "本地租车" }}"
            "$lead ${model.ifBlank { categoryName ?: "优质车源" }}$priceSuffix"
        }
        "cat_9_edu" -> {
            val group = strAttr("target_group")
            val mode = strAttr("class_mode")
            "$shortLoc ${categoryName ?: "教育培训"} $group $mode$priceSuffix"
        }
        "cat_10_life" -> {
            "$shortLoc ${categoryName ?: "本地生活"} 邻里推荐$priceSuffix"
        }
        else -> {
            val tag = if (isDemand) "【求】" else ""
            "$tag$shortLoc ${categoryName ?: "同城信息"}$priceSuffix"
        }
    }

    return assembled.replace(Regex("\\s+"), " ").trim().take(30)
}
