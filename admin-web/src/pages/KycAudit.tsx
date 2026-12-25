import { useEffect, useState } from 'react';
import { Check, X, Shield } from 'lucide-react';
import api from '../utils/axios';

interface KycRow {
  id: string;
  userId: string;
  realName: string;
  idCardMasked: string;
  status: string;
  reviewNote: string | null;
  createdAt: string;
  frontPreviewUrl: string | null;
  backPreviewUrl: string | null;
  handheldPreviewUrl: string | null;
  user: { id: string; nickname: string; phone: string; realNameStatus: string };
}

export default function KycAudit() {
  const [status, setStatus] = useState('PENDING');
  const [items, setItems] = useState<KycRow[]>([]);
  const [loading, setLoading] = useState(false);

  const load = async (s = status) => {
    setLoading(true);
    try {
      const res = await api.get('/admin/kyc', { params: { status: s } });
      setItems(res.data.data?.items ?? []);
    } catch (err) {
      console.error(err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load(status);
  }, [status]);

  const handleAudit = async (id: string, action: 'APPROVE' | 'REJECT') => {
    let reason: string | undefined;
    if (action === 'REJECT') {
      const input = window.prompt('请输入驳回原因（驳回后系统将立即物理销毁原始证件照）：', '证件模糊或姓名与证件不符');
      if (!input || !input.trim()) return;
      reason = input.trim();
    }
    try {
      await api.post(`/admin/kyc/${id}/audit`, { action, reason });
      load(status);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '操作失败');
    }
  };

  return (
    <div className="md-card">
      <div className="flex items-center justify-between flex-wrap gap-3 mb-4">
        <div className="md-tabs" style={{ marginBottom: 0, borderBottom: 'none', paddingBottom: 0 }}>
          {[
            { key: 'PENDING', label: '待审核' },
            { key: 'APPROVED', label: '已认证' },
            { key: 'REJECTED', label: '已驳回（原图已销毁）' },
          ].map((t) => (
            <button key={t.key} className={`md-tab ${status === t.key ? 'active' : ''}`} onClick={() => setStatus(t.key)}>
              {t.label}
            </button>
          ))}
        </div>
        <span className="md-pill md-pill-green flex items-center gap-2">
          <Shield size={13} /> 身份证采用不可逆 HMAC 存储，证件照走 5 分钟私有签名流
        </span>
      </div>

      {loading ? (
        <div className="text-muted">加载中...</div>
      ) : items.length === 0 ? (
        <div className="text-muted">暂无记录</div>
      ) : (
        <div className="flex-col gap-4">
          {items.map((r) => (
            <div key={r.id} style={{ border: '1px solid var(--border-color)', borderRadius: 12, padding: 16 }}>
              <div className="flex items-center justify-between flex-wrap gap-3">
                <div>
                  <strong>{r.realName || '（已脱敏）'}</strong> ·{' '}
                  <span className="font-mono">{r.idCardMasked}</span>
                  <div className="text-muted" style={{ marginTop: 4 }}>
                    账号：{r.user.nickname} ({r.user.phone}) · 提交时间：{new Date(r.createdAt).toLocaleString()}
                  </div>
                </div>
                {r.status === 'PENDING' && (
                  <div className="flex gap-2">
                    <button className="md-btn md-btn-success md-btn-sm" onClick={() => handleAudit(r.id, 'APPROVE')}>
                      <Check size={14} /> 通过实名
                    </button>
                    <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleAudit(r.id, 'REJECT')}>
                      <X size={14} /> 驳回并销毁证件照
                    </button>
                  </div>
                )}
              </div>

              {r.status === 'PENDING' && (
                <div className="flex gap-3 flex-wrap mt-3">
                  {[
                    { label: '人像面', url: r.frontPreviewUrl },
                    { label: '国徽面', url: r.backPreviewUrl },
                    { label: '手持照', url: r.handheldPreviewUrl },
                  ]
                    .filter((x) => x.url)
                    .map((img) => (
                      <div key={img.label} className="flex-col gap-2">
                        <span className="text-muted" style={{ fontSize: 12 }}>{img.label}</span>
                        <img
                          src={img.url!}
                          alt={img.label}
                          style={{ width: 220, height: 140, objectFit: 'cover', borderRadius: 8, border: '1px solid var(--border-color)' }}
                        />
                      </div>
                    ))}
                </div>
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
