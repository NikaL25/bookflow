import { useEffect, useState, type FormEvent } from 'react'
import { Pencil, Plus, Trash2 } from 'lucide-react'
import { categoryApi } from '../../api/categoryApi'
import { extractApiError } from '../../api/client'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { Pagination } from '../../components/Pagination'
import { useToast } from '../../context/ToastContext'
import type { CategoryRequest, CategoryResponse, PageResponse } from '../../types/api'

const EMPTY_CATEGORY: CategoryRequest = { name: '', description: '' }

export function AdminCategoriesPage() {
  const { notifySuccess, notifyError } = useToast()
  const [data, setData] = useState<PageResponse<CategoryResponse> | null>(null)
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [showForm, setShowForm] = useState(false)
  const [editingId, setEditingId] = useState<string | null>(null)
  const [form, setForm] = useState<CategoryRequest>(EMPTY_CATEGORY)
  const [saving, setSaving] = useState(false)

  const [deleteTarget, setDeleteTarget] = useState<CategoryResponse | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return categoryApi.list({
          search: search.trim() || undefined,
          page,
          size: 10,
          sort: 'name,asc',
        })
      })
      .then((res) => {
        if (!cancelled) setData(res)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load categories.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [search, page, reloadTick])

  function openCreate() {
    setEditingId(null)
    setForm(EMPTY_CATEGORY)
    setShowForm(true)
  }

  function openEdit(cat: CategoryResponse) {
    setEditingId(cat.id)
    setForm({ name: cat.name, description: cat.description ?? '' })
    setShowForm(true)
  }

  async function handleSave(e: FormEvent) {
    e.preventDefault()
    if (!form.name.trim()) {
      notifyError('Category name is required.')
      return
    }
    setSaving(true)
    try {
      const payload: CategoryRequest = {
        name: form.name.trim(),
        description: form.description?.trim() || null,
      }
      if (editingId) {
        await categoryApi.replace(editingId, payload)
        notifySuccess('Category updated.')
      } else {
        await categoryApi.create(payload)
        notifySuccess('Category created.')
      }
      setShowForm(false)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Failed to save category.'))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete() {
    if (!deleteTarget) return
    setDeleting(true)
    try {
      await categoryApi.remove(deleteTarget.id)
      notifySuccess(`Deleted category "${deleteTarget.name}".`)
      setDeleteTarget(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to delete category.'))
    } finally {
      setDeleting(false)
    }
  }

  const categories = data?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Category Management</h1>
          <p className="page-subtitle">Organize the catalog into clean subject categories.</p>
        </div>
        <button type="button" className="btn btn-primary" onClick={openCreate}>
          <Plus size={16} />
          Add Category
        </button>
      </div>

      {showForm && (
        <div className="card" style={{ marginBottom: '1.25rem' }}>
          <h2 className="card-title">{editingId ? 'Edit Category' : 'Add Category'}</h2>
          <form className="form-grid" onSubmit={handleSave}>
            <div className="form-field" style={{ maxWidth: '360px' }}>
              <label htmlFor="cat-name" className="form-label">
                Name *
              </label>
              <input
                id="cat-name"
                className="input"
                value={form.name}
                onChange={(e) => setForm({ ...form, name: e.target.value })}
                required
              />
            </div>
            <div className="form-field">
              <label htmlFor="cat-desc" className="form-label">
                Description
              </label>
              <textarea
                id="cat-desc"
                className="textarea"
                value={form.description ?? ''}
                onChange={(e) => setForm({ ...form, description: e.target.value })}
              />
            </div>
            <div style={{ display: 'flex', gap: '0.6rem' }}>
              <button type="submit" className="btn btn-primary" disabled={saving}>
                {saving ? 'Saving...' : editingId ? 'Update Category' : 'Create Category'}
              </button>
              <button type="button" className="btn btn-secondary" onClick={() => setShowForm(false)}>
                Cancel
              </button>
            </div>
          </form>
        </div>
      )}

      <div className="card">
        <div className="toolbar">
          <input
            type="search"
            className="input"
            style={{ maxWidth: '300px' }}
            placeholder="Search categories..."
            value={search}
            onChange={(e) => {
              setSearch(e.target.value)
              setPage(0)
            }}
          />
        </div>

        {error && <div className="alert alert-error">{error}</div>}

        {loading ? (
          <div className="state-box">Loading categories...</div>
        ) : categories.length === 0 ? (
          <div className="state-box">No categories found.</div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Description</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {categories.map((cat) => (
                    <tr key={cat.id}>
                      <td>
                        <strong>{cat.name}</strong>
                      </td>
                      <td style={{ color: 'var(--text-secondary)' }}>{cat.description || '—'}</td>
                      <td>
                        <div className="actions-cell">
                          <button
                            type="button"
                            className="btn btn-secondary btn-sm"
                            onClick={() => openEdit(cat)}
                          >
                            <Pencil size={14} />
                            Edit
                          </button>
                          <button
                            type="button"
                            className="btn btn-danger btn-sm"
                            onClick={() => setDeleteTarget(cat)}
                          >
                            <Trash2 size={14} />
                            Delete
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {data && (
              <Pagination
                page={data.page}
                totalPages={data.totalPages}
                totalElements={data.totalElements}
                onPageChange={setPage}
              />
            )}
          </>
        )}
      </div>

      <ConfirmDialog
        open={deleteTarget !== null}
        title="Delete Category"
        message={`Delete category "${deleteTarget?.name}"? Categories referenced by books cannot be deleted.`}
        confirmLabel="Delete"
        busy={deleting}
        onConfirm={handleDelete}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  )
}
