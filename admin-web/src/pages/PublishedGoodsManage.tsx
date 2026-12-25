import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Edit3,
  Trash2,
  EyeOff,
  RotateCcw,
  RefreshCw,
  Search,
  X,
  CheckSquare,
  Square,
  SlidersHorizontal,
} from 'lucide-react';
import api from '../utils/axios';

interface CategoryItem {
  id: string;
  name: string;
  parentId: string | null;
  isLeaf: boolean;
  isActive: boolean;
  sortOrder: number;
}

interface DistrictMeta {
  code: string;
  name: string;
  towns: string[];
}

interface PublishedPostRow {
  id: string;
  title: string;
  description: string;
  category: string;
  categoryId: string;
  categoryName: string;
  parentCategoryId: string;
  parentCategoryName: string;
  listingType: 'GOODS' | 'SERVICE';
  publisherType: 'INDIVIDUAL' | 'MERCHANT';
  status: string;
  priceType: 'EXACT' | 'RANGE' | 'NEGOTIABLE' | 'FREE';
  price: number | null;
  priceMin: number | null;
  priceMax: number | null;
  priceUnit: string | null;
  district: string | null;
  town: string | null;
  streetAddress: string | null;
  contactPhone: string | null;
  contactWechat: string | null;
  images: string[];
  marketingHook: string | null;
  reviewNote: string | null;
  isTop: boolean;
  topScope: 'TOWN' | 'DISTRICT' | 'CITY' | null;
  isFeatured: boolean;
  isUrgent: boolean;
  isShadowBanned: boolean;
  viewCount: number;
  contactRevealCount: number;
  refreshedAt: string;
  createdAt: string;
  user?: { id: string; nickname: string; phone?: string | null; realNameStatus?: string } | null;
}

interface StatsSummary {
  totalPublished: number;
  goodsCount: number;
  serviceCount: number;
  topCount: number;
  featuredCount: number;
  shadowBannedCount: number;
  byParentCategory: Record<string, number>;
  byCategory: Record<string, number>;
}

const STATUS_TABS = [
  { key: 'PUBLISHED', label: '已发布上线' },
  { key: 'TAKEN_DOWN', label: '已下架' },
  { key: 'PAUSED', label: '已暂停' },
  { key: 'EXPIRED', label: '已过期' },
  { key: 'ALL_APPROVED', label: '全部记录' },
];

function formatPrice(p: PublishedPostRow): string {
  const unit = p.priceUnit ? ` ${p.priceUnit}` : '';
  if (p.priceType === 'FREE') return '免费';
  if (p.priceType === 'NEGOTIABLE') return '面议';
  if (p.priceType === 'RANGE') {
    return `¥${p.priceMin ?? '-'} ~ ¥${p.priceMax ?? '-'}${unit}`;
  }
  return p.price !== null ? `¥${p.price}${unit}` : '面议';
}

export default function PublishedGoodsManage() {
  const [categories, setCategories] = useState<CategoryItem[]>([]);
  const [districts, setDistricts] = useState<DistrictMeta[]>([]);
  const [items, setItems] = useState<PublishedPostRow[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [stats, setStats] = useState<StatsSummary>({
    totalPublished: 0,
    goodsCount: 0,
    serviceCount: 0,
    topCount: 0,
    featuredCount: 0,
    shadowBannedCount: 0,
    byParentCategory: {},
    byCategory: {},
  });

  // Filters
  const [status, setStatus] = useState('PUBLISHED');
  const [parentCategory, setParentCategory] = useState('ALL');
  const [category, setCategory] = useState('ALL');
  const [listingType, setListingType] = useState('ALL');
  const [publisherType, setPublisherType] = useState('ALL');
  const [district, setDistrict] = useState('ALL');
  const [town, setTown] = useState('ALL');
  const [tag, setTag] = useState('ALL');
  const [sortBy, setSortBy] = useState('latest');
  const [query, setQuery] = useState('');
  const [minPrice, setMinPrice] = useState('');
  const [maxPrice, setMaxPrice] = useState('');

  // Batch selection
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [batchTargetCat, setBatchTargetCat] = useState('');

  // Edit modal state
  const [editing, setEditing] = useState<PublishedPostRow | null>(null);
  const [editForm, setEditForm] = useState<{
    title: string;
    description: string;
    parentCategoryId: string;
    category: string;
    listingType: 'GOODS' | 'SERVICE';
    status: 'PUBLISHED' | 'PAUSED' | 'TAKEN_DOWN';
    priceType: 'EXACT' | 'RANGE' | 'NEGOTIABLE' | 'FREE';
    price: string;
    priceMin: string;
    priceMax: string;
    priceUnit: string;
    district: string;
    town: string;
    streetAddress: string;
    contactPhone: string;
    contactWechat: string;
    images: string[];
    marketingHook: string;
    reviewNote: string;
    isTop: boolean;
    topScope: 'TOWN' | 'DISTRICT' | 'CITY';
    isFeatured: boolean;
    isUrgent: boolean;
    isShadowBanned: boolean;
    refreshTimestamp: boolean;
    notifyUser: boolean;
    reason: string;
  } | null>(null);

  const parentCategories = useMemo(
    () => categories.filter((c) => !c.parentId).sort((a, b) => a.sortOrder - b.sortOrder),
    [categories],
  );

  const childCategories = useMemo(
    () =>
      parentCategory === 'ALL'
        ? []
        : categories.filter((c) => c.parentId === parentCategory).sort((a, b) => a.sortOrder - b.sortOrder),
    [categories, parentCategory],
  );

  const currentTowns = useMemo(
    () => districts.find((d) => d.name === district)?.towns ?? [],
    [districts, district],
  );

  useEffect(() => {
    api
      .get('/admin/published-posts/meta')
      .then((res) => {
        const d = res.data.data;
        if (d) {
          setCategories(d.categories ?? []);
          setDistricts(d.districts ?? []);
        }
      })
      .catch(() => {});
  }, []);

  const loadList = useCallback(
    async (targetPage = page) => {
      setLoading(true);
      try {
        const res = await api.get('/admin/published-posts', {
          params: {
            status,
            ...(parentCategory !== 'ALL' ? { parentCategory } : {}),
            ...(category !== 'ALL' ? { category } : {}),
            ...(listingType !== 'ALL' ? { listingType } : {}),
            ...(publisherType !== 'ALL' ? { publisherType } : {}),
            ...(district !== 'ALL' ? { district } : {}),
            ...(town !== 'ALL' ? { town } : {}),
            ...(tag !== 'ALL' ? { tag } : {}),
            ...(query.trim() ? { q: query.trim() } : {}),
            ...(minPrice.trim() ? { minPrice: Number(minPrice) } : {}),
            ...(maxPrice.trim() ? { maxPrice: Number(maxPrice) } : {}),
            sortBy,
            page: targetPage,
            pageSize: 20,
          },
        });
        const d = res.data.data;
        setItems(d?.items ?? []);
        setTotal(d?.total ?? 0);
        if (d?.stats) setStats(d.stats);
        setSelectedIds([]);
      } catch (err) {
        console.error(err);
      } finally {
        setLoading(false);
      }
    },
    [status, parentCategory, category, listingType, publisherType, district, town, tag, query, minPrice, maxPrice, sortBy, page],
  );

  useEffect(() => {
    loadList(page);
  }, [loadList, page]);

  const resetFilters = () => {
    setStatus('PUBLISHED');
    setParentCategory('ALL');
    setCategory('ALL');
    setListingType('ALL');
    setPublisherType('ALL');
    setDistrict('ALL');
    setTown('ALL');
    setTag('ALL');
    setSortBy('latest');
    setQuery('');
    setMinPrice('');
    setMaxPrice('');
    setPage(1);
  };

  const openEditor = (p: PublishedPostRow) => {
    setEditing(p);
    setEditForm({
      title: p.title,
      description: p.description,
      parentCategoryId: p.parentCategoryId || parentCategories[0]?.id || '',
      category: p.categoryId || p.category,
      listingType: p.listingType === 'SERVICE' ? 'SERVICE' : 'GOODS',
      status: p.status === 'PAUSED' ? 'PAUSED' : p.status === 'TAKEN_DOWN' ? 'TAKEN_DOWN' : 'PUBLISHED',
      priceType: p.priceType || 'EXACT',
      price: p.price !== null ? String(p.price) : '',
      priceMin: p.priceMin !== null ? String(p.priceMin) : '',
      priceMax: p.priceMax !== null ? String(p.priceMax) : '',
      priceUnit: p.priceUnit ?? '',
      district: p.district ?? '',
      town: p.town ?? '',
      streetAddress: p.streetAddress ?? '',
      contactPhone: p.contactPhone ?? '',
      contactWechat: p.contactWechat ?? '',
      images: [...(p.images || [])],
      marketingHook: p.marketingHook ?? '',
      reviewNote: p.reviewNote ?? '',
      isTop: p.isTop,
      topScope: p.topScope || 'CITY',
      isFeatured: p.isFeatured,
      isUrgent: p.isUrgent,
      isShadowBanned: p.isShadowBanned,
      refreshTimestamp: false,
      notifyUser: false,
      reason: '',
    });
  };

  const handleSaveEdit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editing || !editForm) return;
    setSaving(true);
    try {
      const payload = {
        title: editForm.title.trim(),
        description: editForm.description.trim(),
        category: editForm.category,
        listingType: editForm.listingType,
        status: editForm.status,
        priceType: editForm.priceType,
        price: editForm.priceType === 'EXACT' && editForm.price.trim() !== '' ? Number(editForm.price) : null,
        priceMin: editForm.priceType === 'RANGE' && editForm.priceMin.trim() !== '' ? Number(editForm.priceMin) : null,
        priceMax: editForm.priceType === 'RANGE' && editForm.priceMax.trim() !== '' ? Number(editForm.priceMax) : null,
        priceUnit: editForm.priceUnit.trim(),
        district: editForm.district.trim(),
        town: editForm.town.trim(),
        streetAddress: editForm.streetAddress.trim(),
        contactPhone: editForm.contactPhone.trim(),
        contactWechat: editForm.contactWechat.trim(),
        images: editForm.images,
        marketingHook: editForm.marketingHook.trim(),
        reviewNote: editForm.reviewNote.trim(),
        isTop: editForm.isTop,
        topScope: editForm.isTop ? editForm.topScope : null,
        isFeatured: editForm.isFeatured,
        isUrgent: editForm.isUrgent,
        isShadowBanned: editForm.isShadowBanned,
        refreshTimestamp: editForm.refreshTimestamp,
        notifyUser: editForm.notifyUser,
        reason: editForm.reason.trim() || undefined,
      };
      const res = await api.put(`/admin/published-posts/${editing.id}`, payload);
      setFeedback(res.data?.message || '已保存修改');
      setEditing(null);
      setEditForm(null);
      loadList(page);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '保存失败');
    } finally {
      setSaving(false);
    }
  };

  const handleTakeDownOrRestore = async (p: PublishedPostRow) => {
    const isPublished = p.status === 'PUBLISHED';
    const reason = isPublished
      ? window.prompt(`请输入下架《${p.title}》的原因：`, '不符合平台展示规范，已暂时下架')
      : '管理员恢复上线展示';
    if (isPublished && (!reason || !reason.trim())) return;
    try {
      const res = await api.put(`/admin/published-posts/${p.id}`, {
        status: isPublished ? 'TAKEN_DOWN' : 'PUBLISHED',
        reviewNote: isPublished ? reason!.trim() : '',
        notifyUser: true,
        reason: reason?.trim(),
      });
      setFeedback(res.data?.message || '状态已更新');
      loadList(page);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '操作失败');
    }
  };

  const handleDelete = async (p: PublishedPostRow) => {
    const reason = window.prompt(`确认永久物理删除《${p.title}》？此操作不可撤销，请输入删除原因：`, '违规/无效信息永久清理');
    if (!reason || !reason.trim()) return;
    try {
      const res = await api.delete(`/admin/published-posts/${p.id}`, { params: { reason: reason.trim() } });
      setFeedback(res.data?.message || '已永久删除');
      loadList(page);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '删除失败');
    }
  };

  const handleBatch = async (action: 'TAKE_DOWN' | 'DELETE' | 'RESTORE' | 'SET_CATEGORY') => {
    if (selectedIds.length === 0) return;
    let reason = '';
    if (action === 'DELETE' || action === 'TAKE_DOWN') {
      const input = window.prompt(
        action === 'DELETE'
          ? `确认永久删除所选 ${selectedIds.length} 条商品/服务？不可撤销！请输入原因：`
          : `确认批量下架所选 ${selectedIds.length} 条商品/服务？请输入原因：`,
        action === 'DELETE' ? '批量清理违规/失效信息' : '平台批量合规治理下架',
      );
      if (!input || !input.trim()) return;
      reason = input.trim();
    }
    if (action === 'SET_CATEGORY' && !batchTargetCat) {
      alert('请先在下拉框选择目标子分类');
      return;
    }
    try {
      const res = await api.post('/admin/published-posts/batch', {
        ids: selectedIds,
        action,
        reason: reason || undefined,
        ...(action === 'SET_CATEGORY' ? { category: batchTargetCat } : {}),
      });
      setFeedback(res.data?.message || '批量操作完成');
      loadList(page);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '批量操作失败');
    }
  };

  const toggleSelect = (id: string) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
  };

  const toggleSelectAll = () => {
    if (selectedIds.length === items.length && items.length > 0) {
      setSelectedIds([]);
    } else {
      setSelectedIds(items.map((i) => i.id));
    }
  };

  const editChildCats = useMemo(() => {
    if (!editForm) return [];
    return categories.filter((c) => c.parentId === editForm.parentCategoryId).sort((a, b) => a.sortOrder - b.sortOrder);
  }, [categories, editForm]);

  const editTowns = useMemo(() => {
    if (!editForm?.district) return [];
    return districts.find((d) => d.name === editForm.district)?.towns ?? [];
  }, [districts, editForm]);

  return (
    <div className="flex-col gap-4">
      {/* 顶部概览与统计 */}
      <div className="md-card flex items-center justify-between flex-wrap gap-3">
        <div>
          <strong>已发布「商品/服务」全量治理中心</strong>
          <div className="text-muted" style={{ fontSize: 12, marginTop: 4 }}>
            线上展示 <strong>{stats.totalPublished}</strong> 条（商品 {stats.goodsCount} · 服务 {stats.serviceCount} · 置顶 {stats.topCount} · 精选 {stats.featuredCount} · 限流 {stats.shadowBannedCount}）
          </div>
        </div>
        <div className="flex gap-2">
          <button className="md-btn md-btn-outline md-btn-sm" onClick={resetFilters}>
            <SlidersHorizontal size={14} /> 重置筛选
          </button>
          <button className="md-btn md-btn-outline md-btn-sm" onClick={() => loadList(page)}>
            <RefreshCw size={14} /> 刷新（匹配 {total} 条）
          </button>
        </div>
      </div>

      {feedback && (
        <div
          style={{
            padding: '10px 14px',
            borderRadius: 10,
            background: 'var(--g-green-light)',
            color: 'var(--g-green)',
            fontSize: 13,
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
          }}
        >
          <span>{feedback}</span>
          <button className="md-btn md-btn-sm" onClick={() => setFeedback(null)}>
            关闭
          </button>
        </div>
      )}

      {/* 分类查询 + 多维筛选面板 */}
      <div className="md-card flex-col gap-3">
        <div className="md-tabs" style={{ marginBottom: 0, borderBottom: 'none', paddingBottom: 0 }}>
          {STATUS_TABS.map((t) => (
            <button
              key={t.key}
              className={`md-tab ${status === t.key ? 'active' : ''}`}
              onClick={() => {
                setStatus(t.key);
                setPage(1);
              }}
            >
              {t.label}
            </button>
          ))}
        </div>

        {/* 一级大类筛选芯片 */}
        <div className="flex gap-2 flex-wrap items-center">
          <button
            className={`md-btn md-btn-sm ${parentCategory === 'ALL' ? 'md-btn-primary' : 'md-btn-outline'}`}
            onClick={() => {
              setParentCategory('ALL');
              setCategory('ALL');
              setPage(1);
            }}
          >
            全部大类 ({stats.totalPublished})
          </button>
          {parentCategories.map((c) => (
            <button
              key={c.id}
              className={`md-btn md-btn-sm ${parentCategory === c.id ? 'md-btn-primary' : 'md-btn-outline'}`}
              onClick={() => {
                setParentCategory(c.id);
                setCategory('ALL');
                setPage(1);
              }}
            >
              {c.name} ({stats.byParentCategory[c.id] ?? 0})
            </button>
          ))}
        </div>

        {/* 二级细分子类 */}
        {childCategories.length > 0 && (
          <div className="flex gap-2 flex-wrap items-center">
            <button
              className={`md-btn md-btn-sm ${category === 'ALL' ? 'md-btn-primary' : 'md-btn-outline'}`}
              onClick={() => {
                setCategory('ALL');
                setPage(1);
              }}
            >
              全部子类
            </button>
            {childCategories.map((c) => (
              <button
                key={c.id}
                className={`md-btn md-btn-sm ${category === c.id ? 'md-btn-primary' : 'md-btn-outline'}`}
                onClick={() => {
                  setCategory(c.id);
                  setPage(1);
                }}
              >
                {c.name} ({stats.byCategory[c.id] ?? 0})
              </button>
            ))}
          </div>
        )}

        {/* 多维下拉筛选 + 关键词搜索 */}
        <div className="flex gap-2 flex-wrap items-center">
          <input
            className="md-input"
            style={{ minWidth: 230, flex: 1 }}
            placeholder="搜标题 / 描述 / 乡镇 / 发布人 / 手机号 / ID..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                setPage(1);
                loadList(1);
              }
            }}
          />
          <select className="md-select" value={listingType} onChange={(e) => { setListingType(e.target.value); setPage(1); }}>
            <option value="ALL">全部类型</option>
            <option value="GOODS">商品 (GOODS)</option>
            <option value="SERVICE">服务 (SERVICE)</option>
          </select>
          <select className="md-select" value={publisherType} onChange={(e) => { setPublisherType(e.target.value); setPage(1); }}>
            <option value="ALL">全部身份</option>
            <option value="INDIVIDUAL">个人发布</option>
            <option value="MERCHANT">蓝V商家</option>
          </select>
          <select
            className="md-select"
            value={district}
            onChange={(e) => {
              setDistrict(e.target.value);
              setTown('ALL');
              setPage(1);
            }}
          >
            <option value="ALL">全部区县</option>
            {districts.map((d) => (
              <option key={d.name} value={d.name}>
                {d.name}
              </option>
            ))}
          </select>
          {currentTowns.length > 0 && (
            <select className="md-select" value={town} onChange={(e) => { setTown(e.target.value); setPage(1); }}>
              <option value="ALL">全部乡镇</option>
              {currentTowns.map((t) => (
                <option key={t} value={t}>
                  {t}
                </option>
              ))}
            </select>
          )}
          <select className="md-select" value={tag} onChange={(e) => { setTag(e.target.value); setPage(1); }}>
            <option value="ALL">全部标牌</option>
            <option value="TOP">置顶中</option>
            <option value="FEATURED">精选推荐</option>
            <option value="URGENT">加急</option>
            <option value="SHADOW_BANNED">隐身限流</option>
          </select>
          <select className="md-select" value={sortBy} onChange={(e) => { setSortBy(e.target.value); setPage(1); }}>
            <option value="latest">最新发布</option>
            <option value="refreshed">最近擦亮</option>
            <option value="views">浏览最高</option>
            <option value="price_asc">价格升序</option>
            <option value="price_desc">价格降序</option>
          </select>
          <input
            className="md-input"
            style={{ width: 90 }}
            type="number"
            min="0"
            placeholder="最低价"
            value={minPrice}
            onChange={(e) => setMinPrice(e.target.value)}
          />
          <input
            className="md-input"
            style={{ width: 90 }}
            type="number"
            min="0"
            placeholder="最高价"
            value={maxPrice}
            onChange={(e) => setMaxPrice(e.target.value)}
          />
          <button
            className="md-btn md-btn-primary md-btn-sm"
            onClick={() => {
              setPage(1);
              loadList(1);
            }}
          >
            <Search size={14} /> 检索
          </button>
        </div>

        {/* 批量操作条 */}
        {selectedIds.length > 0 && (
          <div
            style={{
              padding: '10px 14px',
              borderRadius: 10,
              background: 'var(--md-surface-2, #f1f5f9)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              flexWrap: 'wrap',
              gap: 10,
            }}
          >
            <strong>已勾选 {selectedIds.length} 条商品/服务</strong>
            <div className="flex gap-2 flex-wrap items-center">
              <select className="md-select" value={batchTargetCat} onChange={(e) => setBatchTargetCat(e.target.value)}>
                <option value="">选择目标分类...</option>
                {categories
                  .filter((c) => c.isLeaf)
                  .map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name} ({c.id})
                    </option>
                  ))}
              </select>
              <button className="md-btn md-btn-outline md-btn-sm" onClick={() => handleBatch('SET_CATEGORY')}>
                批量迁移分类
              </button>
              {status === 'TAKEN_DOWN' || status === 'PAUSED' ? (
                <button className="md-btn md-btn-success md-btn-sm" onClick={() => handleBatch('RESTORE')}>
                  批量恢复上线
                </button>
              ) : (
                <button className="md-btn md-btn-outline md-btn-sm" onClick={() => handleBatch('TAKE_DOWN')}>
                  批量下架
                </button>
              )}
              <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleBatch('DELETE')}>
                批量永久删除
              </button>
            </div>
          </div>
        )}

        {/* 数据表 */}
        <div className="md-table-wrap">
          <table className="md-table">
            <thead>
              <tr>
                <th style={{ width: 36 }}>
                  <button
                    type="button"
                    style={{ background: 'none', border: 'none', cursor: 'pointer' }}
                    onClick={toggleSelectAll}
                    title="全选/取消全选"
                  >
                    {selectedIds.length === items.length && items.length > 0 ? <CheckSquare size={16} /> : <Square size={16} />}
                  </button>
                </th>
                <th>标题与描述</th>
                <th>分类 / 类型</th>
                <th>价格 / 区域</th>
                <th>发布者与数据</th>
                <th>配图</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {loading ? (
                <tr>
                  <td colSpan={7} className="text-muted">
                    加载中...
                  </td>
                </tr>
              ) : items.length === 0 ? (
                <tr>
                  <td colSpan={7} className="text-muted">
                    当前筛选条件下暂无已发布商品/服务信息
                  </td>
                </tr>
              ) : (
                items.map((p) => {
                  const checked = selectedIds.includes(p.id);
                  return (
                    <tr key={p.id}>
                      <td>
                        <button
                          type="button"
                          style={{ background: 'none', border: 'none', cursor: 'pointer' }}
                          onClick={() => toggleSelect(p.id)}
                        >
                          {checked ? <CheckSquare size={16} /> : <Square size={16} />}
                        </button>
                      </td>
                      <td style={{ maxWidth: 320 }}>
                        <div className="flex items-center gap-1 flex-wrap">
                          <strong>{p.title}</strong>
                          {p.isTop && <span className="md-pill md-pill-yellow">置顶</span>}
                          {p.isFeatured && <span className="md-pill md-pill-green">精选</span>}
                          {p.isUrgent && <span className="md-pill md-pill-red">加急</span>}
                          {p.isShadowBanned && <span className="md-pill md-pill-red">限流</span>}
                        </div>
                        <div className="text-muted" style={{ fontSize: 12, marginTop: 4 }}>
                          {p.description.slice(0, 90)}
                        </div>
                        {p.reviewNote && (
                          <div style={{ fontSize: 11, color: 'var(--g-red)', marginTop: 3 }}>备注：{p.reviewNote}</div>
                        )}
                      </td>
                      <td>
                        <div className="flex gap-1 flex-wrap">
                          <span className="md-pill md-pill-blue">
                            {p.listingType === 'SERVICE' ? '服务' : '商品'}
                          </span>
                          <span className="md-pill">
                            {p.parentCategoryName !== p.categoryName
                              ? `${p.parentCategoryName} · ${p.categoryName}`
                              : p.categoryName}
                          </span>
                        </div>
                      </td>
                      <td>
                        <div style={{ fontWeight: 700, color: 'var(--g-blue)' }}>{formatPrice(p)}</div>
                        <div className="text-muted" style={{ fontSize: 12, marginTop: 3 }}>
                          {[p.district, p.town].filter(Boolean).join(' · ') || '清远市'}
                        </div>
                      </td>
                      <td>
                        <div>
                          {p.user?.nickname || '-'}{' '}
                          {p.publisherType === 'MERCHANT' && <span className="md-pill md-pill-blue">蓝V</span>}
                        </div>
                        <div className="text-muted" style={{ fontSize: 11 }}>
                          {p.user?.phone || ''} {p.contactPhone ? `· 联系 ${p.contactPhone}` : ''}
                        </div>
                        <div className="text-muted" style={{ fontSize: 11 }}>
                          浏览 {p.viewCount} · {new Date(p.createdAt).toLocaleString()}
                        </div>
                      </td>
                      <td>
                        <div className="flex gap-1 flex-wrap">
                          {(p.images || []).slice(0, 3).map((img, i) => (
                            <img
                              key={i}
                              src={img}
                              alt=""
                              style={{ width: 42, height: 42, objectFit: 'cover', borderRadius: 6, border: '1px solid var(--border-color)' }}
                            />
                          ))}
                        </div>
                      </td>
                      <td>
                        <div className="flex gap-1 flex-wrap">
                          <button className="md-btn md-btn-outline md-btn-sm" onClick={() => openEditor(p)}>
                            <Edit3 size={13} /> 修改
                          </button>
                          <button className="md-btn md-btn-outline md-btn-sm" onClick={() => handleTakeDownOrRestore(p)}>
                            {p.status === 'PUBLISHED' ? <EyeOff size={13} /> : <RotateCcw size={13} />}
                            {p.status === 'PUBLISHED' ? '下架' : '恢复'}
                          </button>
                          <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleDelete(p)}>
                            <Trash2 size={13} /> 删除
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>

        <div className="flex items-center justify-between mt-2">
          <span className="text-muted">
            第 {page} 页 · 共 {total} 条
          </span>
          <div className="flex gap-2">
            <button className="md-btn md-btn-outline md-btn-sm" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>
              上一页
            </button>
            <button className="md-btn md-btn-outline md-btn-sm" disabled={page * 20 >= total} onClick={() => setPage((p) => p + 1)}>
              下一页
            </button>
          </div>
        </div>
      </div>

      {/* 编辑修改弹窗 */}
      {editing && editForm && (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            background: 'rgba(15, 23, 42, 0.55)',
            zIndex: 1000,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            padding: 16,
          }}
        >
          <div
            className="md-card"
            style={{
              width: '100%',
              maxWidth: 720,
              maxHeight: '90vh',
              overflowY: 'auto',
            }}
          >
            <div className="flex items-center justify-between mb-3">
              <div>
                <h3 style={{ margin: 0 }}>修改已发布商品/服务信息</h3>
                <div className="text-muted font-mono" style={{ fontSize: 11 }}>
                  ID: {editing.id}
                </div>
              </div>
              <button className="md-btn md-btn-outline md-btn-sm" onClick={() => { setEditing(null); setEditForm(null); }}>
                <X size={15} />
              </button>
            </div>

            <form onSubmit={handleSaveEdit} className="flex-col gap-3">
              <div>
                <label className="text-muted" style={{ fontSize: 12 }}>信息标题</label>
                <input
                  className="md-input"
                  style={{ width: '100%', marginTop: 4 }}
                  value={editForm.title}
                  onChange={(e) => setEditForm({ ...editForm, title: e.target.value })}
                  required
                  minLength={2}
                  maxLength={80}
                />
              </div>

              <div>
                <label className="text-muted" style={{ fontSize: 12 }}>详情描述</label>
                <textarea
                  className="md-input"
                  style={{ width: '100%', marginTop: 4 }}
                  rows={4}
                  value={editForm.description}
                  onChange={(e) => setEditForm({ ...editForm, description: e.target.value })}
                  required
                  minLength={2}
                />
              </div>

              <div className="flex gap-2 flex-wrap">
                <div style={{ flex: 1, minWidth: 160 }}>
                  <label className="text-muted" style={{ fontSize: 12 }}>一级大类</label>
                  <select
                    className="md-select"
                    style={{ width: '100%', marginTop: 4 }}
                    value={editForm.parentCategoryId}
                    onChange={(e) => {
                      const pid = e.target.value;
                      const firstChild = categories.find((c) => c.parentId === pid);
                      setEditForm({ ...editForm, parentCategoryId: pid, category: firstChild?.id || pid });
                    }}
                  >
                    {parentCategories.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </div>
                <div style={{ flex: 1, minWidth: 160 }}>
                  <label className="text-muted" style={{ fontSize: 12 }}>二级子类</label>
                  <select
                    className="md-select"
                    style={{ width: '100%', marginTop: 4 }}
                    value={editForm.category}
                    onChange={(e) => setEditForm({ ...editForm, category: e.target.value })}
                  >
                    {editChildCats.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </div>
                <div style={{ flex: 1, minWidth: 120 }}>
                  <label className="text-muted" style={{ fontSize: 12 }}>信息类型</label>
                  <select
                    className="md-select"
                    style={{ width: '100%', marginTop: 4 }}
                    value={editForm.listingType}
                    onChange={(e) => setEditForm({ ...editForm, listingType: e.target.value as 'GOODS' | 'SERVICE' })}
                  >
                    <option value="GOODS">商品</option>
                    <option value="SERVICE">服务</option>
                  </select>
                </div>
                <div style={{ flex: 1, minWidth: 120 }}>
                  <label className="text-muted" style={{ fontSize: 12 }}>状态</label>
                  <select
                    className="md-select"
                    style={{ width: '100%', marginTop: 4 }}
                    value={editForm.status}
                    onChange={(e) =>
                      setEditForm({ ...editForm, status: e.target.value as 'PUBLISHED' | 'PAUSED' | 'TAKEN_DOWN' })
                    }
                  >
                    <option value="PUBLISHED">已发布上线</option>
                    <option value="PAUSED">已暂停</option>
                    <option value="TAKEN_DOWN">已下架</option>
                  </select>
                </div>
              </div>

              <div className="flex gap-2 flex-wrap">
                <select
                  className="md-select"
                  value={editForm.priceType}
                  onChange={(e) =>
                    setEditForm({
                      ...editForm,
                      priceType: e.target.value as 'EXACT' | 'RANGE' | 'NEGOTIABLE' | 'FREE',
                    })
                  }
                >
                  <option value="EXACT">一口价</option>
                  <option value="RANGE">区间价</option>
                  <option value="NEGOTIABLE">面议</option>
                  <option value="FREE">免费</option>
                </select>
                {editForm.priceType === 'EXACT' && (
                  <input
                    className="md-input"
                    type="number"
                    step="0.01"
                    min="0"
                    placeholder="价格（元）"
                    value={editForm.price}
                    onChange={(e) => setEditForm({ ...editForm, price: e.target.value })}
                  />
                )}
                {editForm.priceType === 'RANGE' && (
                  <>
                    <input
                      className="md-input"
                      type="number"
                      step="0.01"
                      min="0"
                      placeholder="最低价（元）"
                      value={editForm.priceMin}
                      onChange={(e) => setEditForm({ ...editForm, priceMin: e.target.value })}
                    />
                    <input
                      className="md-input"
                      type="number"
                      step="0.01"
                      min="0"
                      placeholder="最高价（元）"
                      value={editForm.priceMax}
                      onChange={(e) => setEditForm({ ...editForm, priceMax: e.target.value })}
                    />
                  </>
                )}
                <input
                  className="md-input"
                  placeholder="单位（如 元/次）"
                  value={editForm.priceUnit}
                  onChange={(e) => setEditForm({ ...editForm, priceUnit: e.target.value })}
                />
              </div>

              <div className="flex gap-2 flex-wrap">
                <select
                  className="md-select"
                  value={editForm.district}
                  onChange={(e) => setEditForm({ ...editForm, district: e.target.value, town: '' })}
                >
                  <option value="">不限区县</option>
                  {districts.map((d) => (
                    <option key={d.name} value={d.name}>
                      {d.name}
                    </option>
                  ))}
                </select>
                <select
                  className="md-select"
                  value={editForm.town}
                  onChange={(e) => setEditForm({ ...editForm, town: e.target.value })}
                >
                  <option value="">不限乡镇</option>
                  {editTowns.map((t) => (
                    <option key={t} value={t}>
                      {t}
                    </option>
                  ))}
                </select>
                <input
                  className="md-input"
                  style={{ flex: 1 }}
                  placeholder="详细地址"
                  value={editForm.streetAddress}
                  onChange={(e) => setEditForm({ ...editForm, streetAddress: e.target.value })}
                />
              </div>

              <div className="flex gap-2 flex-wrap">
                <input
                  className="md-input"
                  style={{ flex: 1 }}
                  placeholder="联系电话"
                  value={editForm.contactPhone}
                  onChange={(e) => setEditForm({ ...editForm, contactPhone: e.target.value })}
                />
                <input
                  className="md-input"
                  style={{ flex: 1 }}
                  placeholder="微信号"
                  value={editForm.contactWechat}
                  onChange={(e) => setEditForm({ ...editForm, contactWechat: e.target.value })}
                />
              </div>

              {/* 配图删减 */}
              <div>
                <div className="text-muted" style={{ fontSize: 12, marginBottom: 6 }}>
                  配图（共 {editForm.images.length} 张，点击 × 可删减）
                </div>
                <div className="flex gap-2 flex-wrap">
                  {editForm.images.map((img, idx) => (
                    <div key={idx} style={{ position: 'relative' }}>
                      <img
                        src={img}
                        alt=""
                        style={{ width: 68, height: 68, objectFit: 'cover', borderRadius: 8, border: '1px solid var(--border-color)' }}
                      />
                      <button
                        type="button"
                        onClick={() =>
                          setEditForm({ ...editForm, images: editForm.images.filter((_, i) => i !== idx) })
                        }
                        style={{
                          position: 'absolute',
                          top: -6,
                          right: -6,
                          width: 20,
                          height: 20,
                          borderRadius: '50%',
                          border: 'none',
                          background: 'var(--g-red)',
                          color: '#fff',
                          cursor: 'pointer',
                          fontSize: 12,
                        }}
                      >
                        ×
                      </button>
                    </div>
                  ))}
                </div>
              </div>

              <div className="flex gap-4 flex-wrap items-center">
                <label className="flex items-center gap-1">
                  <input
                    type="checkbox"
                    checked={editForm.isTop}
                    onChange={(e) => setEditForm({ ...editForm, isTop: e.target.checked })}
                  />
                  置顶展示
                </label>
                {editForm.isTop && (
                  <select
                    className="md-select"
                    value={editForm.topScope}
                    onChange={(e) =>
                      setEditForm({ ...editForm, topScope: e.target.value as 'TOWN' | 'DISTRICT' | 'CITY' })
                    }
                  >
                    <option value="TOWN">乡镇置顶</option>
                    <option value="DISTRICT">区县置顶</option>
                    <option value="CITY">全市置顶</option>
                  </select>
                )}
                <label className="flex items-center gap-1">
                  <input
                    type="checkbox"
                    checked={editForm.isFeatured}
                    onChange={(e) => setEditForm({ ...editForm, isFeatured: e.target.checked })}
                  />
                  精选推荐
                </label>
                <label className="flex items-center gap-1">
                  <input
                    type="checkbox"
                    checked={editForm.isUrgent}
                    onChange={(e) => setEditForm({ ...editForm, isUrgent: e.target.checked })}
                  />
                  加急
                </label>
                <label className="flex items-center gap-1">
                  <input
                    type="checkbox"
                    checked={editForm.isShadowBanned}
                    onChange={(e) => setEditForm({ ...editForm, isShadowBanned: e.target.checked })}
                  />
                  隐身限流
                </label>
                <label className="flex items-center gap-1">
                  <input
                    type="checkbox"
                    checked={editForm.refreshTimestamp}
                    onChange={(e) => setEditForm({ ...editForm, refreshTimestamp: e.target.checked })}
                  />
                  同时擦亮
                </label>
                <label className="flex items-center gap-1">
                  <input
                    type="checkbox"
                    checked={editForm.notifyUser}
                    onChange={(e) => setEditForm({ ...editForm, notifyUser: e.target.checked })}
                  />
                  通知发布者
                </label>
              </div>

              <div className="flex gap-2 flex-wrap">
                <input
                  className="md-input"
                  style={{ flex: 1 }}
                  placeholder="运营备注（可选）"
                  value={editForm.reviewNote}
                  onChange={(e) => setEditForm({ ...editForm, reviewNote: e.target.value })}
                />
                <input
                  className="md-input"
                  style={{ flex: 1 }}
                  placeholder="本次修改审计原因（可选）"
                  value={editForm.reason}
                  onChange={(e) => setEditForm({ ...editForm, reason: e.target.value })}
                />
              </div>

              <div className="flex justify-end gap-2 mt-2">
                <button
                  type="button"
                  className="md-btn md-btn-outline"
                  disabled={saving}
                  onClick={() => {
                    setEditing(null);
                    setEditForm(null);
                  }}
                >
                  取消
                </button>
                <button type="submit" className="md-btn md-btn-primary" disabled={saving}>
                  {saving ? '保存中...' : '保存修改'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
