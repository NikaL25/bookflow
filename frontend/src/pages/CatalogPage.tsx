import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { BookOpen, Search } from 'lucide-react'
import { bookApi } from '../api/bookApi'
import { categoryApi } from '../api/categoryApi'
import { extractApiError } from '../api/client'
import { BookCoverPlaceholder } from '../components/BookCoverPlaceholder'
import { Pagination } from '../components/Pagination'
import type { BookResponse, CategoryResponse, PageResponse } from '../types/api'

export function CatalogPage() {
  const [booksPage, setBooksPage] = useState<PageResponse<BookResponse> | null>(null)
  const [categories, setCategories] = useState<CategoryResponse[]>([])
  const [searchInput, setSearchInput] = useState('')
  const [appliedQuery, setAppliedQuery] = useState('')
  const [selectedCategoryId, setSelectedCategoryId] = useState('')
  const [availableOnly, setAvailableOnly] = useState(false)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    categoryApi
      .list({ size: 100, sort: 'name,asc' })
      .then((res) => setCategories(res.content))
      .catch(() => {
        // Non-blocking: catalog still works if categories dropdown fails
      })
  }, [])

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return bookApi.search({
          query: appliedQuery || undefined,
          categoryId: selectedCategoryId || undefined,
          availableOnly: availableOnly ? true : undefined,
          page,
          size: 12,
          sort: 'title,asc',
        })
      })
      .then((data) => {
        if (!cancelled) setBooksPage(data)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load the book catalog.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [appliedQuery, selectedCategoryId, availableOnly, page])

  function handleSearchSubmit(e: FormEvent) {
    e.preventDefault()
    setPage(0)
    setAppliedQuery(searchInput.trim())
  }

  function handleResetFilters() {
    setSearchInput('')
    setAppliedQuery('')
    setSelectedCategoryId('')
    setAvailableOnly(false)
    setPage(0)
  }

  const books = booksPage?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Library Catalog</h1>
          <p className="page-subtitle">
            Browse physical books, check real-time availability, and join reservation queues.
          </p>
        </div>
      </div>

      <form className="card toolbar" onSubmit={handleSearchSubmit}>
        <div className="search-box">
          <Search size={16} className="search-icon" />
          <input
            type="search"
            className="input"
            aria-label="Search books by title or ISBN"
            placeholder="Search by title, ISBN, or author..."
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
          />
        </div>

        <select
          className="select"
          aria-label="Filter by category"
          style={{ width: 'auto', minWidth: '180px' }}
          value={selectedCategoryId}
          onChange={(e) => {
            setSelectedCategoryId(e.target.value)
            setPage(0)
          }}
        >
          <option value="">All Categories</option>
          {categories.map((cat) => (
            <option key={cat.id} value={cat.id}>
              {cat.name}
            </option>
          ))}
        </select>

        <label className="checkbox-label">
          <input
            type="checkbox"
            checked={availableOnly}
            onChange={(e) => {
              setAvailableOnly(e.target.checked)
              setPage(0)
            }}
          />
          Available now
        </label>

        <button type="submit" className="btn btn-primary">
          Search
        </button>

        {(appliedQuery || selectedCategoryId || availableOnly) && (
          <button type="button" className="btn btn-secondary" onClick={handleResetFilters}>
            Reset
          </button>
        )}
      </form>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {loading ? (
        <div className="card state-box">
          <p>Loading books...</p>
        </div>
      ) : books.length === 0 ? (
        <div className="card state-box">
          <BookOpen size={36} color="#64748b" />
          <h3>No books found</h3>
          <p>Try adjusting your search query or category filter.</p>
        </div>
      ) : (
        <>
          <div className="book-grid">
            {books.map((book) => (
              <article key={book.id} className="book-card">
                <BookCoverPlaceholder title={book.title} category={book.category?.name} />
                <div className="book-card-body">
                  <h2 className="book-card-title">{book.title}</h2>
                  <div className="book-card-meta">
                    {book.author ? `${book.author.firstName} ${book.author.lastName}` : 'Unknown Author'}
                  </div>
                  <div className="book-card-meta">
                    {book.category?.name ?? 'Uncategorized'} · ISBN {book.isbn}
                  </div>
                  <div className="book-card-footer">
                    {book.availableCopies > 0 ? (
                      <span className="badge badge-success">
                        {book.availableCopies} of {book.totalCopies} available
                      </span>
                    ) : (
                      <span className="badge badge-warning">
                        0 available ({book.totalCopies} copies)
                      </span>
                    )}
                    <Link to={`/books/${book.id}`} className="btn btn-secondary btn-sm">
                      Details
                    </Link>
                  </div>
                </div>
              </article>
            ))}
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
  )
}
