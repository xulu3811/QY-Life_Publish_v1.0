import crypto from 'node:crypto';
import type { Prisma } from '@prisma/client';
import { z } from 'zod';

export interface CategoryMetaRow {
  id: string;
  name: string;
  parentId: string | null;
  isLeaf: boolean;
  isActive: boolean;
  sortOrder: number;
}

export interface ResolvedCategoryInfo {
  categoryId: string;
  categoryName: string;
  parentCategoryId: string;
  parentCategoryName: string;
}

export const PUBLISHED_STATUS_MODES = [
  'PUBLISHED',
  'TAKEN_DOWN',
  'PAUSED',
  'EXPIRED',
  'ALL_APPROVED',
] as const;

export type PublishedStatusMode = (typeof PUBLISHED_STATUS_MODES)[number];

export interface PublishedPostsFilterQuery {
  status?: string;
  parentCategory?: string;
  category?: string;
  listingType?: string;
  publisherType?: string;
  district?: string;
  town?: string;
  tag?: string;
  q?: string;
  minPrice?: number;
  maxPrice?: number;
  sortBy?: string;
}

export const updatePublishedPostSchema = z
  .object({
    title: z.string().trim().min(2, '标题至少 2 个字').max(80, '标题最多 80 个字').optional(),
    description: z.string().trim().min(2, '详情描述至少 2 个字').max(3000, '详情描述最多 3000 个字').optional(),
    category: z.string().trim().min(1).max(64).optional(),
    listingType: z.enum(['GOODS', 'SERVICE']).optional(),
    priceType: z.enum(['EXACT', 'RANGE', 'NEGOTIABLE', 'FREE']).optional(),
    price: z.number().min(0).max(100_000_000).nullable().optional(),
    priceMin: z.number().min(0).max(100_000_000).nullable().optional(),
    priceMax: z.number().min(0).max(100_000_000).nullable().optional(),
    priceUnit: z.string().trim().max(20).nullable().optional(),
    district: z.string().trim().max(40).nullable().optional(),
    town: z.string().trim().max(60).nullable().optional(),
    streetAddress: z.string().trim().max(200).nullable().optional(),
    contactPhone: z.string().trim().max(20).nullable().optional(),
    contactWechat: z.string().trim().max(40).nullable().optional(),
    images: z.array(z.string().trim().min(1).max(500)).max(9, '最多保留 9 张图片').optional(),
    marketingHook: z.string().trim().max(120).nullable().optional(),
    reviewNote: z.string().trim().max(200).nullable().optional(),
    isTop: z.boolean().optional(),
    topScope: z.enum(['TOWN', 'DISTRICT', 'CITY']).nullable().optional(),
    isFeatured: z.boolean().optional(),
    isUrgent: z.boolean().optional(),
    isShadowBanned: z.boolean().optional(),
    status: z.enum(['PUBLISHED', 'PAUSED', 'TAKEN_DOWN']).optional(),
    refreshTimestamp: z.boolean().optional(),
    notifyUser: z.boolean().optional().default(false),
    reason: z.string().trim().max(200).optional(),
  })
  .refine(
    (d) =>
      d.priceMin === undefined ||
      d.priceMin === null ||
      d.priceMax === undefined ||
      d.priceMax === null ||
      d.priceMin <= d.priceMax,
    { message: '区间最低价不能大于最高价', path: ['priceMin'] },
  );

export type UpdatePublishedPostInput = z.infer<typeof updatePublishedPostSchema>;

export const batchPublishedPostsSchema = z
  .object({
    ids: z.array(z.string().trim().min(1)).min(1, '请至少选择 1 条信息').max(50, '单次批量操作最多 50 条'),
    action: z.enum(['TAKE_DOWN', 'DELETE', 'RESTORE', 'SET_CATEGORY', 'SET_LISTING_TYPE']),
    reason: z.string().trim().max(200).optional(),
    category: z.string().trim().min(1).max(64).optional(),
    listingType: z.enum(['GOODS', 'SERVICE']).optional(),
  })
  .refine((d) => d.action !== 'SET_CATEGORY' || Boolean(d.category), {
    message: '批量迁移分类必须指定目标分类',
    path: ['category'],
  })
  .refine((d) => d.action !== 'SET_LISTING_TYPE' || Boolean(d.listingType), {
    message: '批量修改类型必须指定商品或服务',
    path: ['listingType'],
  });

export type BatchPublishedPostsInput = z.infer<typeof batchPublishedPostsSchema>;

export function resolveCategoryHierarchy(
  categories: CategoryMetaRow[],
  categoryCode: string | null | undefined,
): ResolvedCategoryInfo {
  const code = (categoryCode || '').trim();
  if (!code) {
    return {
      categoryId: '',
      categoryName: '未分类',
      parentCategoryId: '',
      parentCategoryName: '未分类',
    };
  }

  const byId = new Map<string, CategoryMetaRow>();
  const parents: CategoryMetaRow[] = [];
  for (const c of categories) {
    byId.set(c.id, c);
    if (!c.parentId) parents.push(c);
  }

  const exact = byId.get(code);
  if (exact) {
    if (exact.parentId) {
      const parent = byId.get(exact.parentId);
      return {
        categoryId: exact.id,
        categoryName: exact.name,
        parentCategoryId: parent?.id ?? exact.parentId,
        parentCategoryName: parent?.name ?? exact.parentId,
      };
    }
    return {
      categoryId: exact.id,
      categoryName: exact.name,
      parentCategoryId: exact.id,
      parentCategoryName: exact.name,
    };
  }

  const matchedParent = parents.find((p) => code.startsWith(`${p.id}_`));
  if (matchedParent) {
    return {
      categoryId: code,
      categoryName: code.replace(`${matchedParent.id}_`, ''),
      parentCategoryId: matchedParent.id,
      parentCategoryName: matchedParent.name,
    };
  }

  return {
    categoryId: code,
    categoryName: code.replace(/^cat_/, ''),
    parentCategoryId: code,
    parentCategoryName: code.replace(/^cat_/, ''),
  };
}

export function expandCategoryIdsForFilter(
  categories: CategoryMetaRow[],
  parentCategory?: string,
  category?: string,
): { ids: string[]; prefix: string | null } | null {
  const leaf = (category || '').trim();
  const parent = (parentCategory || '').trim();

  if (leaf && leaf !== 'ALL') {
    const childIds = categories.filter((c) => c.parentId === leaf).map((c) => c.id);
    return {
      ids: Array.from(new Set([leaf, ...childIds])),
      prefix: childIds.length > 0 ? leaf : null,
    };
  }

  if (parent && parent !== 'ALL') {
    const childIds = categories.filter((c) => c.parentId === parent).map((c) => c.id);
    return {
      ids: Array.from(new Set([parent, ...childIds])),
      prefix: parent,
    };
  }

  return null;
}

export function normalizePublishedStatusMode(raw?: string): PublishedStatusMode {
  const upper = (raw || 'PUBLISHED').trim().toUpperCase();
  if ((PUBLISHED_STATUS_MODES as readonly string[]).includes(upper)) {
    return upper as PublishedStatusMode;
  }
  return 'PUBLISHED';
}

export function buildPublishedPostsWhere(
  params: PublishedPostsFilterQuery,
  categories: CategoryMetaRow[],
): Prisma.PostWhereInput {
  const statusMode = normalizePublishedStatusMode(params.status);
  const andClauses: Prisma.PostWhereInput[] = [
    { postType: 'CLASSIFIED' },
    { category: { not: 'sys_dynamic' } },
  ];

  if (statusMode === 'ALL_APPROVED') {
    andClauses.push({ status: { in: ['PUBLISHED', 'PAUSED', 'TAKEN_DOWN', 'EXPIRED'] } });
  } else {
    andClauses.push({ status: statusMode });
  }

  const expanded = expandCategoryIdsForFilter(categories, params.parentCategory, params.category);
  if (expanded) {
    const catOr: Prisma.PostWhereInput[] = [
      { category: { in: expanded.ids } },
      { categoryId: { in: expanded.ids } },
    ];
    if (expanded.prefix) {
      catOr.push({ category: { startsWith: `${expanded.prefix}_` } });
      catOr.push({ categoryId: { startsWith: `${expanded.prefix}_` } });
    }
    andClauses.push({ OR: catOr });
  }

  const listingType = (params.listingType || '').trim().toUpperCase();
  if (listingType === 'GOODS' || listingType === 'SERVICE') {
    andClauses.push({ listingType });
  }

  const publisherType = (params.publisherType || '').trim().toUpperCase();
  if (publisherType === 'INDIVIDUAL' || publisherType === 'MERCHANT') {
    andClauses.push({ publisherType });
  }

  const district = (params.district || '').trim();
  if (district && district !== 'ALL') {
    andClauses.push({ district });
  }

  const town = (params.town || '').trim();
  if (town && town !== 'ALL') {
    andClauses.push({ town });
  }

  const tag = (params.tag || '').trim().toUpperCase();
  if (tag === 'TOP') {
    andClauses.push({ isTop: true });
  } else if (tag === 'FEATURED') {
    andClauses.push({ isFeatured: true });
  } else if (tag === 'URGENT') {
    andClauses.push({ isUrgent: true });
  } else if (tag === 'SHADOW_BANNED') {
    andClauses.push({ isShadowBanned: true });
  }

  const hasMin = typeof params.minPrice === 'number' && Number.isFinite(params.minPrice) && params.minPrice >= 0;
  const hasMax = typeof params.maxPrice === 'number' && Number.isFinite(params.maxPrice) && params.maxPrice >= 0;
  if (hasMin || hasMax) {
    andClauses.push({
      priceCents: {
        ...(hasMin ? { gte: Math.round(params.minPrice! * 100) } : {}),
        ...(hasMax ? { lte: Math.round(params.maxPrice! * 100) } : {}),
      },
    });
  }

  const q = (params.q || '').trim();
  if (q) {
    andClauses.push({
      OR: [
        { id: { contains: q, mode: 'insensitive' } },
        { title: { contains: q, mode: 'insensitive' } },
        { description: { contains: q, mode: 'insensitive' } },
        { district: { contains: q, mode: 'insensitive' } },
        { town: { contains: q, mode: 'insensitive' } },
        { streetAddress: { contains: q, mode: 'insensitive' } },
        { contactPhone: { contains: q } },
        { user: { is: { nickname: { contains: q, mode: 'insensitive' } } } },
        { user: { is: { phone: { contains: q } } } },
      ],
    });
  }

  return { AND: andClauses };
}

export function buildPublishedPostsOrderBy(sortBy?: string): Prisma.PostOrderByWithRelationInput[] {
  switch ((sortBy || 'latest').trim().toLowerCase()) {
    case 'refreshed':
      return [{ isTop: 'desc' }, { refreshedAt: 'desc' }, { createdAt: 'desc' }];
    case 'views':
      return [{ viewCount: 'desc' }, { createdAt: 'desc' }];
    case 'price_asc':
      return [{ priceCents: 'asc' }, { createdAt: 'desc' }];
    case 'price_desc':
      return [{ priceCents: 'desc' }, { createdAt: 'desc' }];
    case 'latest':
    default:
      return [{ createdAt: 'desc' }];
  }
}

export interface ExistingPostForPatch {
  id: string;
  userId: string;
  title: string;
  description: string;
  category: string;
  categoryId: string | null;
  listingType: string;
  priceType: string;
  priceCents: number | null;
  priceMinCents: number | null;
  priceMaxCents: number | null;
  priceUnit: string | null;
  district: string | null;
  town: string | null;
  streetAddress: string | null;
  contactPhone: string | null;
  contactWechat: string | null;
  images: string;
  marketingHook: string | null;
  reviewNote: string | null;
  isTop: boolean;
  topScope: string | null;
  topExpireAt: Date | null;
  isFeatured: boolean;
  isUrgent: boolean;
  isShadowBanned: boolean;
  status: string;
}

export function buildPostUpdatePatch(
  existing: ExistingPostForPatch,
  input: UpdatePublishedPostInput,
  validCategoryId?: string,
  now = new Date(),
): { data: Prisma.PostUpdateInput; changedFields: string[] } {
  const data: Prisma.PostUpdateInput = {};
  const changedFields: string[] = [];

  const nextTitle = input.title !== undefined ? input.title : existing.title;
  const nextDesc = input.description !== undefined ? input.description : existing.description;

  if (input.title !== undefined && input.title !== existing.title) {
    data.title = input.title;
    changedFields.push('title');
  }
  if (input.description !== undefined && input.description !== existing.description) {
    data.description = input.description;
    changedFields.push('description');
  }
  if (changedFields.includes('title') || changedFields.includes('description')) {
    data.textHash = crypto
      .createHash('sha256')
      .update(`${existing.userId}:${nextTitle}:${nextDesc}`)
      .digest('hex');
  }

  if (input.category !== undefined) {
    const resolvedCatId = validCategoryId ?? input.category;
    if (resolvedCatId !== existing.category || resolvedCatId !== existing.categoryId) {
      data.category = resolvedCatId;
      data.categoryRel = validCategoryId ? { connect: { id: validCategoryId } } : { disconnect: true };
      changedFields.push('category');
    }
  }

  if (input.listingType !== undefined && input.listingType !== existing.listingType) {
    data.listingType = input.listingType;
    changedFields.push('listingType');
  }

  const effectivePriceType = input.priceType ?? existing.priceType;
  if (input.priceType !== undefined && input.priceType !== existing.priceType) {
    data.priceType = input.priceType;
    changedFields.push('priceType');
  }

  if (effectivePriceType === 'FREE' || effectivePriceType === 'NEGOTIABLE') {
    if (input.priceType !== undefined) {
      data.priceCents = null;
      data.priceMinCents = null;
      data.priceMaxCents = null;
    }
  } else if (effectivePriceType === 'EXACT') {
    if (input.price !== undefined) {
      data.priceCents = input.price === null ? null : Math.round(input.price * 100);
      data.priceMinCents = null;
      data.priceMaxCents = null;
      changedFields.push('price');
    } else if (input.priceType === 'EXACT') {
      data.priceMinCents = null;
      data.priceMaxCents = null;
    }
  } else if (effectivePriceType === 'RANGE') {
    if (input.priceType === 'RANGE') {
      data.priceCents = null;
    }
    if (input.priceMin !== undefined) {
      data.priceMinCents = input.priceMin === null ? null : Math.round(input.priceMin * 100);
      changedFields.push('priceMin');
    }
    if (input.priceMax !== undefined) {
      data.priceMaxCents = input.priceMax === null ? null : Math.round(input.priceMax * 100);
      changedFields.push('priceMax');
    }
  }

  if (input.priceUnit !== undefined) {
    data.priceUnit = input.priceUnit || null;
    changedFields.push('priceUnit');
  }
  if (input.district !== undefined) {
    data.district = input.district || null;
    changedFields.push('district');
  }
  if (input.town !== undefined) {
    data.town = input.town || null;
    changedFields.push('town');
  }
  if (input.streetAddress !== undefined) {
    data.streetAddress = input.streetAddress || null;
    changedFields.push('streetAddress');
  }
  if (input.contactPhone !== undefined) {
    data.contactPhone = input.contactPhone || null;
    changedFields.push('contactPhone');
  }
  if (input.contactWechat !== undefined) {
    data.contactWechat = input.contactWechat || null;
    changedFields.push('contactWechat');
  }
  if (input.images !== undefined) {
    data.images = JSON.stringify(input.images);
    changedFields.push('images');
  }
  if (input.marketingHook !== undefined) {
    data.marketingHook = input.marketingHook || null;
    changedFields.push('marketingHook');
  }
  if (input.reviewNote !== undefined) {
    data.reviewNote = input.reviewNote || null;
    changedFields.push('reviewNote');
  }
  if (input.isFeatured !== undefined && input.isFeatured !== existing.isFeatured) {
    data.isFeatured = input.isFeatured;
    changedFields.push('isFeatured');
  }
  if (input.isUrgent !== undefined && input.isUrgent !== existing.isUrgent) {
    data.isUrgent = input.isUrgent;
    changedFields.push('isUrgent');
  }
  if (input.isShadowBanned !== undefined && input.isShadowBanned !== existing.isShadowBanned) {
    data.isShadowBanned = input.isShadowBanned;
    changedFields.push('isShadowBanned');
  }

  const nextStatus = input.status ?? existing.status;
  if (input.status !== undefined && input.status !== existing.status) {
    data.status = input.status;
    changedFields.push('status');
  }

  if (nextStatus !== 'PUBLISHED') {
    if (existing.isTop || input.isTop) {
      data.isTop = false;
      data.topExpireAt = null;
      changedFields.push('isTop');
    }
  } else if (input.isTop !== undefined) {
    data.isTop = input.isTop;
    changedFields.push('isTop');
    if (input.isTop) {
      data.topScope = input.topScope ?? existing.topScope ?? 'CITY';
      if (!existing.topExpireAt || existing.topExpireAt <= now) {
        data.topExpireAt = new Date(now.getTime() + 7 * 86_400_000);
      }
    } else {
      data.topExpireAt = null;
      data.topScope = null;
    }
  } else if (input.topScope !== undefined && existing.isTop) {
    data.topScope = input.topScope;
    changedFields.push('topScope');
  }

  if (input.refreshTimestamp) {
    data.refreshedAt = now;
    changedFields.push('refreshedAt');
  }

  return { data, changedFields: Array.from(new Set(changedFields)) };
}

export function aggregateCategoryStats(
  categories: CategoryMetaRow[],
  categoryRows: Array<{ category: string; _count: { _all: number } }>,
): { byParentCategory: Record<string, number>; byCategory: Record<string, number> } {
  const byParentCategory: Record<string, number> = {};
  const byCategory: Record<string, number> = {};

  for (const row of categoryRows) {
    const count = row._count._all;
    const resolved = resolveCategoryHierarchy(categories, row.category);
    byCategory[resolved.categoryId || row.category] =
      (byCategory[resolved.categoryId || row.category] ?? 0) + count;
    if (resolved.parentCategoryId) {
      byParentCategory[resolved.parentCategoryId] =
        (byParentCategory[resolved.parentCategoryId] ?? 0) + count;
    }
  }

  return { byParentCategory, byCategory };
}
