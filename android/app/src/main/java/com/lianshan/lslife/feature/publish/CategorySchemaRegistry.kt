package com.qingyuan.lslife.feature.publish

import com.qingyuan.lslife.core.model.AttributeSchema
import com.qingyuan.lslife.core.model.DynamicField
import com.qingyuan.lslife.core.model.FieldType

/**
 * 客户端动态属性 Schema 注册表 —— 与后端 backend/src/services/schema_engine.ts 保持 100% 键值与选项一致。
 * 当服务端下发了 leafNode.attributeSchema 时优先通过 fromDynamicFields() 动态解析；本地映射仅作离线兜底。
 */
object CategorySchemaRegistry {

    /** 将后端下发的 DynamicField 列表转换为 Android 表单 AttributeSchema */
    fun fromDynamicFields(fields: List<DynamicField>): List<AttributeSchema> {
        return fields.map { f ->
            val mappedType = when (f.fieldType.uppercase()) {
                "SELECT", "SINGLE_CHOICE" -> FieldType.SINGLE_CHOICE
                "MULTI_SELECT", "MULTI_CHOICE" -> FieldType.MULTI_CHOICE
                "NUMBER", "NUMBER_INPUT" -> FieldType.NUMBER_INPUT
                else -> FieldType.TEXT_INPUT
            }
            AttributeSchema(
                key = f.key,
                label = f.label,
                type = mappedType,
                options = f.options,
                unit = f.unit.orEmpty(),
                isRequired = f.required,
                placeholder = f.placeholder.orEmpty(),
            )
        }
    }

    /** 根据分类 ID 或分类名称匹配与服务端完全一致的动态属性 Schema 列表 */
    fun getCategorySchema(categoryId: String?, categoryName: String? = null): List<AttributeSchema> {
        val id = categoryId?.lowercase() ?: ""
        val name = categoryName ?: ""

        return when {
            // 1. 个人闲置
            id.startsWith("cat_1_idle") -> listOf(
                AttributeSchema(key = "condition", label = "物品成色", type = FieldType.SINGLE_CHOICE, options = listOf("全新", "99新", "95新", "9成新", "8成新及以下"), isRequired = true),
                AttributeSchema(key = "trade_method", label = "交接方式", type = FieldType.SINGLE_CHOICE, options = listOf("同城面交", "自提", "协商交付"), isRequired = true),
                AttributeSchema(key = "highlights", label = "闲置亮点", type = FieldType.MULTI_CHOICE, options = listOf("个人自用", "支持验货", "发票/箱说全", "可小刀", "急出让利")),
            )

            // 2. 家政护理
            id.startsWith("cat_2_service") -> listOf(
                AttributeSchema(key = "service_type", label = "服务方式", type = FieldType.SINGLE_CHOICE, options = listOf("上门服务", "门店服务", "电话预约"), isRequired = true),
                AttributeSchema(key = "billing", label = "计费方式", type = FieldType.SINGLE_CHOICE, options = listOf("按次", "按小时", "按月", "面议"), isRequired = true),
                AttributeSchema(key = "serviceScope", label = "服务保障", type = FieldType.MULTI_CHOICE, options = listOf("自带工具", "专业消毒", "持证上岗", "损坏包赔", "满意付款")),
            )

            // 3. 便民维修
            id.startsWith("cat_3_repair") -> listOf(
                AttributeSchema(key = "repair_scope", label = "维修项目", type = FieldType.TEXT_INPUT, isRequired = true, placeholder = "例：疏通管道、换锁芯、空调加雪种"),
                AttributeSchema(key = "door_fee", label = "上门费用", type = FieldType.SINGLE_CHOICE, options = listOf("免费上门", "收费上门(维修抵扣)", "固定上门费"), isRequired = true),
                AttributeSchema(key = "guarantee", label = "售后承诺", type = FieldType.MULTI_CHOICE, options = listOf("30分钟上门", "修不好不收费", "质保90天", "明码标价")),
            )

            // 4. 农特生鲜
            id.startsWith("cat_4_fresh") -> listOf(
                AttributeSchema(key = "origin", label = "产地/来源", type = FieldType.TEXT_INPUT, isRequired = true, placeholder = "例：清远连山农户直供、英德本地"),
                AttributeSchema(key = "spec", label = "参考规格", type = FieldType.TEXT_INPUT, placeholder = "例：约 5 斤/箱"),
                AttributeSchema(key = "delivery", label = "生鲜保障", type = FieldType.MULTI_CHOICE, options = listOf("当日现摘", "同城配送", "支持自提", "坏果包赔", "礼盒包装")),
            )

            // 5. 房屋出租
            id.startsWith("cat_5_rent") -> listOf(
                AttributeSchema(key = "layout", label = "户型", type = FieldType.SINGLE_CHOICE, options = listOf("单间", "1室1厅", "2室1厅", "3室2厅", "4室及以上", "商铺/厂房"), isRequired = true),
                AttributeSchema(key = "area", label = "建筑面积", type = FieldType.NUMBER_INPUT, unit = "㎡", isRequired = true, placeholder = "例：85"),
                AttributeSchema(key = "payment_method", label = "付款方式", type = FieldType.SINGLE_CHOICE, options = listOf("押一付一", "押二付一", "押一付三", "年付", "面议"), isRequired = true),
                AttributeSchema(key = "facilities", label = "配套设施", type = FieldType.MULTI_CHOICE, options = listOf("空调", "热水器", "洗衣机", "冰箱", "宽带", "电梯", "可做饭", "停车位")),
            )

            // 6. 二手房产
            id.startsWith("cat_6_sale") -> listOf(
                AttributeSchema(key = "layout", label = "户型", type = FieldType.SINGLE_CHOICE, options = listOf("1室1厅", "2室1厅", "3室2厅", "4室及以上", "商铺/自建房"), isRequired = true),
                AttributeSchema(key = "area", label = "建筑面积", type = FieldType.NUMBER_INPUT, unit = "㎡", isRequired = true, placeholder = "例：118"),
                AttributeSchema(key = "property_years", label = "产权年限", type = FieldType.SINGLE_CHOICE, options = listOf("70年住宅", "50年综合", "40年商业", "宅基地/其他"), isRequired = true),
                AttributeSchema(key = "decoration", label = "装修情况", type = FieldType.SINGLE_CHOICE, options = listOf("精装", "简装", "毛坯", "豪装")),
            )

            // 7. 拼车
            id.startsWith("cat_7_carpool") -> listOf(
                AttributeSchema(key = "carType", label = "车型类型", type = FieldType.SINGLE_CHOICE, options = listOf("舒适轿车", "SUV/越野", "商务MPV", "新能源车", "小货车/卡车")),
                AttributeSchema(key = "departure", label = "出发地", type = FieldType.TEXT_INPUT, isRequired = true, placeholder = "例：清城区小市 / 连山吉田"),
                AttributeSchema(key = "destination", label = "目的地", type = FieldType.TEXT_INPUT, isRequired = true, placeholder = "例：广州白云 / 清远高铁站"),
                AttributeSchema(key = "departure_time", label = "出发时间", type = FieldType.TEXT_INPUT, isRequired = true, placeholder = "例：明天上午 08:30"),
                AttributeSchema(key = "seats", label = "空余/需求座位", type = FieldType.NUMBER_INPUT, unit = "座", isRequired = true, placeholder = "例：3"),
                AttributeSchema(key = "tripFeatures", label = "行程特色", type = FieldType.MULTI_CHOICE, options = listOf("全程高速", "门到门接送", "禁烟车厢", "大后备箱", "可捎带小件")),
            )

            // 8. 租车
            id.startsWith("cat_8_rental") -> listOf(
                AttributeSchema(key = "rental_mode", label = "租赁方式", type = FieldType.SINGLE_CHOICE, options = listOf("自驾租车", "带司机包车", "婚庆车队", "工程/货车租赁"), isRequired = true),
                AttributeSchema(key = "vehicle_model", label = "车型级别", type = FieldType.SINGLE_CHOICE, options = listOf("经济轿车", "舒适SUV", "商务7座MPV", "豪华婚车", "中巴/大巴", "厢式货车/工程车"), isRequired = true),
                AttributeSchema(key = "billing_cycle", label = "计费周期", type = FieldType.SINGLE_CHOICE, options = listOf("按天计费", "按周/月长租", "按趟/包干", "面议"), isRequired = true),
                AttributeSchema(key = "deposit_policy", label = "押金与保障", type = FieldType.MULTI_CHOICE, options = listOf("免押金/信用免押", "送车上门", "含全险保障", "车况准新", "手续简便")),
            )

            // 9. 教育培训（已修复与后端 DB 编号完全对齐）
            id.startsWith("cat_9_edu") -> listOf(
                AttributeSchema(key = "target_group", label = "适用人群", type = FieldType.SINGLE_CHOICE, options = listOf("幼儿/小学", "中学", "成人技能", "驾校考证"), isRequired = true),
                AttributeSchema(key = "class_mode", label = "授课形式", type = FieldType.SINGLE_CHOICE, options = listOf("线下小班", "一对一", "随到随学")),
                AttributeSchema(key = "features", label = "教学特色", type = FieldType.MULTI_CHOICE, options = listOf("免费试听", "小班教学", "随到随学", "本地口碑", "包接送练车")),
            )

            // 10. 本地生活（已修复与后端 DB 编号完全对齐）
            id.startsWith("cat_10_life") -> listOf(
                AttributeSchema(key = "business_hours", label = "营业时间", type = FieldType.TEXT_INPUT, placeholder = "例：09:00-22:00"),
                AttributeSchema(key = "highlights", label = "特色亮点", type = FieldType.MULTI_CHOICE, options = listOf("免费停车", "农家风味", "包间可订", "支持团建", "亲子友好")),
            )

            // 关键词兜底匹配（必须先匹配租车/包车/婚车，再匹配通用“租”到房屋出租）
            id.contains("rental") || name.contains("租车") || name.contains("包车") || name.contains("婚车") -> getCategorySchema("cat_8_rental")
            id.contains("carpool") || name.contains("拼车") || name.contains("顺风车") || name.contains("出行") -> getCategorySchema("cat_7_carpool")
            id.contains("rent") || name.contains("租") -> getCategorySchema("cat_5_rent")
            id.contains("sale") || name.contains("房") -> getCategorySchema("cat_6_sale")
            id.contains("service") || name.contains("家政") || name.contains("保洁") -> getCategorySchema("cat_2_service")
            id.contains("repair") || name.contains("维修") || name.contains("开锁") -> getCategorySchema("cat_3_repair")
            id.contains("fresh") || name.contains("生鲜") || name.contains("农") -> getCategorySchema("cat_4_fresh")
            id.contains("edu") || name.contains("教育") || name.contains("培训") || name.contains("驾") -> getCategorySchema("cat_9_edu")
            id.contains("life") || name.contains("美食") || name.contains("吃喝") -> getCategorySchema("cat_10_life")
            id.contains("idle") || id.contains("second") || name.contains("闲置") -> getCategorySchema("cat_1_idle")
            else -> emptyList()
        }
    }
}
