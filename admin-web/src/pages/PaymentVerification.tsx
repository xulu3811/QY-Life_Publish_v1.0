import React, { useEffect, useState } from 'react';
import { QrCode, CheckCircle2, XCircle, Upload, RefreshCw, Search } from 'lucide-react';
import api from '../utils/axios';

interface PaymentOrderRow {
  id: string;
  outTradeNo: string;
  type: string;
  skuCode: string | null;
  amountCents: number;
  amountYuan: string;
  status: string;
  payRemarkCode: string | null;
  paymentProofPreviewUrl: string | null;
  rejectReason: string | null;
  verifiedAt: string | null;
  createdAt: string;
  user: { id: string; nickname: string; phone: string; membershipTier: string };
  verifiedByAdmin?: { id: string; username: string } | null;
}

const STATUS_TABS = [
  { key: 'AWAITING_VERIFY', label: '待核销（用户已提交付款）' },
  { key: 'PENDING', label: '待付款' },
  { key: 'PAID', label: '已核销开通' },
  { key: 'REJECTED', label: '已驳回' },
  { key: 'ALL', label: '全部订单' },
];

export default function PaymentVerification() {
  const [qrUrl, setQrUrl] = useState('');
  const [merchantName, setMerchantName] = useState('清远同城官方收款商户');
  const [instructions, setInstructions] = useState('');
  const [savingQr, setSavingQr] = useState(false);

  const [statusTab, setStatusTab] = useState('AWAITING_VERIFY');
  const [query, setQuery] = useState('');
  const [orders, setOrders] = useState<PaymentOrderRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [previewImg, setPreviewImg] = useState<string | null>(null);

  const loadQrConfig = async () => {
    try {
      const res = await api.get('/admin/payments/wechat-qr');
      const d = res.data.data;
      setQrUrl(d.qrImageUrl || '');
      setMerchantName(d.merchantName || '清远同城官方收款商户');
      setInstructions(d.instructions || '');
    } catch {
      /* ignore */
    }
  };

  const loadOrders = async (status = statusTab, q = query) => {
    setLoading(true);
    try {
      const res = await api.get('/admin/payments/orders', { params: { status, q: q.trim() || undefined } });
      setOrders(res.data.data?.items ?? []);
    } catch (err) {
      console.error(err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadQrConfig();
  }, []);

  useEffect(() => {
    loadOrders(statusTab, query);
  }, [statusTab]);

  const handleUploadQrFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const form = new FormData();
    form.append('image', file);
    try {
      const res = await api.post('/upload/admin', form, {
        headers: { 'Content-Type': 'multipart/form-data' },
      });
      setQrUrl(res.data.data.url);
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { message?: string } } }).response?.data?.message || '上传失败';
      alert(msg);
    }
  };

  const handleSaveQr = async () => {
    if (!qrUrl.trim()) {
      alert('请先上传商户微信收款二维码图片');
      return;
    }
    setSavingQr(true);
    try {
      await api.put('/admin/payments/wechat-qr', {
        qrImageUrl: qrUrl.trim(),
        merchantName: merchantName.trim(),
        instructions: instructions.trim(),
      });
      alert('商户微信收款二维码已保存生效！');
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { message?: string } } }).response?.data?.message || '保存失败';
      alert(msg);
    } finally {
      setSavingQr(false);
    }
  };

  const handleConfirm = async (order: PaymentOrderRow) => {
    const okConfirm = window.confirm(
      `确认微信已收到 ¥${order.amountYuan}（核对码 ${order.payRemarkCode || '-'}）并立即为用户【${order.user.nickname}】开通 ${order.skuCode} 吗？`,
    );
    if (!okConfirm) return;
    try {
      const res = await api.post(`/admin/payments/orders/${order.id}/confirm`);
      alert(res.data.data?.summaryText || '收款已核销，会员/权益已即时开通并实时推送到用户客户端！');
      loadOrders();
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { message?: string } } }).response?.data?.message || '核销失败';
      alert(msg);
    }
  };

  const handleReject = async (order: PaymentOrderRow) => {
    const reason = window.prompt('请输入驳回原因（例如：未查询到对应备注码到账记录）：', '未核实到微信到账记录');
    if (!reason || !reason.trim()) return;
    try {
      await api.post(`/admin/payments/orders/${order.id}/reject`, { reason: reason.trim() });
      alert('已驳回并通知用户');
      loadOrders();
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { message?: string } } }).response?.data?.message || '操作失败';
      alert(msg);
    }
  };

  const renderStatusPill = (status: string) => {
    if (status === 'PAID') return <span className="md-pill md-pill-green">已核销开通</span>;
    if (status === 'AWAITING_VERIFY') return <span className="md-pill md-pill-yellow">待核销到账</span>;
    if (status === 'PENDING') return <span className="md-pill md-pill-blue">待付款</span>;
    if (status === 'REJECTED') return <span className="md-pill md-pill-red">已驳回</span>;
    return <span className="md-pill md-pill-gray">{status}</span>;
  };

  return (
    <div className="flex-col gap-5">
      {/* Merchant WeChat QR Config */}
      <div className="md-card">
        <div className="flex items-center justify-between mb-4">
          <div className="flex items-center gap-2">
            <QrCode size={20} color="var(--g-green)" />
            <h3 style={{ fontSize: 16 }}>商户微信收款二维码配置</h3>
          </div>
          <span className="md-pill md-pill-green">收款核实 → 秒级自动开通会员 + WS 推送客户端</span>
        </div>

        <div className="flex flex-wrap gap-5 items-center">
          <div
            style={{
              width: 150,
              height: 150,
              borderRadius: 12,
              border: '1px dashed var(--border-color)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              overflow: 'hidden',
              background: 'var(--bg-color)',
            }}
          >
            {qrUrl ? (
              <img src={qrUrl} alt="商户微信收款码" style={{ width: '100%', height: '100%', objectFit: 'contain' }} />
            ) : (
              <span className="text-muted">暂未上传收款码</span>
            )}
          </div>

          <div className="flex-col gap-3" style={{ flex: 1, minWidth: 280 }}>
            <div className="flex gap-2 items-center flex-wrap">
              <label className="md-btn md-btn-tonal">
                <Upload size={14} /> 上传微信收款二维码
                <input type="file" accept="image/png,image/jpeg,image/webp" hidden onChange={handleUploadQrFile} />
              </label>
              <input
                className="md-input"
                style={{ flex: 1, minWidth: 220 }}
                placeholder="或填入已上传的 HTTPS 收款码图片地址"
                value={qrUrl}
                onChange={(e) => setQrUrl(e.target.value)}
              />
            </div>

            <div className="flex gap-3 flex-wrap">
              <input
                className="md-input"
                style={{ width: 240 }}
                placeholder="收款商户名称"
                value={merchantName}
                onChange={(e) => setMerchantName(e.target.value)}
              />
              <input
                className="md-input"
                style={{ flex: 1, minWidth: 240 }}
                placeholder="用户扫码付款提示说明"
                value={instructions}
                onChange={(e) => setInstructions(e.target.value)}
              />
              <button className="md-btn md-btn-primary" disabled={savingQr} onClick={handleSaveQr}>
                {savingQr ? '保存中...' : '保存收款码配置'}
              </button>
            </div>
          </div>
        </div>
      </div>

      {/* Order Verification Queue */}
      <div className="md-card">
        <div className="flex items-center justify-between flex-wrap gap-3 mb-3">
          <div className="md-tabs" style={{ marginBottom: 0, borderBottom: 'none', paddingBottom: 0 }}>
            {STATUS_TABS.map((t) => (
              <button
                key={t.key}
                className={`md-tab ${statusTab === t.key ? 'active' : ''}`}
                onClick={() => setStatusTab(t.key)}
              >
                {t.label}
              </button>
            ))}
          </div>

          <div className="flex items-center gap-2">
            <input
              className="md-input"
              placeholder="搜 6 位核对码 / 订单号"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && loadOrders(statusTab, query)}
            />
            <button className="md-btn md-btn-tonal" onClick={() => loadOrders(statusTab, query)}>
              <Search size={14} /> 搜索
            </button>
            <button className="md-btn md-btn-outline" onClick={() => loadOrders(statusTab, query)}>
              <RefreshCw size={14} /> 刷新
            </button>
          </div>
        </div>

        <div className="md-table-wrap mt-3">
          <table className="md-table">
            <thead>
              <tr>
                <th>6 位付款核对码</th>
                <th>商品 SKU / 单号</th>
                <th>下单用户</th>
                <th>应付金额</th>
                <th>付款截图</th>
                <th>状态</th>
                <th>下单时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {loading ? (
                <tr><td colSpan={8} className="text-muted">加载中...</td></tr>
              ) : orders.length === 0 ? (
                <tr><td colSpan={8} className="text-muted">暂无匹配收款订单</td></tr>
              ) : (
                orders.map((o) => (
                  <tr key={o.id}>
                    <td>
                      <strong className="font-mono" style={{ fontSize: 15, color: 'var(--g-blue)' }}>
                        {o.payRemarkCode || '-'}
                      </strong>
                    </td>
                    <td>
                      <div><strong>{o.skuCode || o.type}</strong></div>
                      <div className="text-muted font-mono" style={{ fontSize: 11 }}>{o.outTradeNo}</div>
                    </td>
                    <td>
                      <div>{o.user.nickname}</div>
                      <div className="text-muted" style={{ fontSize: 12 }}>{o.user.phone}</div>
                    </td>
                    <td>
                      <strong style={{ color: 'var(--g-green)', fontSize: 15 }}>¥{o.amountYuan}</strong>
                    </td>
                    <td>
                      {o.paymentProofPreviewUrl ? (
                        <button className="md-btn md-btn-outline md-btn-sm" onClick={() => setPreviewImg(o.paymentProofPreviewUrl)}>
                          查看凭证
                        </button>
                      ) : (
                        <span className="text-muted">无截图</span>
                      )}
                    </td>
                    <td>{renderStatusPill(o.status)}</td>
                    <td className="text-muted">{new Date(o.createdAt).toLocaleString()}</td>
                    <td>
                      {['PENDING', 'AWAITING_VERIFY'].includes(o.status) ? (
                        <div className="flex gap-2">
                          <button className="md-btn md-btn-success md-btn-sm" onClick={() => handleConfirm(o)}>
                            <CheckCircle2 size={14} /> 确认收款并开通
                          </button>
                          <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleReject(o)}>
                            <XCircle size={14} /> 驳回
                          </button>
                        </div>
                      ) : (
                        <span className="text-muted">
                          {o.verifiedByAdmin ? `核销人: ${o.verifiedByAdmin.username}` : o.rejectReason || '-'}
                        </span>
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {previewImg && (
        <div className="md-modal-backdrop" onClick={() => setPreviewImg(null)}>
          <div className="md-modal" onClick={(e) => e.stopPropagation()} style={{ maxWidth: 460 }}>
            <div className="md-modal-header">
              <h3>用户微信付款凭证（5 分钟临时安全签名链接）</h3>
              <button className="md-btn md-btn-outline md-btn-sm" onClick={() => setPreviewImg(null)}>关闭</button>
            </div>
            <img src={previewImg} alt="付款凭证" style={{ width: '100%', borderRadius: 10 }} />
          </div>
        </div>
      )}
    </div>
  );
}
