import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { BookCheck, XCircle } from 'lucide-react'
import { extractApiError } from '../../api/client'
import { reservationApi } from '../../api/reservationApi'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { Pagination } from '../../components/Pagination'
import { StatusBadge } from '../../components/StatusBadge'
import { useToast } from '../../context/ToastContext'
import type { PageResponse, ReservationResponse, ReservationStatus } from '../../types/api'
import { formatDateTime } from '../../utils/format'

export function AdminReservationsPage() {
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
        return reservationApi.listAdmin({
          status: statusFilter,
          page,
          size: 15,
        })
      })
      .then((res) => {
        if (!cancelled) setData(res)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load reservations.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [statusFilter, page, reloadTick])

  async function handleCancel() {
    if (!cancelTarget) return
    setCancelling(true)
    try {
      await reservationApi.adminCancel(cancelTarget.id)
      notifySuccess(`Cancelled reservation for "${cancelTarget.bookTitle}".`)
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
          <h1 className="page-title">Reservation Management</h1>
          <p className="page-subtitle">Monitor active FIFO queues, pickup deadlines, and cancellations.</p>
        </div>
        <select
          className="select"
          aria-label="Filter all reservations by status"
          style={{ width: 'auto', minWidth: '180px' }}
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as ReservationStatus | '')
            setPage(0)
          }}
        >
          <option value="">All Statuses</option>
          <option value="READY_FOR_PICKUP">Ready for Pickup</option>
          <option value="WAITING">Waiting</option>
          <option value="FULFILLED">Fulfilled</option>
          <option value="EXPIRED">Expired</option>
          <option value="CANCELLED">Cancelled</option>
        </select>
      </div>

      {error && <div className="alert alert-error">{error}</div>}

      <div className="card">
        {loading ? (
          <div className="state-box">Loading reservations...</div>
        ) : items.length === 0 ? (
          <div className="state-box">No reservations match this filter.</div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Book</th>
                    <th>User ID</th>
                    <th>Status</th>
                    <th>Queue / Copy</th>
                    <th>Created</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((res) => {
                    const active = res.status === 'WAITING' || res.status === 'READY_FOR_PICKUP'
                    return (
                      <tr key={res.id}>
                        <td>
                          <strong>{res.bookTitle}</strong>
                          <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                            ISBN {res.bookIsbn}
                          </div>
                        </td>
                        <td style={{ fontFamily: 'monospace', fontSize: '0.8rem' }}>{res.userId}</td>
                        <td>
                          <StatusBadge status={res.status} />
                        </td>
                        <td>
                          {res.status === 'WAITING' && res.queuePosition != null
                            ? `#${res.queuePosition} in queue`
                            : res.assignedInventoryCode
                              ? `Copy ${res.assignedInventoryCode}`
                              : '—'}
                        </td>
                        <td>{formatDateTime(res.createdAt)}</td>
                        <td>
                          <div className="actions-cell">
                            {res.status === 'READY_FOR_PICKUP' && (
                              <Link
                                to={`/admin/loans?reservationId=${res.id}&userId=${res.userId}`}
                                className="btn btn-primary btn-sm"
                              >
                                <BookCheck size={14} />
                                Issue Loan
                              </Link>
                            )}
                            {active && (
                              <button
                                type="button"
                                className="btn btn-danger btn-sm"
                                onClick={() => setCancelTarget(res)}
                              >
                                <XCircle size={14} />
                                Cancel
                              </button>
                            )}
                          </div>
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
        message={`Administratively cancel reservation for "${cancelTarget?.bookTitle}"? If a copy was assigned, it will automatically be reassigned to the next waiting reader.`}
        confirmLabel="Cancel Reservation"
        busy={cancelling}
        onConfirm={handleCancel}
        onCancel={() => setCancelTarget(null)}
      />
    </div>
  )
}
