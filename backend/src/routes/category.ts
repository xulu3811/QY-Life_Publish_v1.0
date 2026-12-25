import { Router } from 'express';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { SchemaEngine } from '../services/schema_engine.js';

const router = Router();

/** GET /api/categories/tree — 分类层级树（自动补全 SchemaEngine 动态表单，实现免发版渲染） */
router.get(
  '/tree',
  asyncHandler(async (_req, res) => {
    const all = await prisma.category.findMany({
      where: { isActive: true },
      orderBy: [{ sortOrder: 'asc' }, { createdAt: 'asc' }],
    });

    type CatItem = {
      id: string;
      name: string;
      icon: string | null;
      iconUrl: string | null;
      parentId: string | null;
      sortOrder: number;
      isLeaf: boolean;
      isHot: boolean;
      attributeSchema: ReturnType<typeof SchemaEngine.resolveCategorySchema>;
      children: CatItem[];
    };

    const map = new Map<string, CatItem>();
    for (const c of all) {
      map.set(c.id, {
        id: c.id,
        name: c.name,
        icon: c.icon,
        iconUrl: c.iconUrl,
        parentId: c.parentId,
        sortOrder: c.sortOrder,
        isLeaf: c.isLeaf,
        isHot: c.isHot,
        attributeSchema: SchemaEngine.resolveCategorySchema(c.id, c.attributeSchema),
        children: [],
      });
    }

    const roots: CatItem[] = [];
    for (const item of map.values()) {
      if (item.parentId && map.has(item.parentId)) {
        map.get(item.parentId)!.children.push(item);
      } else if (!item.parentId) {
        roots.push(item);
      }
    }

    return ok(res, roots);
  }),
);

/** GET /api/categories/:id/schema — 获取单分类动态表单字段与筛选项（接通 SchemaEngine） */
router.get(
  '/:id/schema',
  asyncHandler(async (req, res) => {
    const id = req.params.id;
    const cat = await prisma.category.findUnique({ where: { id } });
    if (!cat) {
      const fallback = SchemaEngine.getSchema(id);
      if (fallback.length === 0) throw new ApiError(404, '分类不存在');
      return ok(res, { categoryId: id, name: id, isLeaf: true, attributeSchema: fallback, fields: fallback });
    }

    const fields = SchemaEngine.resolveCategorySchema(cat.id, cat.attributeSchema);
    return ok(res, {
      categoryId: cat.id,
      name: cat.name,
      isLeaf: cat.isLeaf,
      attributeSchema: fields,
      fields,
    });
  }),
);

export default router;
