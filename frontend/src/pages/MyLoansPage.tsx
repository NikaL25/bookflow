import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { BookMarked, RefreshCw } from 'lucide-react'
import { extractApiError } from '../api/client'
import { loanApi } from '../api/loanApi'
import { Pagination } from '../components/Pagination'
import { StatusBadge } from '../components/StatusBadge'
import { useToast } from '../context/ToastContext'
import type { LoanResponse, LoanStatus, PageResponse } from '../types/api'
import { formatDate } from '../utils/format'

export function MyLoansPage() {
  const { notifySuccess, notifyError } = useToast()
  const [data, setData] = useState<PageResponse<LoanResponse> | null>(null)
  const [statusFilter, setStatusFilter] = useState<LoanStatus | ''>('')
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [renewingId, setRenewingId] = useState<string | null>(null)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return loanApi.listMine({
          status: statusFilter,
          page,
          size: 10,
        })
      })
      .then((res) => {
        if (!cancelled) setData(res)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load your loans.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [statusFilter, page, reloadTick])

  async function handleRenew(loan: LoanResponse) {
    setRenewingId(loan.id)
    try {
      const updated = await loanApi.renew(loan.id)
      notifySuccess(`Renewed "${loan.bookTitle}". New due date: ${formatDate(updated.dueDate)}.`)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Loan renewal is not permitted for this loan.'))
    } finally {
      setRenewingId(null)
    }
  }

  const loans = data?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">My Loans</h1>
          <p className="page-subtitle">View borrowed books, due dates, loan history, and renewals.</p>
        </div>

        <select
          className="select"
          aria-label="Filter loans by status"
          style={{ width: 'auto', minWidth: '170px' }}
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as LoanStatus | '')
            setPage(0)
          }}
        >
          <option value="">All Loans</option>
          <option value="ACTIVE">Active</option>
          <option value="OVERDUE">Overdue</option>
          <option value="RETURNED">Returned</option>
        </select>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      <div className="card">
        {loading ? (
          <div className="state-box">Loading your loans...</div>
        ) : loans.length === 0 ? (
          <div className="state-box">
            <BookMarked size={34} color="#64748b" />
            <h3>No loans found</h3>
            <p>Books issued to you by the library desk will appear here.</p>
          </div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Book / Copy</th>
                    <th>Issued</th>
                    <th>Due Date</th>
                    <th>Returned</th>
                    <th>Renewals</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {loans.map((loan) => (
                    <tr key={loan.id}>
                      <td>
                        <Link to={`/books/${loan.bookId}`} style={{ fontWeight: 600 }}>
                          {loan.bookTitle}
                        </Link>
                        <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                          Copy {loan.inventoryCode}
                        </div>
                      </td>
                      <td>{formatDate(loan.issuedAt)}</td>
                      <td>{formatDate(loan.dueDate)}</td>
                      <td>{formatDate(loan.returnedAt)}</td>
                      <td>{loan.renewalCount}</td>
                      <td>
                        <StatusBadge status={loan.status} />
                      </td>
                      <td>
                        {loan.status === 'ACTIVE' ? (
                          <button
                            type="button"
                            className="btn btn-secondary btn-sm"
                            disabled={renewingId === loan.id}
                            onClick={() => handleRenew(loan)}
                          >
                            <RefreshCw size={14} />
                            {renewingId === loan.id ? 'Renewing...' : 'Renew'}
                          </button>
                        ) : (
                          <span style={{ color: 'var(--text-muted)', fontSize: '0.84rem' }}>—</span>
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
    </div>
  )
}
