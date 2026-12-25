import { useEffect, useState } from 'react';
import { Check, X, Ban, RefreshCw, ShieldCheck } from 'lucide-react';
import api from '../utils/axios';

interface PostRow {
  id: string;
  title: string;
  description: string;
  category: string | null;
  price: number | null;
  district: string | null;
  town: string | null;
  status: string;
  reviewNote: string | null;
  images: string[];
  createdAt: string;
  user?: { id: string; nickname: string; phone: string; realNameStatus: string };
}

const TABS = [
  { key: 'PENDING_MANUAL', label: '待人工审核' },
  { key: 'PUBLISHED', label: '已发布展示中' },
  { key: 'REJECTED', label: '已驳回' },
  { key: 'TAKEN_DOWN', label: '已违规下架' },
];

export default function ContentAudit() {
  const [status, setStatus] = useState('PENDING_MANUAL');
  const [page, setPage] = useState(1);
  const [total, setTotal] = useState(0);
  const [items, setItems] = useState<PostRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [requireRealName, setRequireRealName] = useState<boolean>(true);
  const [policyLoaded, setPolicyLoaded] = useState(false);
  const [savingPolicy, setSavingPolicy] = useState(false);

  const loadPolicy = async () => {
    try {
      const res = await api.get('/admin/config/publish-policy');
      if (typeof res.data.data?.requireRealNameForServicePublish === 'boolean') {
        setRequireRealName(res.data.data.requireRealNameForServicePublish);
      }
      setPolicyLoaded(true);
    } catch (err) {
      console.error(err);
    }
  };

  const togglePublishPolicy = async () => {
    if (savingPolicy) return;
    const nextVal = !requireRealName;
    setSavingPolicy(true);
    try {
      const res = await api.put('/admin/config/publish-policy', {
        requireRealNameForServicePublish: nextVal,
      });
      setRequireRealName(Boolean(res.data.data?.requireRealNameForServicePublish ?? nextVal));
      setPolicyLoaded(true);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '更新发布开关失败');
    } finally {
      setSavingPolicy(false);
    }
  };

  const load = async (s = status, p = page) => {
    setLoading(true);
    try {
      const res = await api.get('/admin/posts', { params: { status: s, page: p, pageSize: 20 } });
      setItems(res.data.data?.items ?? []);
      setTotal(res.data.data?.total ?? 0);
    } catch (err) {
      console.error(err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load(status, page);
  }, [status, page]);

  useEffect(() => {
    loadPolicy();
  }, []);

  const handleAudit = async (id: string, action: 'APPROVE' | 'REJECT' | 'TAKE_DOWN') => {
    let reason: string | undefined;
    if (action !== 'APPROVE') {
      const input = window.prompt(action === 'REJECT' ? '请输入驳回原因：' : '请输入强制下架原因：', '违反平台内容规范');
      if (!input || !input.trim()) return;
      reason = input.trim();
    }
    try {
      await api.post(`/admin/posts/${id}/audit`, { action, reason });
      load(status, page);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '审核失败');
    }
  };

  return (
    <div className="flex-col gap-4">
      <div className="md-card flex items-center justify-between flex-wrap gap-3">
        <div className="flex items-center gap-3">
          <ShieldCheck size={20} color={requireRealName ? 'var(--g-blue)' : 'var(--g-yellow)'} />
          <div>
            <div className="flex items-center gap-2">
              <strong>未实名用户禁止发布「商品/服务」开关</strong>
              <span className={`md-pill ${requireRealName ? 'md-pill-blue' : 'md-pill-yellow'}`}>
                {!policyLoaded ? '同步中...' : requireRealName ? '已开启 · 禁止未实名发布' : '已关闭 · 允许提审至审批中心'}
              </span>
            </div>
            <div className="text-muted" style={{ fontSize: 12, marginTop: 4 }}>
              {requireRealName
                ? '开关打开状态：禁止未实名认证用户发布「商品/服务」，无法提交到审批中心（与后端及清远同城 App 实时同步）。'
                : '开关关闭状态：允许未实名认证用户发布「商品/服务」，提交后将自动进入本审批中心「待人工审核」队列。'}
            </div>
          </div>
        </div>
        <button
          type="button"
          className={`md-btn ${requireRealName ? 'md-btn-primary' : 'md-btn-outline'}`}
          disabled={!policyLoaded || savingPolicy}
          onClick={togglePublishPolicy}
        >
          {savingPolicy ? '同步中...' : requireRealName ? '点击关闭（允许未实名提审）' : '点击开启（禁止未实名发布）'}
        </button>
      </div>

      <div className="md-card">
      <div className="flex items-center justify-between flex-wrap gap-3 mb-3">
        <div className="md-tabs" style={{ marginBottom: 0, borderBottom: 'none', paddingBottom: 0 }}>
          {TABS.map((t) => (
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
        <button className="md-btn md-btn-outline md-btn-sm" onClick={() => load(status, page)}>
          <RefreshCw size={14} /> 刷新（共 {total} 条）
        </button>
      </div>

      <div className="md-table-wrap">
        <table className="md-table">
          <thead>
            <tr>
              <th>标题与内容</th>
              <th>分类 / 区域</th>
              <th>发布者</th>
              <th>图片</th>
              <th>时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={6} className="text-muted">加载中...</td></tr>
            ) : items.length === 0 ? (
              <tr><td colSpan={6} className="text-muted">当前状态暂无信息</td></tr>
            ) : (
              items.map((p) => (
                <tr key={p.id}>
                  <td style={{ maxWidth: 340 }}>
                    <div><strong>{p.title}</strong></div>
                    <div className="text-muted" style={{ marginTop: 4 }}>{p.description.slice(0, 100)}</div>
                    {p.reviewNote && <div style={{ color: 'var(--g-red)', fontSize: 12, marginTop: 4 }}>备注：{p.reviewNote}</div>}
                  </td>
                  <td>
                    <span className="md-pill md-pill-blue">{(p.category || '未分类').replace(/^cat_/, '')}</span>
                    <div className="text-muted" style={{ marginTop: 4 }}>{[p.district, p.town].filter(Boolean).join(' · ') || '清远市'}</div>
                  </td>
                  <td>
                    <div>{p.user?.nickname || '-'}</div>
                    <div className="text-muted" style={{ fontSize: 12 }}>{p.user?.phone || ''}</div>
                  </td>
                  <td>
                    <div className="flex gap-2 flex-wrap">
                      {(p.images || []).slice(0, 3).map((img, idx) => (
                        <img
                          key={idx}
                          src={img}
                          alt=""
                          style={{ width: 48, height: 48, objectFit: 'cover', borderRadius: 6, border: '1px solid var(--border-color)' }}
                        />
                      ))}
                    </div>
                  </td>
                  <td className="text-muted">{new Date(p.createdAt).toLocaleString()}</td>
                  <td>
                    <div className="flex gap-2">
                      {status !== 'PUBLISHED' && (
                        <button className="md-btn md-btn-success md-btn-sm" onClick={() => handleAudit(p.id, 'APPROVE')}>
                          <Check size={13} /> 通过
                        </button>
                      )}
                      {status === 'PENDING_MANUAL' && (
                        <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleAudit(p.id, 'REJECT')}>
                          <X size={13} /> 驳回
                        </button>
                      )}
                      {status === 'PUBLISHED' && (
                        <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleAudit(p.id, 'TAKE_DOWN')}>
                          <Ban size={13} /> 下架
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      <div className="flex items-center justify-between mt-4">
        <span className="text-muted">第 {page} 页 · 共 {total} 条</span>
        <div className="flex gap-2">
          <button className="md-btn md-btn-outline md-btn-sm" disabled={page <= 1} onClick={() => setPage((x) => x - 1)}>上一页</button>
          <button className="md-btn md-btn-outline md-btn-sm" disabled={page * 20 >= total} onClick={() => setPage((x) => x + 1)}>下一页</button>
        </div>
      </div>
    </div>
    </div>
  );
}
