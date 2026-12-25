import React, { useEffect, useState } from 'react';
import { Plus, Edit2, Trash2 } from 'lucide-react';
import api from '../utils/axios';

interface CategoryRow {
  id: string;
  name: string;
  parentId: string | null;
  iconUrl: string | null;
  sortOrder: number;
  isLeaf: boolean;
  isActive: boolean;
  isHot: boolean;
  attributeSchema: string;
}

const ID_REGEX = /^[a-zA-Z0-9_]{2,64}$/;

export default function CategoryManagement() {
  const [list, setList] = useState<CategoryRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState<CategoryRow | null>(null);

  const [id, setId] = useState('');
  const [name, setName] = useState('');
  const [parentId, setParentId] = useState('');
  const [sortOrder, setSortOrder] = useState(0);
  const [isLeaf, setIsLeaf] = useState(false);
  const [isActive, setIsActive] = useState(true);
  const [attributeSchema, setAttributeSchema] = useState('[]');

  const load = async () => {
    setLoading(true);
    try {
      const res = await api.get('/admin/categories');
      setList(res.data.data ?? []);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const openCreate = () => {
    setEditing(null);
    setId('');
    setName('');
    setParentId('');
    setSortOrder(0);
    setIsLeaf(false);
    setIsActive(true);
    setAttributeSchema('[]');
    setModalOpen(true);
  };

  const openEdit = (c: CategoryRow) => {
    setEditing(c);
    setId(c.id);
    setName(c.name);
    setParentId(c.parentId || '');
    setSortOrder(c.sortOrder);
    setIsLeaf(c.isLeaf);
    setIsActive(c.isActive);
    setAttributeSchema(c.attributeSchema || '[]');
    setModalOpen(true);
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editing && !ID_REGEX.test(id.trim())) {
      alert('分类 ID 仅允许 2-64 位英文字母、数字与下划线');
      return;
    }
    try {
      const parsed = JSON.parse(attributeSchema);
      if (!Array.isArray(parsed)) throw new Error();
    } catch {
      alert('动态表单 attributeSchema 必须是合法 JSON 数组');
      return;
    }

    try {
      if (editing) {
        await api.put(`/admin/categories/${editing.id}`, {
          name: name.trim(),
          sortOrder: Number(sortOrder) || 0,
          isLeaf,
          isActive,
          attributeSchema,
        });
      } else {
        await api.post('/admin/categories', {
          id: id.trim(),
          name: name.trim(),
          parentId: parentId.trim() || null,
          sortOrder: Number(sortOrder) || 0,
          isLeaf,
          isActive,
          attributeSchema,
        });
      }
      setModalOpen(false);
      load();
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '保存失败');
    }
  };

  const handleDelete = async (c: CategoryRow) => {
    if (!window.confirm(`确认删除分类【${c.name}】(${c.id}) 吗？`)) return;
    await api.delete(`/admin/categories/${c.id}`);
    load();
  };

  return (
    <div className="md-card">
      <div className="flex items-center justify-between mb-4">
        <div>
          <h3 style={{ fontSize: 16 }}>同城信息类目与免发版动态表单 Schema</h3>
          <p className="text-muted">配置后客户端发布页与筛选器实时同步生效</p>
        </div>
        <button className="md-btn md-btn-primary" onClick={openCreate}>
          <Plus size={15} /> 新增类目
        </button>
      </div>

      <div className="md-table-wrap">
        <table className="md-table">
          <thead>
            <tr>
              <th>分类 ID</th>
              <th>名称</th>
              <th>父级 ID</th>
              <th>排序</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={6} className="text-muted">加载中...</td></tr>
            ) : (
              list.map((c) => (
                <tr key={c.id}>
                  <td className="font-mono">{c.id}</td>
                  <td><strong>{c.name}</strong></td>
                  <td className="font-mono text-muted">{c.parentId || '顶级类目'}</td>
                  <td>{c.sortOrder}</td>
                  <td>
                    <span className={`md-pill ${c.isActive ? 'md-pill-green' : 'md-pill-gray'}`}>
                      {c.isActive ? '启用' : '停用'}
                    </span>
                  </td>
                  <td>
                    <div className="flex gap-2">
                      <button className="md-btn md-btn-tonal md-btn-sm" onClick={() => openEdit(c)}>
                        <Edit2 size={13} /> 编辑表单
                      </button>
                      <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleDelete(c)}>
                        <Trash2 size={13} /> 删除
                      </button>
                    </div>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      {modalOpen && (
        <div className="md-modal-backdrop" onClick={() => setModalOpen(false)}>
          <div className="md-modal" onClick={(e) => e.stopPropagation()}>
            <div className="md-modal-header">
              <h3>{editing ? `编辑类目：${editing.name}` : '新增分类与动态表单'}</h3>
              <button className="md-btn md-btn-outline md-btn-sm" onClick={() => setModalOpen(false)}>关闭</button>
            </div>
            <form onSubmit={handleSave} className="flex-col gap-3">
              <div className="flex-col gap-2">
                <label className="text-muted">分类 ID（仅字母/数字/下划线）</label>
                <input className="md-input font-mono" value={id} disabled={Boolean(editing)} onChange={(e) => setId(e.target.value)} required />
              </div>
              <div className="flex-col gap-2">
                <label className="text-muted">显示名称</label>
                <input className="md-input" value={name} onChange={(e) => setName(e.target.value)} required />
              </div>
              {!editing && (
                <div className="flex-col gap-2">
                  <label className="text-muted">父级 ID（留空则为顶级大类）</label>
                  <input className="md-input font-mono" value={parentId} onChange={(e) => setParentId(e.target.value)} />
                </div>
              )}
              <div className="flex gap-3 items-center">
                <label className="text-muted">排序：</label>
                <input type="number" className="md-input" style={{ width: 90 }} value={sortOrder} onChange={(e) => setSortOrder(Number(e.target.value))} />
                <label className="flex items-center gap-2 text-muted">
                  <input type="checkbox" checked={isLeaf} onChange={(e) => setIsLeaf(e.target.checked)} /> 叶子节点
                </label>
                <label className="flex items-center gap-2 text-muted">
                  <input type="checkbox" checked={isActive} onChange={(e) => setIsActive(e.target.checked)} /> 启用
                </label>
              </div>
              <div className="flex-col gap-2">
                <label className="text-muted">动态属性表单 JSON（DynamicField[]）</label>
                <textarea
                  rows={8}
                  className="md-textarea font-mono"
                  style={{ fontSize: 12 }}
                  value={attributeSchema}
                  onChange={(e) => setAttributeSchema(e.target.value)}
                />
              </div>
              <div className="flex justify-between mt-3">
                <button type="button" className="md-btn md-btn-outline" onClick={() => setModalOpen(false)}>取消</button>
                <button type="submit" className="md-btn md-btn-primary">保存配置</button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
