import { useEffect, useState, type FormEvent } from 'react'
import { Pencil, Plus, Trash2 } from 'lucide-react'
import { authorApi } from '../../api/authorApi'
import { extractApiError } from '../../api/client'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { Pagination } from '../../components/Pagination'
import { useToast } from '../../context/ToastContext'
import type { AuthorRequest, AuthorResponse, PageResponse } from '../../types/api'

const EMPTY_AUTHOR: AuthorRequest = {
  firstName: '',
  lastName: '',
  biography: '',
  birthDate: '',
}

export function AdminAuthorsPage() {
  const { notifySuccess, notifyError } = useToast()
  const [data, setData] = useState<PageResponse<AuthorResponse> | null>(null)
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [showForm, setShowForm] = useState(false)
  const [editingId, setEditingId] = useState<string | null>(null)
  const [form, setForm] = useState<AuthorRequest>(EMPTY_AUTHOR)
  const [saving, setSaving] = useState(false)

  const [deleteTarget, setDeleteTarget] = useState<AuthorResponse | null>(null)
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
        return authorApi.list({
          search: search.trim() || undefined,
          page,
          size: 10,
          sort: 'lastName,asc',
        })
      })
      .then((res) => {
        if (!cancelled) setData(res)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load authors.'))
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
    setForm(EMPTY_AUTHOR)
    setShowForm(true)
  }

  function openEdit(author: AuthorResponse) {
    setEditingId(author.id)
    setForm({
      firstName: author.firstName,
      lastName: author.lastName,
      biography: author.biography ?? '',
      birthDate: author.birthDate ?? '',
    })
    setShowForm(true)
  }

  async function handleSave(e: FormEvent) {
    e.preventDefault()
    if (!form.firstName.trim() || !form.lastName.trim()) {
      notifyError('First name and last name are required.')
      return
    }
    setSaving(true)
    try {
      const payload: AuthorRequest = {
        firstName: form.firstName.trim(),
        lastName: form.lastName.trim(),
        biography: form.biography?.trim() || null,
        birthDate: form.birthDate?.trim() || null,
      }
      if (editingId) {
        await authorApi.replace(editingId, payload)
        notifySuccess('Author updated.')
      } else {
        await authorApi.create(payload)
        notifySuccess('Author created.')
      }
      setShowForm(false)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Failed to save author.'))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete() {
    if (!deleteTarget) return
    setDeleting(true)
    try {
      await authorApi.remove(deleteTarget.id)
      notifySuccess(`Deleted author ${deleteTarget.firstName} ${deleteTarget.lastName}.`)
      setDeleteTarget(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to delete author.'))
    } finally {
      setDeleting(false)
    }
  }

  const authors = data?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Author Management</h1>
          <p className="page-subtitle">Manage book authors in the catalog.</p>
        </div>
        <button type="button" className="btn btn-primary" onClick={openCreate}>
          <Plus size={16} />
          Add Author
        </button>
      </div>

      {showForm && (
        <div className="card" style={{ marginBottom: '1.25rem' }}>
          <h2 className="card-title">{editingId ? 'Edit Author' : 'Add Author'}</h2>
          <form className="form-grid" onSubmit={handleSave}>
            <div className="form-row-2">
              <div className="form-field">
                <label htmlFor="author-first" className="form-label">
                  First Name *
                </label>
                <input
                  id="author-first"
                  className="input"
                  value={form.firstName}
                  onChange={(e) => setForm({ ...form, firstName: e.target.value })}
                  required
                />
              </div>
              <div className="form-field">
                <label htmlFor="author-last" className="form-label">
                  Last Name *
                </label>
                <input
                  id="author-last"
                  className="input"
                  value={form.lastName}
                  onChange={(e) => setForm({ ...form, lastName: e.target.value })}
                  required
                />
              </div>
            </div>
            <div className="form-field" style={{ maxWidth: '240px' }}>
              <label htmlFor="author-birth" className="form-label">
                Birth Date
              </label>
              <input
                id="author-birth"
                type="date"
                className="input"
                value={form.birthDate ?? ''}
                onChange={(e) => setForm({ ...form, birthDate: e.target.value })}
              />
            </div>
            <div className="form-field">
              <label htmlFor="author-bio" className="form-label">
                Biography
              </label>
              <textarea
                id="author-bio"
                className="textarea"
                value={form.biography ?? ''}
                onChange={(e) => setForm({ ...form, biography: e.target.value })}
              />
            </div>
            <div style={{ display: 'flex', gap: '0.6rem' }}>
              <button type="submit" className="btn btn-primary" disabled={saving}>
                {saving ? 'Saving...' : editingId ? 'Update Author' : 'Create Author'}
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
            placeholder="Search authors by name..."
            value={search}
            onChange={(e) => {
              setSearch(e.target.value)
              setPage(0)
            }}
          />
        </div>

        {error && <div className="alert alert-error">{error}</div>}

        {loading ? (
          <div className="state-box">Loading authors...</div>
        ) : authors.length === 0 ? (
          <div className="state-box">No authors found.</div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Birth Date</th>
                    <th>Biography</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {authors.map((author) => (
                    <tr key={author.id}>
                      <td>
                        <strong>
                          {author.firstName} {author.lastName}
                        </strong>
                      </td>
                      <td>{author.birthDate || '—'}</td>
                      <td style={{ maxWidth: '360px', color: 'var(--text-secondary)' }}>
                        {author.biography || '—'}
                      </td>
                      <td>
                        <div className="actions-cell">
                          <button
                            type="button"
                            className="btn btn-secondary btn-sm"
                            onClick={() => openEdit(author)}
                          >
                            <Pencil size={14} />
                            Edit
                          </button>
                          <button
                            type="button"
                            className="btn btn-danger btn-sm"
                            onClick={() => setDeleteTarget(author)}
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
        title="Delete Author"
        message={`Delete "${deleteTarget?.firstName} ${deleteTarget?.lastName}"? Deletion is only allowed if no books reference this author.`}
        confirmLabel="Delete"
        busy={deleting}
        onConfirm={handleDelete}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  )
}
