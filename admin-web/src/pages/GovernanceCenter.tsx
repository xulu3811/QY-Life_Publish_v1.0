import React, { useEffect, useMemo, useState } from 'react';
import {
  Plus,
  Trash2,
  ShieldCheck,
  CheckCircle2,
  AlertTriangle,
  Search,
  Upload,
  FlaskConical,
  ShieldAlert,
} from 'lucide-react';
import api from '../utils/axios';

interface WordRow {
  id: string;
  word: string;
  category: string;
  level: number;
  createdAt: string;
}

interface CategoryMeta {
  code: string;
  label: string;
  shortLabel: string;
  defaultLevel: number;
  description: string;
}

interface SensitiveMetaResponse {
  categories: CategoryMeta[];
  counts: Record<string, number>;
  totalDb: number;
  totalBuiltin: number;
  activeEngineWords: number;
}

interface ModerationTestResult {
  pass: boolean;
  status: string;
  note?: string;
  matchedWords?: string[];
  categories?: string[];
  categoryLabels?: string[];
  level?: number;
}

interface ModerationLogRow {
  id: string;
  userId: string;
  action: string;
  content: string;
  matchedWords: string;
  level: number;
  result: string;
  createdAt: string;
  user?: { id: string; nickname: string; phone?: string | null };
}

interface ReportRow {
  id: string;
  targetType: string;
  targetId: string;
  reason: string;
  status: string;
  createdAt: string;
  reporter?: { id: string; nickname: string };
}

interface AuditLogRow {
  id: string;
  targetType: string;
  targetId: string;
  actionType: string;
  reason: string | null;
  ip: string | null;
  createdAt: string;
  admin: { id: string; username: string; role: string };
}

const FALLBACK_CATEGORIES: CategoryMeta[] = [
  { code: 'POLITICS', label: '政治（党和政府）', shortLabel: '涉政', defaultLevel: 3, description: '' },
  { code: 'TERRORISM', label: '恐怖极端', shortLabel: '涉恐', defaultLevel: 3, description: '' },
  { code: 'VIOLENCE', label: '暴力犯罪', shortLabel: '暴力', defaultLevel: 3, description: '' },
  { code: 'PORN', label: '色情低俗', shortLabel: '色情', defaultLevel: 2, description: '' },
  { code: 'GAMBLING', label: '赌博博彩', shortLabel: '赌博', defaultLevel: 3, description: '' },
  { code: 'RUMOR', label: '网络谣言', shortLabel: '谣言', defaultLevel: 2, description: '' },
  { code: 'PROFANITY', label: '脏话辱骂', shortLabel: '脏话', defaultLevel: 2, description: '' },
  { code: 'PERSONAL_NAME', label: '姓名与隐私', shortLabel: '姓名隐私', defaultLevel: 2, description: '' },
  { code: 'PROHIBITED', label: '违禁物品', shortLabel: '违禁', defaultLevel: 3, description: '' },
  { code: 'SCAM', label: '涉诈引流', shortLabel: '涉诈', defaultLevel: 2, description: '' },
  { code: 'GENERAL', label: '常规风控', shortLabel: '常规', defaultLevel: 1, description: '' },
];

const ACTION_LABELS: Record<string, string> = {
  PUBLISH_POST: '信息发布',
  UPDATE_POST: '编辑信息',
  PUBLISH_DYNAMIC: '同城动态',
  CHAT_MESSAGE: 'IM 私聊',
  UPDATE_NICKNAME: '修改昵称',
  MERCHANT_CERTIFY_STORE: '商家店名',
  MERCHANT_CERTIFY_CONTACT: '商家联系人',
  FRIEND_REQUEST: '好友验证',
};

export default function GovernanceCenter() {
  const [tab, setTab] = useState<'words' | 'moderation' | 'reports' | 'logs' | 'chain'>('words');
  const [words, setWords] = useState<WordRow[]>([]);
  const [meta, setMeta] = useState<SensitiveMetaResponse | null>(null);
  const [selectedCategory, setSelectedCategory] = useState<string>('ALL');
  const [searchText, setSearchText] = useState('');

  const [newWord, setNewWord] = useState('');
  const [newCategory, setNewCategory] = useState('POLITICS');
  const [newLevel, setNewLevel] = useState(3);
  const [feedback, setFeedback] = useState<string | null>(null);

  const [showBatch, setShowBatch] = useState(false);
  const [batchText, setBatchText] = useState('');
  const [batchCategory, setBatchCategory] = useState('POLITICS');
  const [batchLevel, setBatchLevel] = useState(3);

  const [testText, setTestText] = useState('');
  const [testResult, setTestResult] = useState<ModerationTestResult | null>(null);

  const [modLogs, setModLogs] = useState<ModerationLogRow[]>([]);
  const [reports, setReports] = useState<ReportRow[]>([]);
  const [logs, setLogs] = useState<AuditLogRow[]>([]);

  const [sessionId, setSessionId] = useState('');
  const [chainResult, setChainResult] = useState<{
    valid: boolean;
    checkedCount: number;
    brokenAtSeq?: number;
    reason?: string;
  } | null>(null);

  const categories = meta?.categories?.length ? meta.categories : FALLBACK_CATEGORIES;
  const categoryLabelMap = useMemo(() => {
    const m = new Map<string, CategoryMeta>();
    for (const c of categories) m.set(c.code, c);
    return m;
  }, [categories]);

  const loadWords = async (cat = selectedCategory, q = searchText) => {
    const [wordsRes, metaRes] = await Promise.all([
      api.get('/admin/sensitive-words', {
        params: {
          ...(cat && cat !== 'ALL' ? { category: cat } : {}),
          ...(q.trim() ? { q: q.trim() } : {}),
        },
      }),
      api.get('/admin/sensitive-words/meta').catch(() => null),
    ]);
    setWords(wordsRes.data.data ?? []);
    if (metaRes?.data?.data) {
      setMeta(metaRes.data.data);
    }
  };

  const loadModLogs = async () => {
    const res = await api.get('/admin/moderation-logs', { params: { pageSize: 50 } });
    setModLogs(res.data.data?.items ?? []);
  };

  const loadReports = async () => {
    const res = await api.get('/admin/reports', { params: { status: 'PENDING' } });
    setReports(res.data.data ?? []);
  };

  const loadLogs = async () => {
    const res = await api.get('/admin/audit-logs');
    setLogs(res.data.data?.items ?? []);
  };

  useEffect(() => {
    if (tab === 'words') loadWords().catch(() => {});
    if (tab === 'moderation') loadModLogs().catch(() => {});
    if (tab === 'reports') loadReports().catch(() => {});
    if (tab === 'logs') loadLogs().catch(() => {});
  }, [tab]);

  const handleCategoryChange = (code: string) => {
    setNewCategory(code);
    const defaultLv = categoryLabelMap.get(code)?.defaultLevel;
    if (defaultLv) setNewLevel(defaultLv);
  };

  const handleAddWord = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newWord.trim()) return;
    const res = await api.post('/admin/sensitive-words', {
      word: newWord.trim(),
      category: newCategory,
      level: newLevel,
    });
    setNewWord('');
    setFeedback(res.data?.message || '敏感词已入库并实时热重载生效');
    loadWords();
  };

  const handleBatchImport = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!batchText.trim()) return;
    const res = await api.post('/admin/sensitive-words/batch', {
      words: batchText,
      category: batchCategory,
      level: batchLevel,
    });
    setBatchText('');
    setShowBatch(false);
    setFeedback(res.data?.message || '批量导入完成并已热重载');
    loadWords();
  };

  const handleTestModeration = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!testText.trim()) return;
    const res = await api.post('/admin/sensitive-words/test', { content: testText.trim() });
    setTestResult(res.data?.data ?? null);
  };

  const handleDeleteWord = async (id: string) => {
    await api.delete(`/admin/sensitive-words/${id}`);
    loadWords();
  };

  const handleResolveReport = async (r: ReportRow, takeDownTarget: boolean) => {
    await api.post(`/admin/reports/${r.id}/resolve`, {
      status: takeDownTarget ? 'RESOLVED' : 'INVALID',
      takeDownTarget,
      note: takeDownTarget ? '核实违规已下架' : '经核查未违规',
    });
    loadReports();
  };

  const handleVerifyChain = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!sessionId.trim()) return;
    const res = await api.get(`/admin/chat/${encodeURIComponent(sessionId.trim())}/verify-chain`);
    setChainResult(res.data.data);
  };

  const getCategoryPillClass = (code: string) => {
    if (['POLITICS', 'TERRORISM', 'VIOLENCE', 'PROHIBITED'].includes(code)) return 'md-pill md-pill-red';
    if (['PORN', 'GAMBLING', 'PERSONAL_NAME', 'SCAM'].includes(code)) return 'md-pill md-pill-yellow';
    return 'md-pill md-pill-blue';
  };

  return (
    <div className="md-card">
      <div className="md-tabs">
        <button className={`md-tab ${tab === 'words' ? 'active' : ''}`} onClick={() => setTab('words')}>
          违法违规敏感词库
        </button>
        <button className={`md-tab ${tab === 'moderation' ? 'active' : ''}`} onClick={() => setTab('moderation')}>
          实时违规拦截日志
        </button>
        <button className={`md-tab ${tab === 'reports' ? 'active' : ''}`} onClick={() => setTab('reports')}>
          举报工单处置
        </button>
        <button className={`md-tab ${tab === 'logs' ? 'active' : ''}`} onClick={() => setTab('logs')}>
          不可篡改审计日志
        </button>
        <button className={`md-tab ${tab === 'chain' ? 'active' : ''}`} onClick={() => setTab('chain')}>
          IM 存证链验真
        </button>
      </div>

      {tab === 'words' && (
        <div className="flex-col gap-4">
          <div
            style={{
              padding: '12px 16px',
              borderRadius: 12,
              background: 'var(--md-surface-2, #f5f7fb)',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              flexWrap: 'wrap',
              gap: 10,
            }}
          >
            <div>
              <strong>商业级全链路合规风控引擎（繁简归一化 DFA + 隐私姓名/身份证/谣言规则）</strong>
              <div className="text-muted" style={{ fontSize: 12, marginTop: 4 }}>
                当前引擎实时生效 <strong>{meta?.activeEngineWords ?? words.length}</strong> 条词元（数据库 {meta?.totalDb ?? words.length} 条 / 内置底线 {meta?.totalBuiltin ?? 0} 条），覆盖帖子、动态、IM 聊天、昵称与商户入驻。
              </div>
            </div>
            <button
              type="button"
              className="md-btn md-btn-outline md-btn-sm"
              onClick={() => setShowBatch((v) => !v)}
            >
              <Upload size={14} /> {showBatch ? '收起批量导入' : '批量导入词库'}
            </button>
          </div>

          {feedback && (
            <div
              style={{
                padding: '10px 14px',
                borderRadius: 10,
                background: 'var(--g-green-light)',
                color: 'var(--g-green)',
                fontSize: 13,
              }}
            >
              {feedback}
            </div>
          )}

          {/* 单个敏感词新增 */}
          <form onSubmit={handleAddWord} className="flex gap-2 flex-wrap">
            <input
              className="md-input"
              placeholder="输入新敏感词（支持热更新）"
              value={newWord}
              onChange={(e) => setNewWord(e.target.value)}
              required
            />
            <select
              className="md-select"
              value={newCategory}
              onChange={(e) => handleCategoryChange(e.target.value)}
            >
              {categories.map((c) => (
                <option key={c.code} value={c.code}>
                  {c.label}
                </option>
              ))}
            </select>
            <select
              className="md-select"
              value={newLevel}
              onChange={(e) => setNewLevel(Number(e.target.value))}
            >
              <option value={1}>Level 1 (转人工复审)</option>
              <option value={2}>Level 2 (直接拦截拒绝)</option>
              <option value={3}>Level 3 (高危拒绝+实时告警)</option>
            </select>
            <button type="submit" className="md-btn md-btn-primary">
              <Plus size={14} /> 添加并热重载 DFA
            </button>
          </form>

          {/* 批量导入折叠面板 */}
          {showBatch && (
            <form
              onSubmit={handleBatchImport}
              style={{
                padding: 14,
                borderRadius: 12,
                border: '1px solid var(--md-border, #e2e8f0)',
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <div className="flex gap-2 flex-wrap items-center">
                <strong>批量入库敏感词</strong>
                <select
                  className="md-select"
                  value={batchCategory}
                  onChange={(e) => {
                    setBatchCategory(e.target.value);
                    const lv = categoryLabelMap.get(e.target.value)?.defaultLevel;
                    if (lv) setBatchLevel(lv);
                  }}
                >
                  {categories.map((c) => (
                    <option key={c.code} value={c.code}>
                      {c.label}
                    </option>
                  ))}
                </select>
                <select
                  className="md-select"
                  value={batchLevel}
                  onChange={(e) => setBatchLevel(Number(e.target.value))}
                >
                  <option value={1}>Level 1 (人工复审)</option>
                  <option value={2}>Level 2 (直接拦截)</option>
                  <option value={3}>Level 3 (高危告警)</option>
                </select>
              </div>
              <textarea
                className="md-input"
                rows={3}
                placeholder="每行一个敏感词，或使用中英文逗号/分号分隔（单次最多 500 个）"
                value={batchText}
                onChange={(e) => setBatchText(e.target.value)}
                required
              />
              <div>
                <button type="submit" className="md-btn md-btn-primary md-btn-sm">
                  <Upload size={13} /> 立即批量入库并热重载
                </button>
              </div>
            </form>
          )}

          {/* 在线合规模拟检测沙箱 */}
          <form
            onSubmit={handleTestModeration}
            style={{
              padding: 14,
              borderRadius: 12,
              border: '1px solid var(--md-border, #e2e8f0)',
              display: 'flex',
              flexDirection: 'column',
              gap: 10,
            }}
          >
            <div className="flex items-center gap-2">
              <FlaskConical size={16} />
              <strong>在线违规词模拟检测沙箱</strong>
              <span className="text-muted" style={{ fontSize: 12 }}>
                测试政治、恐怖、暴力、色情、赌博、谣言、脏话、真实姓名/身份证号、繁体插字绕过等拦截效果
              </span>
            </div>
            <div className="flex gap-2 flex-wrap">
              <input
                className="md-input"
                style={{ flex: 1, minWidth: 260 }}
                placeholder="输入任意测试文本（如“联系人王小明”、“六_合_彩特码”、“本地老师傅水电管道”）"
                value={testText}
                onChange={(e) => setTestText(e.target.value)}
              />
              <button type="submit" className="md-btn md-btn-outline">
                立即检测
              </button>
            </div>
            {testResult && (
              <div
                style={{
                  padding: '10px 14px',
                  borderRadius: 10,
                  background: testResult.pass ? 'var(--g-green-light)' : 'var(--g-red-light)',
                  color: testResult.pass ? 'var(--g-green)' : 'var(--g-red)',
                  fontSize: 13,
                }}
              >
                <div className="flex items-center gap-2">
                  {testResult.pass ? <CheckCircle2 size={16} /> : <AlertTriangle size={16} />}
                  <strong>
                    {testResult.status === 'REJECTED'
                      ? `已拦截（L${testResult.level}）：${testResult.note}`
                      : testResult.status === 'PENDING_MANUAL'
                        ? `转人工复审（L${testResult.level}）：${testResult.note}`
                        : '检测通过（合规内容，正常放行）'}
                  </strong>
                </div>
                {testResult.matchedWords && testResult.matchedWords.length > 0 && (
                  <div style={{ marginTop: 4, fontSize: 12 }}>
                    命中类别：{testResult.categoryLabels?.join('、') || '-'} ｜ 命中规则/词元：{testResult.matchedWords.join('、')}
                  </div>
                )}
              </div>
            )}
          </form>

          {/* 分类筛选芯片 + 关键词检索 */}
          <div className="flex gap-2 flex-wrap items-center">
            <button
              type="button"
              className={`md-btn md-btn-sm ${selectedCategory === 'ALL' ? 'md-btn-primary' : 'md-btn-outline'}`}
              onClick={() => {
                setSelectedCategory('ALL');
                loadWords('ALL', searchText).catch(() => {});
              }}
            >
              全部 ({meta?.totalDb ?? words.length})
            </button>
            {categories.map((c) => (
              <button
                key={c.code}
                type="button"
                className={`md-btn md-btn-sm ${selectedCategory === c.code ? 'md-btn-primary' : 'md-btn-outline'}`}
                onClick={() => {
                  setSelectedCategory(c.code);
                  loadWords(c.code, searchText).catch(() => {});
                }}
              >
                {c.shortLabel} ({meta?.counts?.[c.code] ?? 0})
              </button>
            ))}
          </div>

          <div className="flex gap-2 items-center">
            <input
              className="md-input"
              style={{ maxWidth: 280 }}
              placeholder="按关键字搜索词库..."
              value={searchText}
              onChange={(e) => setSearchText(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') loadWords(selectedCategory, searchText).catch(() => {});
              }}
            />
            <button
              type="button"
              className="md-btn md-btn-outline md-btn-sm"
              onClick={() => loadWords(selectedCategory, searchText).catch(() => {})}
            >
              <Search size={14} /> 检索
            </button>
          </div>

          <div className="md-table-wrap">
            <table className="md-table">
              <thead>
                <tr>
                  <th>敏感词</th>
                  <th>风险分类</th>
                  <th>处置级别</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {words.length === 0 ? (
                  <tr>
                    <td colSpan={4} className="text-muted">
                      当前筛选条件下暂无词条
                    </td>
                  </tr>
                ) : (
                  words.map((w) => (
                    <tr key={w.id}>
                      <td>
                        <strong>{w.word}</strong>
                      </td>
                      <td>
                        <span className={getCategoryPillClass(w.category)}>
                          {categoryLabelMap.get(w.category)?.label ?? w.category}
                        </span>
                      </td>
                      <td>
                        <span className={`md-pill ${w.level >= 2 ? 'md-pill-red' : 'md-pill-yellow'}`}>
                          Level {w.level}
                        </span>
                      </td>
                      <td>
                        <button
                          className="md-btn md-btn-danger md-btn-sm"
                          onClick={() => handleDeleteWord(w.id)}
                        >
                          <Trash2 size={13} /> 删除
                        </button>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === 'moderation' && (
        <div className="md-table-wrap">
          <table className="md-table">
            <thead>
              <tr>
                <th>时间</th>
                <th>触发用户</th>
                <th>业务场景</th>
                <th>命中类别与词元</th>
                <th>级别 / 处置</th>
                <th>原文摘录</th>
              </tr>
            </thead>
            <tbody>
              {modLogs.length === 0 ? (
                <tr>
                  <td colSpan={6} className="text-muted">
                    暂无违规拦截记录
                  </td>
                </tr>
              ) : (
                modLogs.map((m) => (
                  <tr key={m.id}>
                    <td className="text-muted">{new Date(m.createdAt).toLocaleString()}</td>
                    <td>
                      <strong>{m.user?.nickname || m.userId}</strong>
                      {m.user?.phone ? <div className="text-muted" style={{ fontSize: 11 }}>{m.user.phone}</div> : null}
                    </td>
                    <td>
                      <span className="md-pill md-pill-blue">{ACTION_LABELS[m.action] ?? m.action}</span>
                    </td>
                    <td style={{ maxWidth: 260, wordBreak: 'break-all' }}>{m.matchedWords}</td>
                    <td>
                      <span className={`md-pill ${m.level >= 2 ? 'md-pill-red' : 'md-pill-yellow'}`}>
                        <ShieldAlert size={12} style={{ marginRight: 3 }} />L{m.level} · {m.result}
                      </span>
                    </td>
                    <td className="text-muted" style={{ maxWidth: 280, wordBreak: 'break-all' }}>
                      {m.content}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      )}

      {tab === 'reports' && (
        <div className="md-table-wrap">
          <table className="md-table">
            <thead>
              <tr>
                <th>举报对象</th>
                <th>举报原因</th>
                <th>举报人</th>
                <th>时间</th>
                <th>处置</th>
              </tr>
            </thead>
            <tbody>
              {reports.length === 0 ? (
                <tr>
                  <td colSpan={5} className="text-muted">
                    暂无待处置举报工单
                  </td>
                </tr>
              ) : (
                reports.map((r) => (
                  <tr key={r.id}>
                    <td className="font-mono">
                      {r.targetType}:{r.targetId}
                    </td>
                    <td>{r.reason}</td>
                    <td>{r.reporter?.nickname || '-'}</td>
                    <td className="text-muted">{new Date(r.createdAt).toLocaleString()}</td>
                    <td>
                      <div className="flex gap-2">
                        <button
                          className="md-btn md-btn-danger md-btn-sm"
                          onClick={() => handleResolveReport(r, true)}
                        >
                          核实并下架
                        </button>
                        <button
                          className="md-btn md-btn-outline md-btn-sm"
                          onClick={() => handleResolveReport(r, false)}
                        >
                          忽略
                        </button>
                      </div>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      )}

      {tab === 'logs' && (
        <div className="md-table-wrap">
          <table className="md-table">
            <thead>
              <tr>
                <th>时间</th>
                <th>操作管理员</th>
                <th>动作类型</th>
                <th>目标对象</th>
                <th>原因</th>
                <th>IP</th>
              </tr>
            </thead>
            <tbody>
              {logs.map((l) => (
                <tr key={l.id}>
                  <td className="text-muted">{new Date(l.createdAt).toLocaleString()}</td>
                  <td>
                    <strong>{l.admin.username}</strong> ({l.admin.role})
                  </td>
                  <td>
                    <span className="md-pill md-pill-blue">{l.actionType}</span>
                  </td>
                  <td className="font-mono">
                    {l.targetType}:{l.targetId}
                  </td>
                  <td>{l.reason || '-'}</td>
                  <td className="font-mono text-muted">{l.ip || '-'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {tab === 'chain' && (
        <div className="flex-col gap-4">
          <p className="text-muted">
            输入任意聊天会话 ID（<code>ChatSession.id</code>），服务端将逐条严格校验 AES-256-GCM 密文完整性、单调 <code>seq</code> 连续性与级联 SHA-256 哈希链。
          </p>
          <form onSubmit={handleVerifyChain} className="flex gap-2">
            <input
              className="md-input font-mono"
              style={{ width: 320 }}
              placeholder="输入 ChatSession ID"
              value={sessionId}
              onChange={(e) => setSessionId(e.target.value)}
              required
            />
            <button type="submit" className="md-btn md-btn-primary">
              <ShieldCheck size={15} /> 执行密码学存证链验真
            </button>
          </form>

          {chainResult && (
            <div
              style={{
                padding: 16,
                borderRadius: 12,
                background: chainResult.valid ? 'var(--g-green-light)' : 'var(--g-red-light)',
                color: chainResult.valid ? 'var(--g-green)' : 'var(--g-red)',
              }}
            >
              <div className="flex items-center gap-2">
                <CheckCircle2 size={18} />
                <strong>
                  {chainResult.valid
                    ? `验真通过！共核验 ${chainResult.checkedCount} 条消息，存证哈希链 100% 完整无篡改。`
                    : `验真失败（中断于序号 seq=${chainResult.brokenAtSeq}）：${chainResult.reason}`}
                </strong>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
