export type DynamicFieldType = 'TEXT' | 'SELECT' | 'MULTI_SELECT' | 'NUMBER' | 'BOOLEAN';

export interface DynamicField {
  key: string;
  label: string;
  fieldType: DynamicFieldType;
  required: boolean;
  options?: string[];
  placeholder?: string;
  unit?: string;
  filterable?: boolean;
  showInCard?: boolean;
}

const schemas: Record<string, DynamicField[]> = {
  cat_1_idle: [
    { key: 'condition', label: '物品成色', fieldType: 'SELECT', required: true, options: ['全新', '99新', '95新', '9成新', '8成新及以下'], filterable: true, showInCard: true },
    { key: 'trade_method', label: '交接方式', fieldType: 'SELECT', required: true, options: ['同城面交', '自提', '协商交付'], filterable: true, showInCard: true },
    { key: 'highlights', label: '闲置亮点', fieldType: 'MULTI_SELECT', required: false, options: ['个人自用', '支持验货', '发票/箱说全', '可小刀', '急出让利'], filterable: true, showInCard: true },
  ],
  cat_2_service: [
    { key: 'service_type', label: '服务方式', fieldType: 'SELECT', required: true, options: ['上门服务', '门店服务', '电话预约'], filterable: true, showInCard: true },
    { key: 'billing', label: '计费方式', fieldType: 'SELECT', required: true, options: ['按次', '按小时', '按月', '面议'], filterable: true, showInCard: true },
    { key: 'serviceScope', label: '服务保障', fieldType: 'MULTI_SELECT', required: false, options: ['自带工具', '专业消毒', '持证上岗', '损坏包赔', '满意付款'], filterable: true, showInCard: true },
  ],
  cat_3_repair: [
    { key: 'repair_scope', label: '维修项目', fieldType: 'TEXT', required: true, placeholder: '例：疏通管道、换锁芯、空调加雪种', showInCard: true },
    { key: 'door_fee', label: '上门费用', fieldType: 'SELECT', required: true, options: ['免费上门', '收费上门(维修抵扣)', '固定上门费'], filterable: true, showInCard: true },
    { key: 'guarantee', label: '售后承诺', fieldType: 'MULTI_SELECT', required: false, options: ['30分钟上门', '修不好不收费', '质保90天', '明码标价'], filterable: true, showInCard: true },
  ],
  cat_4_fresh: [
    { key: 'origin', label: '产地/来源', fieldType: 'TEXT', required: true, placeholder: '例：清远连山农户直供、英德本地', showInCard: true },
    { key: 'spec', label: '参考规格', fieldType: 'TEXT', required: false, placeholder: '例：约 5 斤/箱', showInCard: true },
    { key: 'delivery', label: '生鲜保障', fieldType: 'MULTI_SELECT', required: false, options: ['当日现摘', '同城配送', '支持自提', '坏果包赔', '礼盒包装'], filterable: true, showInCard: true },
  ],
  cat_5_rent: [
    { key: 'layout', label: '户型', fieldType: 'SELECT', required: true, options: ['单间', '1室1厅', '2室1厅', '3室2厅', '4室及以上', '商铺/厂房'], filterable: true, showInCard: true },
    { key: 'area', label: '建筑面积', fieldType: 'NUMBER', required: true, placeholder: '例：85', unit: '㎡', filterable: false, showInCard: true },
    { key: 'payment_method', label: '付款方式', fieldType: 'SELECT', required: true, options: ['押一付一', '押二付一', '押一付三', '年付', '面议'], filterable: true, showInCard: true },
    { key: 'facilities', label: '配套设施', fieldType: 'MULTI_SELECT', required: false, options: ['空调', '热水器', '洗衣机', '冰箱', '宽带', '电梯', '可做饭', '停车位'], filterable: true },
  ],
  cat_6_sale: [
    { key: 'layout', label: '户型', fieldType: 'SELECT', required: true, options: ['1室1厅', '2室1厅', '3室2厅', '4室及以上', '商铺/自建房'], filterable: true, showInCard: true },
    { key: 'area', label: '建筑面积', fieldType: 'NUMBER', required: true, placeholder: '例：118', unit: '㎡', showInCard: true },
    { key: 'property_years', label: '产权年限', fieldType: 'SELECT', required: true, options: ['70年住宅', '50年综合', '40年商业', '宅基地/其他'], filterable: true, showInCard: true },
    { key: 'decoration', label: '装修情况', fieldType: 'SELECT', required: false, options: ['精装', '简装', '毛坯', '豪装'], filterable: true, showInCard: true },
  ],
  cat_7_carpool: [
    { key: 'carType', label: '车型类型', fieldType: 'SELECT', required: false, options: ['舒适轿车', 'SUV/越野', '商务MPV', '新能源车', '小货车/卡车'], filterable: true, showInCard: true },
    { key: 'departure', label: '出发地', fieldType: 'TEXT', required: true, placeholder: '例：清城区小市 / 连山吉田', showInCard: true },
    { key: 'destination', label: '目的地', fieldType: 'TEXT', required: true, placeholder: '例：广州白云 / 清远高铁站', showInCard: true },
    { key: 'departure_time', label: '出发时间', fieldType: 'TEXT', required: true, placeholder: '例：明天上午 08:30', showInCard: true },
    { key: 'seats', label: '空余/需求座位', fieldType: 'NUMBER', required: true, placeholder: '例：3', unit: '座', showInCard: true },
    { key: 'tripFeatures', label: '行程特色', fieldType: 'MULTI_SELECT', required: false, options: ['全程高速', '门到门接送', '禁烟车厢', '大后备箱', '可捎带小件'], filterable: true, showInCard: true },
  ],
  cat_8_rental: [
    { key: 'rental_mode', label: '租赁方式', fieldType: 'SELECT', required: true, options: ['自驾租车', '带司机包车', '婚庆车队', '工程/货车租赁'], filterable: true, showInCard: true },
    { key: 'vehicle_model', label: '车型级别', fieldType: 'SELECT', required: true, options: ['经济轿车', '舒适SUV', '商务7座MPV', '豪华婚车', '中巴/大巴', '厢式货车/工程车'], filterable: true, showInCard: true },
    { key: 'billing_cycle', label: '计费周期', fieldType: 'SELECT', required: true, options: ['按天计费', '按周/月长租', '按趟/包干', '面议'], filterable: true, showInCard: true },
    { key: 'deposit_policy', label: '押金与保障', fieldType: 'MULTI_SELECT', required: false, options: ['免押金/信用免押', '送车上门', '含全险保障', '车况准新', '手续简便'], filterable: true, showInCard: true },
  ],
  cat_9_edu: [
    { key: 'target_group', label: '适用人群', fieldType: 'SELECT', required: true, options: ['幼儿/小学', '中学', '成人技能', '驾校考证'], filterable: true, showInCard: true },
    { key: 'class_mode', label: '授课形式', fieldType: 'SELECT', required: false, options: ['线下小班', '一对一', '随到随学'], filterable: true, showInCard: true },
    { key: 'features', label: '教学特色', fieldType: 'MULTI_SELECT', required: false, options: ['免费试听', '小班教学', '随到随学', '本地口碑', '包接送练车'], filterable: true, showInCard: true },
  ],
  cat_10_life: [
    { key: 'business_hours', label: '营业时间', fieldType: 'TEXT', required: false, placeholder: '例：09:00-22:00', showInCard: true },
    { key: 'highlights', label: '特色亮点', fieldType: 'MULTI_SELECT', required: false, options: ['免费停车', '农家风味', '包间可订', '支持团建', '亲子友好'], filterable: true, showInCard: true },
  ],
  default: [],
};

export class SchemaEngine {
  static getSchema(categoryId: string): DynamicField[] {
    if (!categoryId) return schemas.default;
    if (schemas[categoryId]) return schemas[categoryId];
    for (const key of Object.keys(schemas)) {
      if (key !== 'default' && categoryId.startsWith(key)) {
        return schemas[key];
      }
    }
    return schemas.default;
  }

  /** 解析数据库存储的 Schema 字符串，若为空则自动回落至 SchemaEngine 预置配置 */
  static resolveCategorySchema(categoryId: string, storedSchemaJson?: string | null): DynamicField[] {
    if (storedSchemaJson && storedSchemaJson.trim() && storedSchemaJson.trim() !== '[]') {
      try {
        const parsed = JSON.parse(storedSchemaJson);
        if (Array.isArray(parsed) && parsed.length > 0) {
          return parsed as DynamicField[];
        }
      } catch {
        /* fallback */
      }
    }
    return SchemaEngine.getSchema(categoryId);
  }

  /** 校验动态属性必填项与枚举合法性 */
  static validateAttributes(
    categoryId: string,
    attributes: Record<string, unknown> | undefined,
    storedSchemaJson?: string | null,
    strictRequired = false,
  ): { valid: boolean; missingFields: string[]; invalidFields: string[] } {
    const fields = SchemaEngine.resolveCategorySchema(categoryId, storedSchemaJson);
    const attrs = attributes ?? {};
    const missingFields: string[] = [];
    const invalidFields: string[] = [];

    for (const field of fields) {
      const val = attrs[field.key];
      const isEmpty =
        val === undefined ||
        val === null ||
        val === '' ||
        (Array.isArray(val) && val.length === 0);

      if (strictRequired && field.required && isEmpty) {
        missingFields.push(field.label);
        continue;
      }
      if (isEmpty) continue;

      if (field.fieldType === 'SELECT' && field.options?.length && typeof val === 'string') {
        if (!field.options.includes(val)) {
          invalidFields.push(field.label);
        }
      } else if (field.fieldType === 'MULTI_SELECT' && field.options?.length) {
        if (!Array.isArray(val) || val.some((v) => typeof v !== 'string' || !field.options!.includes(v))) {
          invalidFields.push(field.label);
        }
      } else if (field.fieldType === 'NUMBER') {
        const n = Number(val);
        if (!Number.isFinite(n) || n < 0) {
          invalidFields.push(field.label);
        }
      }
    }

    return {
      valid: missingFields.length === 0 && invalidFields.length === 0,
      missingFields,
      invalidFields,
    };
  }
}
