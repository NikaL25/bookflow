import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { ArrowLeft, BookmarkPlus } from 'lucide-react'
import { bookApi } from '../api/bookApi'
import { extractApiError } from '../api/client'
import { reservationApi } from '../api/reservationApi'
import { BookCoverPlaceholder } from '../components/BookCoverPlaceholder'
import { StatusBadge } from '../components/StatusBadge'
import { useAuth } from '../context/AuthContext'
import { useToast } from '../context/ToastContext'
import type { BookQueueResponse, BookResponse } from '../types/api'

export function BookDetailsPage() {
  const { id } = useParams<{ id: string }>()
  const { isAuthenticated } = useAuth()
  const { notifySuccess, notifyError } = useToast()
  const navigate = useNavigate()

  const [book, setBook] = useState<BookResponse | null>(null)
  const [queue, setQueue] = useState<BookQueueResponse | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [reserving, setReserving] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    if (!id) return
    let cancelled = false
    Promise.resolve()
      .then(async () => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        const bookData = await bookApi.getById(id)
        if (cancelled) return
        setBook(bookData)
        if (isAuthenticated) {
          try {
            const queueData = await reservationApi.getBookQueue(id)
            if (!cancelled) setQueue(queueData)
          } catch {
            if (!cancelled) setQueue(null)
          }
        } else {
          setQueue(null)
        }
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Unable to load book details.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [id, isAuthenticated, reloadTick])

  async function handleReserve() {
    if (!book) return
    if (!isAuthenticated) {
      navigate('/login', { state: { from: `/books/${book.id}` } })
      return
    }

    setReserving(true)
    try {
      const created = await reservationApi.create(book.id)
      if (created.status === 'READY_FOR_PICKUP') {
        notifySuccess('A physical copy has been reserved for you and is ready for pickup!')
      } else {
        notifySuccess(
          `Added to reservation queue${created.queuePosition ? ` at position #${created.queuePosition}` : ''}.`,
        )
      }
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Could not reserve this book.'))
    } finally {
      setReserving(false)
    }
  }

  if (loading) {
    return (
      <div className="card state-box">
        <p>Loading book details...</p>
      </div>
    )
  }

  if (error || !book) {
    return (
      <div className="card state-box">
        <div className="alert alert-error">{error || 'Book not found.'}</div>
        <Link to="/" className="btn btn-secondary">
          <ArrowLeft size={16} />
          Back to Catalog
        </Link>
      </div>
    )
  }

  const hasActiveUserReservation =
    queue?.currentUserReservationStatus === 'WAITING' ||
    queue?.currentUserReservationStatus === 'READY_FOR_PICKUP'

  return (
    <div>
      <div style={{ marginBottom: '1rem' }}>
        <Link to="/" className="btn btn-secondary btn-sm">
          <ArrowLeft size={15} />
          Back to Catalog
        </Link>
      </div>

      <div className="card details-layout">
        <BookCoverPlaceholder title={book.title} category={book.category?.name} large />

        <div>
          <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '0.6rem' }}>
            <h1 className="page-title">{book.title}</h1>
            {book.archived && <StatusBadge status="ARCHIVED" />}
          </div>
          <p className="page-subtitle">
            by{' '}
            <strong>
              {book.author ? `${book.author.firstName} ${book.author.lastName}` : 'Unknown Author'}
            </strong>
          </p>

          <div className="meta-grid">
            <div className="meta-item">
              <div className="meta-item-label">Category</div>
              <div className="meta-item-value">{book.category?.name ?? '—'}</div>
            </div>
            <div className="meta-item">
              <div className="meta-item-label">ISBN</div>
              <div className="meta-item-value">{book.isbn}</div>
            </div>
            <div className="meta-item">
              <div className="meta-item-label">Publication Year</div>
              <div className="meta-item-value">{book.publicationYear ?? '—'}</div>
            </div>
            <div className="meta-item">
              <div className="meta-item-label">Publisher</div>
              <div className="meta-item-value">{book.publisher || '—'}</div>
            </div>
            <div className="meta-item">
              <div className="meta-item-label">Available Copies</div>
              <div className="meta-item-value">
                {book.availableCopies} / {book.totalCopies}
              </div>
            </div>
            <div className="meta-item">
              <div className="meta-item-label">Availability</div>
              <div className="meta-item-value">
                {book.availableCopies > 0 ? (
                  <StatusBadge status="AVAILABLE" />
                ) : (
                  <StatusBadge status="WAITING" />
                )}
              </div>
            </div>
          </div>

          {book.description && (
            <p style={{ color: 'var(--text-secondary)', marginTop: '0.5rem' }}>{book.description}</p>
          )}

          {queue && (
            <div className="alert alert-info" style={{ marginTop: '1rem' }}>
              Queue status: <strong>{queue.waitingCount}</strong> waiting ·{' '}
              <strong>{queue.readyForPickupCount}</strong> ready for pickup.
              {hasActiveUserReservation && (
                <>
                  {' '}
                  Your status:{' '}
                  <strong>{queue.currentUserReservationStatus?.replace(/_/g, ' ')}</strong>
                  {queue.currentUserQueuePosition ? ` (Position #${queue.currentUserQueuePosition})` : ''}.
                </>
              )}
            </div>
          )}

          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.75rem', marginTop: '1.25rem' }}>
            {!book.archived && (
              <button
                type="button"
                className="btn btn-primary"
                disabled={reserving || hasActiveUserReservation}
                onClick={handleReserve}
              >
                <BookmarkPlus size={16} />
                {hasActiveUserReservation
                  ? 'Already Reserved'
                  : reserving
                    ? 'Reserving...'
                    : book.availableCopies > 0
                      ? 'Reserve Book'
                      : 'Join Reservation Queue'}
              </button>
            )}
            {isAuthenticated && (
              <Link to="/reservations" className="btn btn-secondary">
                View My Reservations
              </Link>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
