import test from 'node:test';
import assert from 'node:assert/strict';
import {
  aggregateCategoryStats,
  buildPostUpdatePatch,
  buildPublishedPostsOrderBy,
  buildPublishedPostsWhere,
  expandCategoryIdsForFilter,
  normalizePublishedStatusMode,
  resolveCategoryHierarchy,
  updatePublishedPostSchema,
  batchPublishedPostsSchema,
  type CategoryMetaRow,
  type ExistingPostForPatch,
} from '../src/services/publishedPostsAdmin.js';

const SAMPLE_CATS: CategoryMetaRow[] = [
  { id: 'cat_1_idle', name: '个人闲置', parentId: null, isLeaf: false, isActive: true, sortOrder: 1 },
  { id: 'cat_1_idle_3c', name: '数码3C', parentId: 'cat_1_idle', isLeaf: true, isActive: true, sortOrder: 1 },
  { id: 'cat_4_fresh', name: '农特生鲜', parentId: null, isLeaf: false, isActive: true, sortOrder: 4 },
  { id: 'cat_4_fresh_veg', name: '时令蔬菜', parentId: 'cat_4_fresh', isLeaf: true, isActive: true, sortOrder: 2 },
  { id: 'cat_4_fresh_fruit', name: '清远鲜果', parentId: 'cat_4_fresh', isLeaf: true, isActive: true, sortOrder: 1 },
];

const SAMPLE_POST: ExistingPostForPatch = {
  id: 'post_1',
  userId: 'user_1',
  title: '清远直供 时令蔬菜',
  description: '清晨采摘新鲜送达',
  category: 'cat_4_fresh_veg',
  categoryId: 'cat_4_fresh_veg',
  listingType: 'GOODS',
  priceType: 'EXACT',
  priceCents: 400,
  priceMinCents: null,
  priceMaxCents: null,
  priceUnit: '元/斤',
  district: '清城区',
  town: '凤城街道',
  streetAddress: '人民一路 10 号',
  contactPhone: '13800138000',
  contactWechat: 'qyveg',
  images: '["https://43.163.203.127/uploads/a.jpg","https://43.163.203.127/uploads/b.jpg"]',
  marketingHook: null,
  reviewNote: null,
  isTop: false,
  topScope: null,
  topExpireAt: null,
  isFeatured: false,
  isUrgent: false,
  isShadowBanned: false,
  status: 'PUBLISHED',
};

test('resolveCategoryHierarchy resolves leaf, parent, and legacy prefix codes cleanly', () => {
  const leaf = resolveCategoryHierarchy(SAMPLE_CATS, 'cat_4_fresh_veg');
  assert.equal(leaf.categoryName, '时令蔬菜');
  assert.equal(leaf.parentCategoryId, 'cat_4_fresh');
  assert.equal(leaf.parentCategoryName, '农特生鲜');

  const parent = resolveCategoryHierarchy(SAMPLE_CATS, 'cat_4_fresh');
  assert.equal(parent.categoryName, '农特生鲜');
  assert.equal(parent.parentCategoryId, 'cat_4_fresh');

  const prefixFallback = resolveCategoryHierarchy(SAMPLE_CATS, 'cat_4_fresh_custom');
  assert.equal(prefixFallback.parentCategoryId, 'cat_4_fresh');
  assert.equal(prefixFallback.parentCategoryName, '农特生鲜');
});

test('expandCategoryIdsForFilter expands parent categories to all children and preserves leaf selection', () => {
  const byParent = expandCategoryIdsForFilter(SAMPLE_CATS, 'cat_4_fresh', undefined);
  assert.ok(byParent);
  assert.deepEqual(byParent.ids.sort(), ['cat_4_fresh', 'cat_4_fresh_fruit', 'cat_4_fresh_veg']);
  assert.equal(byParent.prefix, 'cat_4_fresh');

  const byLeaf = expandCategoryIdsForFilter(SAMPLE_CATS, 'cat_4_fresh', 'cat_4_fresh_veg');
  assert.ok(byLeaf);
  assert.deepEqual(byLeaf.ids, ['cat_4_fresh_veg']);
  assert.equal(byLeaf.prefix, null);

  assert.equal(expandCategoryIdsForFilter(SAMPLE_CATS, 'ALL', 'ALL'), null);
});

test('buildPublishedPostsWhere enforces CLASSIFIED non-dynamic scope and composes multi-dimensional filters', () => {
  assert.equal(normalizePublishedStatusMode(undefined), 'PUBLISHED');
  assert.equal(normalizePublishedStatusMode('garbage'), 'PUBLISHED');
  assert.equal(normalizePublishedStatusMode('taken_down'), 'TAKEN_DOWN');

  const where = buildPublishedPostsWhere(
    {
      status: 'PUBLISHED',
      parentCategory: 'cat_4_fresh',
      listingType: 'GOODS',
      publisherType: 'MERCHANT',
      district: '清城区',
      town: '凤城街道',
      tag: 'TOP',
      minPrice: 10,
      maxPrice: 99.5,
      q: '蔬菜',
    },
    SAMPLE_CATS,
  );

  const clauses = where.AND as Array<Record<string, unknown>>;
  assert.ok(Array.isArray(clauses));
  assert.deepEqual(clauses[0], { postType: 'CLASSIFIED' });
  assert.deepEqual(clauses[1], { category: { not: 'sys_dynamic' } });
  assert.deepEqual(clauses[2], { status: 'PUBLISHED' });
  assert.ok(clauses.some((c) => c.listingType === 'GOODS'));
  assert.ok(clauses.some((c) => c.publisherType === 'MERCHANT'));
  assert.ok(clauses.some((c) => c.district === '清城区'));
  assert.ok(clauses.some((c) => c.town === '凤城街道'));
  assert.ok(clauses.some((c) => c.isTop === true));
  assert.ok(
    clauses.some(
      (c) =>
        typeof c.priceCents === 'object' &&
        (c.priceCents as { gte?: number; lte?: number }).gte === 1000 &&
        (c.priceCents as { gte?: number; lte?: number }).lte === 9950,
    ),
  );
  assert.ok(clauses.some((c) => Array.isArray(c.OR)));

  assert.deepEqual(buildPublishedPostsOrderBy('views')[0], { viewCount: 'desc' });
  assert.deepEqual(buildPublishedPostsOrderBy('price_asc')[0], { priceCents: 'asc' });
  assert.deepEqual(buildPublishedPostsOrderBy('latest')[0], { createdAt: 'desc' });
});

test('buildPostUpdatePatch converts prices, updates textHash, handles images removal and top/takedown transitions', () => {
  const parsed = updatePublishedPostSchema.parse({
    title: '清远农家直供 时令有机蔬菜',
    category: 'cat_4_fresh_fruit',
    listingType: 'SERVICE',
    priceType: 'EXACT',
    price: 12.5,
    images: ['https://43.163.203.127/uploads/a.jpg'],
    isTop: true,
    topScope: 'DISTRICT',
    isFeatured: true,
    refreshTimestamp: true,
  });

  const now = new Date('2026-12-22T12:00:00.000Z');
  const { data, changedFields } = buildPostUpdatePatch(SAMPLE_POST, parsed, 'cat_4_fresh_fruit', now);

  assert.equal(data.title, '清远农家直供 时令有机蔬菜');
  assert.equal(data.priceCents, 1250);
  assert.equal(data.priceMinCents, null);
  assert.equal(data.images, '["https://43.163.203.127/uploads/a.jpg"]');
  assert.equal(data.isTop, true);
  assert.equal(data.topScope, 'DISTRICT');
  assert.ok(data.topExpireAt instanceof Date && data.topExpireAt.getTime() > now.getTime());
  assert.equal(data.isFeatured, true);
  assert.ok(typeof data.textHash === 'string' && data.textHash.length === 64);
  assert.ok(changedFields.includes('title'));
  assert.ok(changedFields.includes('category'));
  assert.ok(changedFields.includes('images'));
  assert.ok(changedFields.includes('refreshedAt'));

  // Taking down an active top post clears isTop and topExpireAt
  const takedown = buildPostUpdatePatch(
    { ...SAMPLE_POST, isTop: true, topExpireAt: new Date('2026-12-30T00:00:00Z') },
    updatePublishedPostSchema.parse({ status: 'TAKEN_DOWN' }),
    undefined,
    now,
  );
  assert.equal(takedown.data.status, 'TAKEN_DOWN');
  assert.equal(takedown.data.isTop, false);
  assert.equal(takedown.data.topExpireAt, null);
});

test('batchPublishedPostsSchema and aggregateCategoryStats enforce invariants accurately', () => {
  assert.throws(() =>
    batchPublishedPostsSchema.parse({ ids: ['p1'], action: 'SET_CATEGORY' }),
  );
  assert.throws(() =>
    batchPublishedPostsSchema.parse({ ids: ['p1'], action: 'SET_LISTING_TYPE' }),
  );
  assert.throws(() =>
    updatePublishedPostSchema.parse({ priceType: 'RANGE', priceMin: 500, priceMax: 100 }),
  );

  const okBatch = batchPublishedPostsSchema.parse({
    ids: ['p1', 'p2'],
    action: 'DELETE',
    reason: '批量清理重复广告',
  });
  assert.equal(okBatch.ids.length, 2);

  const stats = aggregateCategoryStats(SAMPLE_CATS, [
    { category: 'cat_4_fresh_veg', _count: { _all: 3 } },
    { category: 'cat_4_fresh_fruit', _count: { _all: 2 } },
    { category: 'cat_1_idle_3c', _count: { _all: 4 } },
  ]);
  assert.equal(stats.byParentCategory['cat_4_fresh'], 5);
  assert.equal(stats.byParentCategory['cat_1_idle'], 4);
  assert.equal(stats.byCategory['cat_4_fresh_veg'], 3);
  assert.equal(stats.byCategory['cat_1_idle_3c'], 4);
});
