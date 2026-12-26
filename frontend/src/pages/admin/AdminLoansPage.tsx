import { useEffect, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { BookCheck, CornerDownLeft } from 'lucide-react'
import { bookApi } from '../../api/bookApi'
import { extractApiError } from '../../api/client'
import { loanApi } from '../../api/loanApi'
import { userApi } from '../../api/userApi'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { Pagination } from '../../components/Pagination'
import { StatusBadge } from '../../components/StatusBadge'
import { useToast } from '../../context/ToastContext'
import type {
  BookResponse,
  LibraryStatisticsResponse,
  LoanResponse,
  LoanStatus,
  PageResponse,
  UserResponse,
} from '../../types/api'
import { formatDate } from '../../utils/format'

type LoanFilterTab = 'ALL' | 'OVERDUE' | LoanStatus

export function AdminLoansPage() {
  const { notifySuccess, notifyError } = useToast()
  const [searchParams, setSearchParams] = useSearchParams()

  const [tab, setTab] = useState<LoanFilterTab>('ALL')
  const [data, setData] = useState<PageResponse<LoanResponse> | null>(null)
  const [stats, setStats] = useState<LibraryStatisticsResponse | null>(null)
  const [users, setUsers] = useState<UserResponse[]>([])
  const [books, setBooks] = useState<BookResponse[]>([])
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [issueMode, setIssueMode] = useState<'reservation' | 'direct'>(
    searchParams.get('reservationId') ? 'reservation' : 'direct',
  )
  const [userId, setUserId] = useState(searchParams.get('userId') ?? '')
  const [reservationId, setReservationId] = useState(searchParams.get('reservationId') ?? '')
  const [bookId, setBookId] = useState('')
  const [issuing, setIssuing] = useState(false)

  const [returnTarget, setReturnTarget] = useState<LoanResponse | null>(null)
  const [returning, setReturning] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return Promise.all([
          tab === 'OVERDUE'
            ? loanApi.listOverdue({ page, size: 15 })
            : loanApi.listAdmin({
                status: tab === 'ALL' ? '' : tab,
                page,
                size: 15,
              }),
          loanApi.getStatistics(),
        ])
      })
      .then(([loansRes, statsRes]) => {
        if (!cancelled) {
          setData(loansRes)
          setStats(statsRes)
        }
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load loans.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [tab, page, reloadTick])

  useEffect(() => {
    Promise.all([
      userApi.listUsers({ size: 100 }).catch(() => null),
      bookApi.search({ size: 100, sort: 'title,asc' }).catch(() => null),
    ]).then(([uRes, bRes]) => {
      if (uRes) setUsers(uRes.content)
      if (bRes) setBooks(bRes.content)
    })
  }, [])

  async function handleIssue(e: FormEvent) {
    e.preventDefault()
    if (!userId.trim()) {
      notifyError('Please select or enter a user ID.')
      return
    }
    if (issueMode === 'reservation' && !reservationId.trim()) {
      notifyError('Reservation ID is required for reservation-based issuance.')
      return
    }
    if (issueMode === 'direct' && !bookId) {
      notifyError('Select a book for direct walk-in issuance.')
      return
    }

    setIssuing(true)
    try {
      const issued = await loanApi.issue(
        issueMode === 'reservation'
          ? { userId: userId.trim(), reservationId: reservationId.trim() }
          : { userId: userId.trim(), bookId },
      )
      notifySuccess(`Issued "${issued.bookTitle}" (Copy ${issued.inventoryCode}).`)
      setReservationId('')
      setSearchParams({})
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to issue loan.'))
    } finally {
      setIssuing(false)
    }
  }

  async function handleConfirmReturn() {
    if (!returnTarget) return
    setReturning(true)
    try {
      await loanApi.registerReturn(returnTarget.id)
      notifySuccess(`Registered return for "${returnTarget.bookTitle}" (${returnTarget.inventoryCode}).`)
      setReturnTarget(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to register loan return.'))
    } finally {
      setReturning(false)
    }
  }

  const loans = data?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Loan Management</h1>
          <p className="page-subtitle">Issue physical copies, register returns, and monitor overdue loans.</p>
        </div>
      </div>

      {stats && (
        <div className="stats-grid">
          <div className="stat-card">
            <div className="stat-label">Total Loans</div>
            <div className="stat-value">{stats.totalLoans}</div>
          </div>
          <div className="stat-card">
            <div className="stat-label">Active Loans</div>
            <div className="stat-value">{stats.activeLoans}</div>
          </div>
          <div className="stat-card">
            <div className="stat-label">Overdue Loans</div>
            <div
              className="stat-value"
              style={{ color: stats.overdueLoans > 0 ? 'var(--danger)' : 'var(--primary)' }}
            >
              {stats.overdueLoans}
            </div>
          </div>
          <div className="stat-card">
            <div className="stat-label">Returned Loans</div>
            <div className="stat-value">{stats.returnedLoans}</div>
          </div>
        </div>
      )}

      <div className="card">
        <h2 className="card-title">Issue a Book Loan</h2>
        <div style={{ display: 'flex', gap: '0.5rem', marginBottom: '1rem' }}>
          <button
            type="button"
            className={`btn btn-sm ${issueMode === 'direct' ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => setIssueMode('direct')}
          >
            Direct Walk-In Issue
          </button>
          <button
            type="button"
            className={`btn btn-sm ${issueMode === 'reservation' ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => setIssueMode('reservation')}
          >
            Fulfill READY Reservation
          </button>
        </div>

        <form className="form-grid" onSubmit={handleIssue}>
          <div className="form-row-2">
            <div className="form-field">
              <label htmlFor="loan-user" className="form-label">
                Borrower *
              </label>
              <select
                id="loan-user"
                className="select"
                value={userId}
                onChange={(e) => setUserId(e.target.value)}
                required
              >
                <option value="">Select a registered user...</option>
                {users.map((u) => (
                  <option key={u.id} value={u.id}>
                    {u.firstName} {u.lastName} ({u.email})
                  </option>
                ))}
              </select>
            </div>

            {issueMode === 'reservation' ? (
              <div className="form-field">
                <label htmlFor="loan-res-id" className="form-label">
                  READY Reservation ID *
                </label>
                <input
                  id="loan-res-id"
                  className="input"
                  placeholder="UUID of READY_FOR_PICKUP reservation"
                  value={reservationId}
                  onChange={(e) => setReservationId(e.target.value)}
                  required
                />
              </div>
            ) : (
              <div className="form-field">
                <label htmlFor="loan-book-id" className="form-label">
                  Book (Available Copy) *
                </label>
                <select
                  id="loan-book-id"
                  className="select"
                  value={bookId}
                  onChange={(e) => setBookId(e.target.value)}
                  required
                >
                  <option value="">Select book...</option>
                  {books.map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.title} ({b.availableCopies} available)
                    </option>
                  ))}
                </select>
              </div>
            )}
          </div>

          <div>
            <button type="submit" className="btn btn-primary" disabled={issuing}>
              <BookCheck size={16} />
              {issuing ? 'Issuing...' : 'Issue Loan'}
            </button>
          </div>
        </form>
      </div>

      <div className="card">
        <div className="toolbar">
          {(['ALL', 'ACTIVE', 'OVERDUE', 'RETURNED'] as LoanFilterTab[]).map((t) => (
            <button
              key={t}
              type="button"
              className={`btn btn-sm ${tab === t ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => {
                setTab(t)
                setPage(0)
              }}
            >
              {t === 'ALL' ? 'All Loans' : t}
            </button>
          ))}
        </div>

        {error && <div className="alert alert-error">{error}</div>}

        {loading ? (
          <div className="state-box">Loading loans...</div>
        ) : loans.length === 0 ? (
          <div className="state-box">No loans match this filter.</div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Book / Copy</th>
                    <th>User ID</th>
                    <th>Issued</th>
                    <th>Due Date</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {loans.map((loan) => (
                    <tr key={loan.id}>
                      <td>
                        <strong>{loan.bookTitle}</strong>
                        <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                          Copy {loan.inventoryCode}
                        </div>
                      </td>
                      <td style={{ fontFamily: 'monospace', fontSize: '0.8rem' }}>{loan.userId}</td>
                      <td>{formatDate(loan.issuedAt)}</td>
                      <td>{formatDate(loan.dueDate)}</td>
                      <td>
                        <StatusBadge status={loan.status} />
                      </td>
                      <td>
                        {loan.status !== 'RETURNED' ? (
                          <button
                            type="button"
                            className="btn btn-primary btn-sm"
                            onClick={() => setReturnTarget(loan)}
                          >
                            <CornerDownLeft size={14} />
                            Return Book
                          </button>
                        ) : (
                          <span style={{ color: 'var(--text-muted)', fontSize: '0.84rem' }}>
                            Returned {formatDate(loan.returnedAt)}
                          </span>
                        )}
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
        open={returnTarget !== null}
        title="Register Book Return"
        message={`Mark "${returnTarget?.bookTitle}" (Copy ${returnTarget?.inventoryCode}) as returned? The copy will immediately return to inventory or advance the FIFO reservation queue.`}
        confirmLabel="Register Return"
        danger={false}
        busy={returning}
        onConfirm={handleConfirmReturn}
        onCancel={() => setReturnTarget(null)}
      />
    </div>
  )
}
