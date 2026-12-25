import React, { useEffect, useState } from 'react';
import { Upload, Plus, Trash2, ShieldCheck } from 'lucide-react';
import api from '../utils/axios';

interface VersionRow {
  id: string;
  versionName: string;
  versionCode: number;
  downloadUrl: string;
  releaseNotes: string;
  isForced: boolean;
  isActive: boolean;
  fileSize: number | null;
  sha256: string | null;
  createdAt: string;
}

const HTTPS_REGEX = /^https:\/\/[^\s]+$/i;

export default function AppVersionManagement() {
  const [versions, setVersions] = useState<VersionRow[]>([]);
  const [uploading, setUploading] = useState(false);

  const [versionName, setVersionName] = useState('');
  const [versionCode, setVersionCode] = useState('');
  const [downloadUrl, setDownloadUrl] = useState('');
  const [sha256, setSha256] = useState('');
  const [fileSize, setFileSize] = useState<number | undefined>(undefined);
  const [releaseNotes, setReleaseNotes] = useState('');
  const [isForced, setIsForced] = useState(false);

  const load = async () => {
    const res = await api.get('/admin/versions');
    setVersions(res.data.data?.versions ?? []);
  };

  useEffect(() => {
    load();
  }, []);

  const handleUploadApk = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (!file.name.toLowerCase().endsWith('.apk')) {
      alert('仅允许上传 .apk 文件');
      return;
    }
    setUploading(true);
    try {
      const form = new FormData();
      form.append('apk', file);
      const res = await api.post('/upload/apk', form, {
        headers: { 'Content-Type': 'multipart/form-data' },
        timeout: 120000,
      });
      const d = res.data.data;
      setDownloadUrl(d.url);
      setSha256(d.sha256);
      setFileSize(d.fileSize);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '上传 APK 失败');
    } finally {
      setUploading(false);
    }
  };

  const handlePublish = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!HTTPS_REGEX.test(downloadUrl.trim())) {
      alert('安全限制：下载地址必须以 https:// 开头');
      return;
    }
    if (!/^[a-fA-F0-9]{64}$/.test(sha256.trim())) {
      alert('安全限制：必须填写 64 位 SHA-256 校验和以防止 OTA 供应链篡改');
      return;
    }
    try {
      await api.post('/admin/version', {
        versionName: versionName.trim(),
        versionCode: Number(versionCode),
        downloadUrl: downloadUrl.trim(),
        releaseNotes: releaseNotes.trim(),
        isForced,
        isActive: true,
        fileSize,
        sha256: sha256.trim(),
      });
      alert('安全 OTA 新版本已发布！');
      setVersionName('');
      setVersionCode('');
      setDownloadUrl('');
      setSha256('');
      setReleaseNotes('');
      load();
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '发布失败');
    }
  };

  const handleDelete = async (v: VersionRow) => {
    if (!window.confirm(`确认删除历史版本 v${v.versionName}？`)) return;
    try {
      await api.delete(`/admin/versions/${v.id}`);
      load();
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '删除失败');
    }
  };

  return (
    <div className="flex-col gap-5">
      <div className="md-card">
        <div className="flex items-center justify-between mb-4">
          <div className="flex items-center gap-2">
            <ShieldCheck size={20} color="var(--g-blue)" />
            <h3 style={{ fontSize: 16 }}>发布安全 OTA 新版本（强制 HTTPS + SHA-256 校验）</h3>
          </div>
          <label className="md-btn md-btn-tonal">
            <Upload size={14} /> {uploading ? '正在校验魔数并计算 SHA-256...' : '上传正式签名 APK'}
            <input type="file" accept=".apk" hidden onChange={handleUploadApk} disabled={uploading} />
          </label>
        </div>

        <form onSubmit={handlePublish} className="flex-col gap-3">
          <div className="md-grid md-grid-2">
            <input className="md-input" placeholder="版本号（如 2.00）" value={versionName} onChange={(e) => setVersionName(e.target.value)} required />
            <input className="md-input" type="number" placeholder="版本代码（整数，如 200）" value={versionCode} onChange={(e) => setVersionCode(e.target.value)} required />
          </div>
          <input className="md-input font-mono" placeholder="HTTPS 下载地址（必须 https:// 开头）" value={downloadUrl} onChange={(e) => setDownloadUrl(e.target.value)} required />
          <input className="md-input font-mono" placeholder="64 位 SHA-256 摘要（上传 APK 后自动计算）" value={sha256} onChange={(e) => setSha256(e.target.value)} required />
          <textarea className="md-textarea" rows={3} placeholder="版本更新日志" value={releaseNotes} onChange={(e) => setReleaseNotes(e.target.value)} required />
          <div className="flex items-center justify-between">
            <label className="flex items-center gap-2 text-muted">
              <input type="checkbox" checked={isForced} onChange={(e) => setIsForced(e.target.checked)} /> 设为强制更新
            </label>
            <button type="submit" className="md-btn md-btn-primary">
              <Plus size={14} /> 发布并推送版本
            </button>
          </div>
        </form>
      </div>

      <div className="md-card">
        <h3 className="mb-3" style={{ fontSize: 16 }}>历史版本列表</h3>
        <div className="md-table-wrap">
          <table className="md-table">
            <thead>
              <tr>
                <th>版本</th>
                <th>SHA-256 校验和</th>
                <th>下载地址</th>
                <th>状态</th>
                <th>发布时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {versions.map((v) => {
                const safeHref = HTTPS_REGEX.test(v.downloadUrl) ? v.downloadUrl : undefined;
                return (
                  <tr key={v.id}>
                    <td>
                      <strong>v{v.versionName}</strong> ({v.versionCode})
                      {v.isForced && <span className="md-pill md-pill-red" style={{ marginLeft: 6 }}>强制</span>}
                    </td>
                    <td className="font-mono text-muted" style={{ fontSize: 11 }}>
                      {v.sha256 ? `${v.sha256.slice(0, 16)}...` : '缺失'}
                    </td>
                    <td>
                      {safeHref ? (
                        <a href={safeHref} target="_blank" rel="noopener noreferrer">下载 APK</a>
                      ) : (
                        <span style={{ color: 'var(--g-red)' }}>非 HTTPS 链接已屏蔽</span>
                      )}
                    </td>
                    <td>
                      <span className={`md-pill ${v.isActive ? 'md-pill-green' : 'md-pill-gray'}`}>
                        {v.isActive ? '当前激活' : '历史版本'}
                      </span>
                    </td>
                    <td className="text-muted">{new Date(v.createdAt).toLocaleString()}</td>
                    <td>
                      {!v.isActive && (
                        <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleDelete(v)}>
                          <Trash2 size={13} /> 删除
                        </button>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
