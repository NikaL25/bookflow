import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { Archive, BookCopy, Eye, Pencil, Plus } from 'lucide-react'
import { authorApi } from '../../api/authorApi'
import { bookApi } from '../../api/bookApi'
import { categoryApi } from '../../api/categoryApi'
import { extractApiError } from '../../api/client'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { Pagination } from '../../components/Pagination'
import { StatusBadge } from '../../components/StatusBadge'
import { useToast } from '../../context/ToastContext'
import type {
  AuthorResponse,
  BookRequest,
  BookResponse,
  CategoryResponse,
  PageResponse,
} from '../../types/api'

const EMPTY_FORM: BookRequest = {
  isbn: '',
  title: '',
  description: '',
  publisher: '',
  publicationYear: undefined,
  authorId: '',
  categoryId: '',
}

export function AdminBooksPage() {
  const { notifySuccess, notifyError } = useToast()
  const [booksPage, setBooksPage] = useState<PageResponse<BookResponse> | null>(null)
  const [authors, setAuthors] = useState<AuthorResponse[]>([])
  const [categories, setCategories] = useState<CategoryResponse[]>([])
  const [query, setQuery] = useState('')
  const [includeArchived, setIncludeArchived] = useState(true)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [showForm, setShowForm] = useState(false)
  const [editingId, setEditingId] = useState<string | null>(null)
  const [form, setForm] = useState<BookRequest>(EMPTY_FORM)
  const [yearInput, setYearInput] = useState('')
  const [saving, setSaving] = useState(false)

  const [archiveTarget, setArchiveTarget] = useState<BookResponse | null>(null)
  const [archiving, setArchiving] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return bookApi.search({
          query: query.trim() || undefined,
          includeArchived,
          page,
          size: 10,
          sort: 'createdAt,desc',
        })
      })
      .then((data) => {
        if (!cancelled) setBooksPage(data)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load books.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [query, includeArchived, page, reloadTick])

  useEffect(() => {
    Promise.all([
      authorApi.list({ size: 100, sort: 'lastName,asc' }),
      categoryApi.list({ size: 100, sort: 'name,asc' }),
    ])
      .then(([aRes, cRes]) => {
        setAuthors(aRes.content)
        setCategories(cRes.content)
        setForm((prev) => ({
          ...prev,
          authorId: prev.authorId || aRes.content[0]?.id || '',
          categoryId: prev.categoryId || cRes.content[0]?.id || '',
        }))
      })
      .catch(() => {})
  }, [])

  function openCreate() {
    setEditingId(null)
    setForm({
      ...EMPTY_FORM,
      authorId: authors[0]?.id ?? '',
      categoryId: categories[0]?.id ?? '',
    })
    setYearInput('')
    setShowForm(true)
  }

  function openEdit(book: BookResponse) {
    setEditingId(book.id)
    setForm({
      isbn: book.isbn,
      title: book.title,
      description: book.description ?? '',
      publisher: book.publisher ?? '',
      publicationYear: book.publicationYear ?? undefined,
      authorId: book.authorId,
      categoryId: book.categoryId,
    })
    setYearInput(book.publicationYear ? String(book.publicationYear) : '')
    setShowForm(true)
  }

  async function handleSave(e: FormEvent) {
    e.preventDefault()
    if (!form.title.trim() || !form.isbn.trim() || !form.authorId || !form.categoryId) {
      notifyError('Title, ISBN, Author, and Category are required.')
      return
    }
    const parsedYear = yearInput.trim() ? Number(yearInput.trim()) : null
    if (parsedYear !== null && (Number.isNaN(parsedYear) || parsedYear < 1450 || parsedYear > 2100)) {
      notifyError('Publication year must be between 1450 and 2100.')
      return
    }

    setSaving(true)
    try {
      const payload: BookRequest = {
        isbn: form.isbn.trim(),
        title: form.title.trim(),
        description: form.description?.trim() || null,
        publisher: form.publisher?.trim() || null,
        publicationYear: parsedYear,
        authorId: form.authorId,
        categoryId: form.categoryId,
      }
      if (editingId) {
        await bookApi.replace(editingId, payload)
        notifySuccess('Book updated successfully.')
      } else {
        await bookApi.create(payload)
        notifySuccess('Book added to the catalog.')
      }
      setShowForm(false)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to save book.'))
    } finally {
      setSaving(false)
    }
  }

  async function handleConfirmArchive() {
    if (!archiveTarget) return
    setArchiving(true)
    try {
      await bookApi.deleteOrArchive(archiveTarget.id)
      notifySuccess(`"${archiveTarget.title}" was archived or removed.`)
      setArchiveTarget(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Could not archive book.'))
    } finally {
      setArchiving(false)
    }
  }

  const books = booksPage?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Book Management</h1>
          <p className="page-subtitle">Add, update, archive books, and inspect physical inventory.</p>
        </div>
        <button type="button" className="btn btn-primary" onClick={openCreate}>
          <Plus size={16} />
          Add Book
        </button>
      </div>

      {showForm && (
        <div className="card" style={{ marginBottom: '1.25rem' }}>
          <h2 className="card-title">{editingId ? 'Edit Book' : 'Add New Book'}</h2>
          {authors.length === 0 || categories.length === 0 ? (
            <div className="alert alert-info">
              Please create at least one <Link to="/admin/authors">Author</Link> and one{' '}
              <Link to="/admin/categories">Category</Link> before adding a book.
            </div>
          ) : (
            <form className="form-grid" onSubmit={handleSave}>
              <div className="form-row-2">
                <div className="form-field">
                  <label htmlFor="book-title" className="form-label">
                    Title *
                  </label>
                  <input
                    id="book-title"
                    className="input"
                    value={form.title}
                    onChange={(e) => setForm({ ...form, title: e.target.value })}
                    required
                  />
                </div>
                <div className="form-field">
                  <label htmlFor="book-isbn" className="form-label">
                    ISBN *
                  </label>
                  <input
                    id="book-isbn"
                    className="input"
                    placeholder="978-0132350884"
                    value={form.isbn}
                    onChange={(e) => setForm({ ...form, isbn: e.target.value })}
                    required
                  />
                </div>
              </div>

              <div className="form-row-2">
                <div className="form-field">
                  <label htmlFor="book-author" className="form-label">
                    Author *
                  </label>
                  <select
                    id="book-author"
                    className="select"
                    value={form.authorId}
                    onChange={(e) => setForm({ ...form, authorId: e.target.value })}
                    required
                  >
                    <option value="">Select author...</option>
                    {authors.map((a) => (
                      <option key={a.id} value={a.id}>
                        {a.firstName} {a.lastName}
                      </option>
                    ))}
                  </select>
                </div>

                <div className="form-field">
                  <label htmlFor="book-category" className="form-label">
                    Category *
                  </label>
                  <select
                    id="book-category"
                    className="select"
                    value={form.categoryId}
                    onChange={(e) => setForm({ ...form, categoryId: e.target.value })}
                    required
                  >
                    <option value="">Select category...</option>
                    {categories.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </div>
              </div>

              <div className="form-row-2">
                <div className="form-field">
                  <label htmlFor="book-publisher" className="form-label">
                    Publisher
                  </label>
                  <input
                    id="book-publisher"
                    className="input"
                    value={form.publisher ?? ''}
                    onChange={(e) => setForm({ ...form, publisher: e.target.value })}
                  />
                </div>
                <div className="form-field">
                  <label htmlFor="book-year" className="form-label">
                    Publication Year
                  </label>
                  <input
                    id="book-year"
                    type="number"
                    min={1450}
                    max={2100}
                    className="input"
                    value={yearInput}
                    onChange={(e) => setYearInput(e.target.value)}
                  />
                </div>
              </div>

              <div className="form-field">
                <label htmlFor="book-desc" className="form-label">
                  Description
                </label>
                <textarea
                  id="book-desc"
                  className="textarea"
                  value={form.description ?? ''}
                  onChange={(e) => setForm({ ...form, description: e.target.value })}
                />
              </div>

              <div style={{ display: 'flex', gap: '0.6rem' }}>
                <button type="submit" className="btn btn-primary" disabled={saving}>
                  {saving ? 'Saving...' : editingId ? 'Update Book' : 'Create Book'}
                </button>
                <button type="button" className="btn btn-secondary" onClick={() => setShowForm(false)}>
                  Cancel
                </button>
              </div>
            </form>
          )}
        </div>
      )}

      <div className="card">
        <div className="toolbar">
          <input
            type="search"
            className="input"
            style={{ maxWidth: '320px' }}
            placeholder="Filter books by title or ISBN..."
            value={query}
            onChange={(e) => {
              setQuery(e.target.value)
              setPage(0)
            }}
          />
          <label className="checkbox-label">
            <input
              type="checkbox"
              checked={includeArchived}
              onChange={(e) => {
                setIncludeArchived(e.target.checked)
                setPage(0)
              }}
            />
            Include archived
          </label>
        </div>

        {error && <div className="alert alert-error">{error}</div>}

        {loading ? (
          <div className="state-box">Loading books...</div>
        ) : books.length === 0 ? (
          <div className="state-box">No books found.</div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Title / ISBN</th>
                    <th>Author</th>
                    <th>Category</th>
                    <th>Copies</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {books.map((book) => (
                    <tr key={book.id}>
                      <td>
                        <strong>{book.title}</strong>
                        <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                          {book.isbn}
                        </div>
                      </td>
                      <td>
                        {book.author.firstName} {book.author.lastName}
                      </td>
                      <td>{book.category.name}</td>
                      <td>
                        {book.availableCopies} avail / {book.totalCopies} total
                      </td>
                      <td>
                        <StatusBadge status={book.archived ? 'ARCHIVED' : 'ACTIVE'} />
                      </td>
                      <td>
                        <div className="actions-cell">
                          <Link to={`/books/${book.id}`} className="btn btn-secondary btn-sm">
                            <Eye size={14} />
                            View
                          </Link>
                          <Link
                            to={`/admin/copies?bookId=${book.id}`}
                            className="btn btn-secondary btn-sm"
                          >
                            <BookCopy size={14} />
                            Copies
                          </Link>
                          <button
                            type="button"
                            className="btn btn-secondary btn-sm"
                            onClick={() => openEdit(book)}
                          >
                            <Pencil size={14} />
                            Edit
                          </button>
                          {!book.archived && (
                            <button
                              type="button"
                              className="btn btn-danger btn-sm"
                              onClick={() => setArchiveTarget(book)}
                            >
                              <Archive size={14} />
                              Archive
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {booksPage && (
              <Pagination
                page={booksPage.page}
                totalPages={booksPage.totalPages}
                totalElements={booksPage.totalElements}
                onPageChange={setPage}
              />
            )}
          </>
        )}
      </div>

      <ConfirmDialog
        open={archiveTarget !== null}
        title="Archive / Remove Book"
        message={`Archive or delete "${archiveTarget?.title}"? Books with copies or history are archived safely; books with active loans or reservations cannot be archived.`}
        confirmLabel="Confirm"
        busy={archiving}
        onConfirm={handleConfirmArchive}
        onCancel={() => setArchiveTarget(null)}
      />
    </div>
  )
}
