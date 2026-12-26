import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { BookmarkCheck, XCircle } from 'lucide-react'
import { extractApiError } from '../api/client'
import { reservationApi } from '../api/reservationApi'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { Pagination } from '../components/Pagination'
import { StatusBadge } from '../components/StatusBadge'
import { useToast } from '../context/ToastContext'
import type { PageResponse, ReservationResponse, ReservationStatus } from '../types/api'
import { formatDateTime } from '../utils/format'

const STATUS_OPTIONS: Array<{ label: string; value: ReservationStatus | '' }> = [
  { label: 'All Statuses', value: '' },
  { label: 'Waiting', value: 'WAITING' },
  { label: 'Ready for Pickup', value: 'READY_FOR_PICKUP' },
  { label: 'Fulfilled', value: 'FULFILLED' },
  { label: 'Expired', value: 'EXPIRED' },
  { label: 'Cancelled', value: 'CANCELLED' },
]

export function MyReservationsPage() {
  const { notifySuccess, notifyError } = useToast()
  const [data, setData] = useState<PageResponse<ReservationResponse> | null>(null)
  const [statusFilter, setStatusFilter] = useState<ReservationStatus | ''>('')
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [cancelTarget, setCancelTarget] = useState<ReservationResponse | null>(null)
  const [cancelling, setCancelling] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return reservationApi.listMine({
          status: statusFilter,
          page,
          size: 10,
        })
      })
      .then((res) => {
        if (!cancelled) setData(res)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load your reservations.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [statusFilter, page, reloadTick])

  async function handleConfirmCancel() {
    if (!cancelTarget) return
    setCancelling(true)
    try {
      await reservationApi.cancel(cancelTarget.id)
      notifySuccess(`Reservation for "${cancelTarget.bookTitle}" has been cancelled.`)
      setCancelTarget(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Could not cancel reservation.'))
    } finally {
      setCancelling(false)
    }
  }

  const items = data?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">My Reservations</h1>
          <p className="page-subtitle">Track queue positions, pickup deadlines, and past reservations.</p>
        </div>
        <select
          className="select"
          aria-label="Filter reservations by status"
          style={{ width: 'auto', minWidth: '180px' }}
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as ReservationStatus | '')
            setPage(0)
          }}
        >
          {STATUS_OPTIONS.map((opt) => (
            <option key={opt.label} value={opt.value}>
              {opt.label}
            </option>
          ))}
        </select>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      <div className="card">
        {loading ? (
          <div className="state-box">Loading your reservations...</div>
        ) : items.length === 0 ? (
          <div className="state-box">
            <BookmarkCheck size={34} color="#64748b" />
            <h3>No reservations yet</h3>
            <p>Browse the catalog to reserve an available book or join a queue.</p>
            <Link to="/" className="btn btn-primary" style={{ marginTop: '0.75rem' }}>
              Explore Catalog
            </Link>
          </div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Book</th>
                    <th>Status</th>
                    <th>Queue / Pickup</th>
                    <th>Reserved On</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((res) => {
                    const canCancel = res.status === 'WAITING' || res.status === 'READY_FOR_PICKUP'
                    return (
                      <tr key={res.id}>
                        <td>
                          <Link to={`/books/${res.bookId}`} style={{ fontWeight: 600 }}>
                            {res.bookTitle}
                          </Link>
                          <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                            ISBN {res.bookIsbn}
                          </div>
                        </td>
                        <td>
                          <StatusBadge status={res.status} />
                        </td>
                        <td>
                          {res.status === 'WAITING' && res.queuePosition != null
                            ? `Queue position #${res.queuePosition}`
                            : res.status === 'READY_FOR_PICKUP'
                              ? `Copy ${res.assignedInventoryCode || 'assigned'} · Pick up by ${formatDateTime(res.expiresAt)}`
                              : '—'}
                        </td>
                        <td>{formatDateTime(res.createdAt)}</td>
                        <td>
                          {canCancel ? (
                            <button
                              type="button"
                              className="btn btn-danger btn-sm"
                              onClick={() => setCancelTarget(res)}
                            >
                              <XCircle size={14} />
                              Cancel
                            </button>
                          ) : (
                            <span style={{ color: 'var(--text-muted)', fontSize: '0.84rem' }}>—</span>
                          )}
                        </td>
                      </tr>
                    )
                  })}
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
        open={cancelTarget !== null}
        title="Cancel Reservation"
        message={`Are you sure you want to cancel your reservation for "${cancelTarget?.bookTitle}"?`}
        confirmLabel="Yes, Cancel"
        busy={cancelling}
        onConfirm={handleConfirmCancel}
        onCancel={() => setCancelTarget(null)}
      />
    </div>
  )
}
