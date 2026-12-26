import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { extractApiError } from '../../api/client'
import { loanApi } from '../../api/loanApi'
import { userApi } from '../../api/userApi'
import type { LibraryStatisticsResponse, UserStatsResponse } from '../../types/api'

export function AdminDashboardPage() {
  const [libStats, setLibStats] = useState<LibraryStatisticsResponse | null>(null)
  const [userStats, setUserStats] = useState<UserStatsResponse | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    async function load() {
      setLoading(true)
      setError(null)
      try {
        const [library, users] = await Promise.all([
          loanApi.getStatistics(),
          userApi.getStats().catch(() => null),
        ])
        if (!cancelled) {
          setLibStats(library)
          setUserStats(users)
        }
      } catch (err) {
        if (!cancelled) {
          setError(extractApiError(err, 'Failed to load library statistics.'))
        }
      } finally {
        if (!cancelled) setLoading(false)
      }
    }
    load()
    return () => {
      cancelled = true
    }
  }, [])

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Admin Dashboard</h1>
          <p className="page-subtitle">Real-time inventory, reservation queue, loan, and member overview.</p>
        </div>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {loading || !libStats ? (
        <div className="card state-box">Loading library metrics...</div>
      ) : (
        <>
          <div className="stats-grid">
            <div className="stat-card">
              <div className="stat-label">Total Books</div>
              <div className="stat-value">{libStats.totalBooks}</div>
              <div className="stat-sub">{libStats.archivedBooks} archived</div>
            </div>

            <div className="stat-card">
              <div className="stat-label">Total Physical Copies</div>
              <div className="stat-value">{libStats.totalCopies}</div>
              <div className="stat-sub">
                {libStats.availableCopies} available · {libStats.reservedCopies} reserved ·{' '}
                {libStats.loanedCopies} loaned
              </div>
            </div>

            <div className="stat-card">
              <div className="stat-label">Active Reservations</div>
              <div className="stat-value">{libStats.activeReservations}</div>
              <div className="stat-sub">
                {libStats.readyForPickupReservations} ready · {libStats.waitingReservations} waiting
              </div>
            </div>

            <div className="stat-card">
              <div className="stat-label">Active Loans</div>
              <div className="stat-value">{libStats.activeLoans}</div>
              <div className="stat-sub">{libStats.returnedLoans} returned all-time</div>
            </div>

            <div className="stat-card">
              <div className="stat-label">Overdue Loans</div>
              <div
                className="stat-value"
                style={{ color: libStats.overdueLoans > 0 ? 'var(--danger)' : 'var(--primary)' }}
              >
                {libStats.overdueLoans}
              </div>
              <div className="stat-sub">Total loans: {libStats.totalLoans}</div>
            </div>

            {userStats && (
              <div className="stat-card">
                <div className="stat-label">Registered Users</div>
                <div className="stat-value">{userStats.totalUsers}</div>
                <div className="stat-sub">
                  {userStats.activeUsers} active · {userStats.blockedUsers} blocked
                </div>
              </div>
            )}
          </div>

          <div className="card">
            <h2 className="card-title">Quick Actions</h2>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.65rem' }}>
              <Link to="/admin/books" className="btn btn-primary btn-sm">
                Manage Books
              </Link>
              <Link to="/admin/copies" className="btn btn-secondary btn-sm">
                Manage Inventory Copies
              </Link>
              <Link to="/admin/reservations" className="btn btn-secondary btn-sm">
                Review Reservations
              </Link>
              <Link to="/admin/loans" className="btn btn-secondary btn-sm">
                Issue &amp; Return Loans
              </Link>
              <Link to="/admin/users" className="btn btn-secondary btn-sm">
                Manage Users
              </Link>
            </div>
          </div>
        </>
      )}
    </div>
  )
}
