import { useEffect, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Plus, Trash2 } from 'lucide-react'
import { bookApi } from '../../api/bookApi'
import { extractApiError } from '../../api/client'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { StatusBadge } from '../../components/StatusBadge'
import { useToast } from '../../context/ToastContext'
import type { BookCopyResponse, BookCopyStatus, BookResponse } from '../../types/api'
import { formatDateTime } from '../../utils/format'

const ADMIN_STATUS_OPTIONS: BookCopyStatus[] = ['AVAILABLE', 'MAINTENANCE', 'LOST']

export function AdminCopiesPage() {
  const { notifySuccess, notifyError } = useToast()
  const [searchParams, setSearchParams] = useSearchParams()
  const initialBookId = searchParams.get('bookId') ?? ''

  const [books, setBooks] = useState<BookResponse[]>([])
  const [selectedBookId, setSelectedBookId] = useState(initialBookId)
  const [copies, setCopies] = useState<BookCopyResponse[]>([])
  const [inventoryCode, setInventoryCode] = useState('')
  const [loading, setLoading] = useState(false)
  const [adding, setAdding] = useState(false)
  const [deleteTarget, setDeleteTarget] = useState<BookCopyResponse | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    bookApi
      .search({ includeArchived: true, size: 100, sort: 'title,asc' })
      .then((res) => {
        setBooks(res.content)
        if (!selectedBookId && res.content.length > 0) {
          setSelectedBookId(res.content[0].id)
        }
      })
      .catch((err) => notifyError(extractApiError(err, 'Failed to load books.')))
  }, [notifyError, selectedBookId])

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!selectedBookId) {
          if (!cancelled) setCopies([])
          return null
        }
        if (!cancelled) setLoading(true)
        return bookApi.listCopies(selectedBookId)
      })
      .then((list) => {
        if (!cancelled && list) setCopies(list)
      })
      .catch((err) => {
        if (!cancelled) notifyError(extractApiError(err, 'Failed to load copies.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [selectedBookId, notifyError, reloadTick])

  async function handleAddCopy(e: FormEvent) {
    e.preventDefault()
    if (!selectedBookId || !inventoryCode.trim()) {
      notifyError('Select a book and enter a unique inventory code.')
      return
    }
    setAdding(true)
    try {
      const created = await bookApi.addCopy(selectedBookId, inventoryCode.trim())
      setInventoryCode('')
      notifySuccess(`Added physical copy ${created.inventoryCode} (${created.status}).`)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Failed to add physical copy.'))
    } finally {
      setAdding(false)
    }
  }

  async function handleStatusChange(copy: BookCopyResponse, nextStatus: BookCopyStatus) {
    try {
      await bookApi.updateCopyStatus(copy.id, nextStatus)
      notifySuccess(`Copy ${copy.inventoryCode} status updated to ${nextStatus}.`)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to update copy status.'))
    }
  }

  async function handleDelete() {
    if (!deleteTarget) return
    setDeleting(true)
    try {
      await bookApi.deleteCopy(deleteTarget.id)
      notifySuccess(`Deleted copy ${deleteTarget.inventoryCode}.`)
      setDeleteTarget(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to delete physical copy.'))
    } finally {
      setDeleting(false)
    }
  }

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Physical Copy Inventory</h1>
          <p className="page-subtitle">Add copies and update availability, maintenance, or lost status.</p>
        </div>
      </div>

      <div className="card">
        <div className="toolbar">
          <div className="form-field" style={{ flex: '1 1 280px' }}>
            <label htmlFor="copy-book-select" className="form-label">
              Select Book
            </label>
            <select
              id="copy-book-select"
              className="select"
              value={selectedBookId}
              onChange={(e) => {
                setSelectedBookId(e.target.value)
                setSearchParams(e.target.value ? { bookId: e.target.value } : {})
              }}
            >
              <option value="">Choose a book...</option>
              {books.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.title} ({b.isbn})
                </option>
              ))}
            </select>
          </div>

          <form
            onSubmit={handleAddCopy}
            style={{ display: 'flex', alignItems: 'flex-end', gap: '0.6rem', flexWrap: 'wrap' }}
          >
            <div className="form-field">
              <label htmlFor="new-inv-code" className="form-label">
                New Inventory Code
              </label>
              <input
                id="new-inv-code"
                className="input"
                placeholder="e.g. LIB-2026-001"
                value={inventoryCode}
                onChange={(e) => setInventoryCode(e.target.value)}
                disabled={!selectedBookId}
              />
            </div>
            <button type="submit" className="btn btn-primary" disabled={!selectedBookId || adding}>
              <Plus size={16} />
              {adding ? 'Adding...' : 'Add Copy'}
            </button>
          </form>
        </div>

        {loading ? (
          <div className="state-box">Loading copies...</div>
        ) : !selectedBookId ? (
          <div className="state-box">Select a book to manage its physical copies.</div>
        ) : copies.length === 0 ? (
          <div className="state-box">No physical copies recorded for this book yet.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Inventory Code</th>
                  <th>Status</th>
                  <th>Created</th>
                  <th>Manage Status</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {copies.map((copy) => {
                  const locked = copy.status === 'RESERVED' || copy.status === 'LOANED'
                  return (
                    <tr key={copy.id}>
                      <td>
                        <strong>{copy.inventoryCode}</strong>
                      </td>
                      <td>
                        <StatusBadge status={copy.status} />
                      </td>
                      <td>{formatDateTime(copy.createdAt)}</td>
                      <td>
                        {locked ? (
                          <span style={{ fontSize: '0.82rem', color: 'var(--text-muted)' }}>
                            Managed by reservation/loan workflow
                          </span>
                        ) : (
                          <select
                            className="select"
                            aria-label={`Change status for ${copy.inventoryCode}`}
                            style={{ width: 'auto', padding: '0.35rem 0.6rem' }}
                            value={copy.status}
                            onChange={(e) =>
                              handleStatusChange(copy, e.target.value as BookCopyStatus)
                            }
                          >
                            {ADMIN_STATUS_OPTIONS.map((st) => (
                              <option key={st} value={st}>
                                {st}
                              </option>
                            ))}
                          </select>
                        )}
                      </td>
                      <td>
                        {!locked && (
                          <button
                            type="button"
                            className="btn btn-danger btn-sm"
                            onClick={() => setDeleteTarget(copy)}
                          >
                            <Trash2 size={14} />
                            Delete
                          </button>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <ConfirmDialog
        open={deleteTarget !== null}
        title="Delete Physical Copy"
        message={`Delete copy "${deleteTarget?.inventoryCode}"? Copies with reservation or loan history cannot be deleted.`}
        confirmLabel="Delete"
        busy={deleting}
        onConfirm={handleDelete}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  )
}
