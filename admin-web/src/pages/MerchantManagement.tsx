import { useEffect, useState } from 'react';
import { Check, X, Ban, Store } from 'lucide-react';
import api from '../utils/axios';

interface CertRow {
  id: string;
  userId: string;
  status: string;
  certType: string;
  storeName: string;
  categoryId: string;
  contactName: string;
  contactPhone: string;
  licensePreviewUrl: string | null;
  storePhotos: string[];
  rejectReason: string | null;
  createdAt: string;
  user: { id: string; nickname: string; phone: string };
}

interface MerchantRow {
  id: string;
  name: string;
  category: string | null;
  district: string | null;
  town: string | null;
  address: string;
  phone: string;
  status: string;
  createdAt: string;
}

export function MerchantManagement() {
  const [tab, setTab] = useState<'certify' | 'stores'>('certify');
  const [certStatus, setCertStatus] = useState('PENDING_REVIEW');
  const [certs, setCerts] = useState<CertRow[]>([]);
  const [merchants, setMerchants] = useState<MerchantRow[]>([]);
  const [loading, setLoading] = useState(false);

  const loadCerts = async (s = certStatus) => {
    setLoading(true);
    try {
      const res = await api.get('/admin/merchants/certify', { params: { status: s } });
      setCerts(res.data.data ?? []);
    } finally {
      setLoading(false);
    }
  };

  const loadStores = async () => {
    setLoading(true);
    try {
      const res = await api.get('/admin/merchants');
      setMerchants(res.data.data ?? []);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (tab === 'certify') loadCerts(certStatus);
    else loadStores();
  }, [tab, certStatus]);

  const handleCertAudit = async (id: string, action: 'APPROVE' | 'REJECT' | 'REVOKE') => {
    let reason: string | undefined;
    if (action !== 'APPROVE') {
      const input = window.prompt('请输入原因：', '营业执照或门店资料不符合要求');
      if (!input || !input.trim()) return;
      reason = input.trim();
    }
    try {
      await api.post(`/admin/merchants/certify/${id}/audit`, { action, reason });
      loadCerts(certStatus);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '审核失败');
    }
  };

  const toggleStore = async (m: MerchantRow) => {
    const next = m.status === 'active' ? 'offline' : 'active';
    await api.patch(`/admin/merchants/${m.id}/status`, { status: next });
    loadStores();
  };

  return (
    <div className="md-card">
      <div className="md-tabs">
        <button className={`md-tab ${tab === 'certify' ? 'active' : ''}`} onClick={() => setTab('certify')}>
          商家蓝 V 入驻审核
        </button>
        <button className={`md-tab ${tab === 'stores' ? 'active' : ''}`} onClick={() => setTab('stores')}>
          已认证商家门店管理
        </button>
      </div>

      {tab === 'certify' ? (
        <>
          <div className="flex gap-2 mb-4 flex-wrap">
            {[
              { key: 'PENDING_REVIEW', label: '待审核' },
              { key: 'APPROVED', label: '已通过' },
              { key: 'REJECTED', label: '已驳回' },
              { key: 'REVOKED', label: '已吊销' },
            ].map((s) => (
              <button
                key={s.key}
                className={`md-btn md-btn-sm ${certStatus === s.key ? 'md-btn-primary' : 'md-btn-outline'}`}
                onClick={() => setCertStatus(s.key)}
              >
                {s.label}
              </button>
            ))}
          </div>

          {loading ? (
            <div className="text-muted">加载中...</div>
          ) : certs.length === 0 ? (
            <div className="text-muted">当前状态暂无商家蓝 V 认证记录</div>
          ) : (
            <div className="flex-col gap-4">
              {certs.map((c) => (
                <div key={c.id} style={{ border: '1px solid var(--border-color)', borderRadius: 12, padding: 16 }}>
                  <div className="flex items-center justify-between flex-wrap gap-3">
                    <div>
                      <strong style={{ fontSize: 16 }}>{c.storeName}</strong>{' '}
                      <span className="md-pill md-pill-blue">{c.certType === 'ENTERPRISE' ? '企业' : '个体户'}</span>
                      <div className="text-muted" style={{ marginTop: 4 }}>
                        联系人：{c.contactName} ({c.contactPhone}) · 申请账号：{c.user.nickname} ({c.user.phone})
                      </div>
                    </div>
                    <div className="flex gap-2">
                      {c.status === 'PENDING_REVIEW' && (
                        <>
                          <button className="md-btn md-btn-success md-btn-sm" onClick={() => handleCertAudit(c.id, 'APPROVE')}>
                            <Check size={14} /> 批准蓝V
                          </button>
                          <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleCertAudit(c.id, 'REJECT')}>
                            <X size={14} /> 驳回
                          </button>
                        </>
                      )}
                      {c.status === 'APPROVED' && (
                        <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleCertAudit(c.id, 'REVOKE')}>
                          <Ban size={14} /> 吊销蓝V
                        </button>
                      )}
                    </div>
                  </div>

                  {c.licensePreviewUrl && (
                    <div className="mt-3">
                      <div className="text-muted mb-2" style={{ fontSize: 12 }}>营业执照（私有 5 分钟临时签名预览）：</div>
                      <img
                        src={c.licensePreviewUrl}
                        alt="营业执照"
                        style={{ maxWidth: 320, maxHeight: 220, borderRadius: 8, border: '1px solid var(--border-color)' }}
                      />
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </>
      ) : (
        <div className="md-table-wrap">
          <table className="md-table">
            <thead>
              <tr>
                <th>门店名称</th>
                <th>行业类目 / 区域</th>
                <th>联系电话</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {merchants.length === 0 ? (
                <tr><td colSpan={5} className="text-muted">暂无认证门店</td></tr>
              ) : (
                merchants.map((m) => (
                  <tr key={m.id}>
                    <td><Store size={14} style={{ verticalAlign: 'middle', marginRight: 6 }} /><strong>{m.name}</strong></td>
                    <td className="text-muted">{m.category || '-'} · {[m.district, m.town].filter(Boolean).join('/')}</td>
                    <td>{m.phone}</td>
                    <td>
                      <span className={`md-pill ${m.status === 'active' ? 'md-pill-green' : 'md-pill-gray'}`}>
                        {m.status === 'active' ? '正常展示' : '已下线'}
                      </span>
                    </td>
                    <td>
                      <button className="md-btn md-btn-outline md-btn-sm" onClick={() => toggleStore(m)}>
                        {m.status === 'active' ? '设为下线' : '恢复展示'}
                      </button>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
