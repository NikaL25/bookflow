import { useEffect, useState } from 'react'
import { Eye, Shield, UserCheck, UserX } from 'lucide-react'
import { extractApiError } from '../../api/client'
import { userApi } from '../../api/userApi'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { Pagination } from '../../components/Pagination'
import { StatusBadge } from '../../components/StatusBadge'
import { useToast } from '../../context/ToastContext'
import type { PageResponse, RoleName, UserResponse } from '../../types/api'
import { formatDateTime } from '../../utils/format'

export function AdminUsersPage() {
  const { notifySuccess, notifyError } = useToast()
  const [data, setData] = useState<PageResponse<UserResponse> | null>(null)
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ENABLED' | 'DISABLED'>('ALL')
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [detailUser, setDetailUser] = useState<UserResponse | null>(null)
  const [pendingAction, setPendingAction] = useState<{
    user: UserResponse
    type: 'status' | 'role'
  } | null>(null)
  const [busy, setBusy] = useState(false)
  const [reloadTick, setReloadTick] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setLoading(true)
          setError(null)
        }
        return userApi.listUsers({
          search: search.trim() || undefined,
          enabled: statusFilter === 'ALL' ? undefined : statusFilter === 'ENABLED',
          page,
          size: 15,
        })
      })
      .then((res) => {
        if (!cancelled) setData(res)
      })
      .catch((err) => {
        if (!cancelled) setError(extractApiError(err, 'Failed to load users.'))
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [search, statusFilter, page, reloadTick])

  async function handleViewDetails(userId: string) {
    try {
      const details = await userApi.getById(userId)
      setDetailUser(details)
    } catch (err) {
      notifyError(extractApiError(err, 'Unable to load user details.'))
    }
  }

  async function handleConfirmAction() {
    if (!pendingAction) return
    const { user, type } = pendingAction
    setBusy(true)
    try {
      if (type === 'status') {
        const nextEnabled = !user.enabled
        await userApi.updateStatus(user.id, nextEnabled)
        notifySuccess(
          `${user.email} has been ${nextEnabled ? 'enabled' : 'disabled'}.`,
        )
      } else {
        const isCurrentlyAdmin = user.roles.includes('ADMIN')
        const nextRoles: RoleName[] = isCurrentlyAdmin ? ['USER'] : ['USER', 'ADMIN']
        await userApi.updateRoles(user.id, nextRoles)
        notifySuccess(
          `Updated roles for ${user.email} to ${nextRoles.join(', ')}.`,
        )
      }
      setPendingAction(null)
      setReloadTick((n) => n + 1)
    } catch (err) {
      notifyError(extractApiError(err, 'Could not update user.'))
    } finally {
      setBusy(false)
    }
  }

  const users = data?.content ?? []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">User Management</h1>
          <p className="page-subtitle">Search members, toggle account status, and manage roles.</p>
        </div>
      </div>

      <div className="card">
        <div className="toolbar">
          <input
            type="search"
            className="input"
            style={{ maxWidth: '320px' }}
            placeholder="Search by name or email..."
            value={search}
            onChange={(e) => {
              setSearch(e.target.value)
              setPage(0)
            }}
          />

          <select
            className="select"
            aria-label="Filter users by account status"
            style={{ width: 'auto' }}
            value={statusFilter}
            onChange={(e) => {
              setStatusFilter(e.target.value as 'ALL' | 'ENABLED' | 'DISABLED')
              setPage(0)
            }}
          >
            <option value="ALL">All Accounts</option>
            <option value="ENABLED">Enabled</option>
            <option value="DISABLED">Disabled</option>
          </select>
        </div>

        {error && <div className="alert alert-error">{error}</div>}

        {loading ? (
          <div className="state-box">Loading users...</div>
        ) : users.length === 0 ? (
          <div className="state-box">No users found.</div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Email</th>
                    <th>Roles</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {users.map((u) => {
                    const hasAdmin = u.roles.includes('ADMIN')
                    return (
                      <tr key={u.id}>
                        <td>
                          <strong>
                            {u.firstName} {u.lastName}
                          </strong>
                        </td>
                        <td>{u.email}</td>
                        <td>
                          <div style={{ display: 'flex', gap: '0.3rem', flexWrap: 'wrap' }}>
                            {u.roles.map((r) => (
                              <StatusBadge key={r} status={r} />
                            ))}
                          </div>
                        </td>
                        <td>
                          <StatusBadge status={u.enabled ? 'ENABLED' : 'DISABLED'} />
                        </td>
                        <td>
                          <div className="actions-cell">
                            <button
                              type="button"
                              className="btn btn-secondary btn-sm"
                              onClick={() => handleViewDetails(u.id)}
                            >
                              <Eye size={14} />
                              Details
                            </button>
                            <button
                              type="button"
                              className={`btn btn-sm ${u.enabled ? 'btn-danger' : 'btn-primary'}`}
                              onClick={() => setPendingAction({ user: u, type: 'status' })}
                            >
                              {u.enabled ? <UserX size={14} /> : <UserCheck size={14} />}
                              {u.enabled ? 'Disable' : 'Enable'}
                            </button>
                            <button
                              type="button"
                              className="btn btn-secondary btn-sm"
                              onClick={() => setPendingAction({ user: u, type: 'role' })}
                            >
                              <Shield size={14} />
                              {hasAdmin ? 'Remove Admin' : 'Make Admin'}
                            </button>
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

      {detailUser && (
        <div className="modal-backdrop" role="dialog" aria-modal="true">
          <div className="modal">
            <div className="modal-header">
              <h3>
                {detailUser.firstName} {detailUser.lastName}
              </h3>
            </div>
            <div className="form-grid" style={{ fontSize: '0.92rem' }}>
              <div>
                <strong>User ID:</strong>{' '}
                <span style={{ fontFamily: 'monospace', fontSize: '0.84rem' }}>{detailUser.id}</span>
              </div>
              <div>
                <strong>Email:</strong> {detailUser.email}
              </div>
              <div>
                <strong>Phone:</strong> {detailUser.phoneNumber || '—'}
              </div>
              <div>
                <strong>Status:</strong>{' '}
                <StatusBadge status={detailUser.enabled ? 'ENABLED' : 'DISABLED'} />
              </div>
              <div>
                <strong>Roles:</strong> {detailUser.roles.join(', ')}
              </div>
              <div>
                <strong>Created:</strong> {formatDateTime(detailUser.createdAt)}
              </div>
            </div>
            <div className="modal-footer">
              <button type="button" className="btn btn-primary" onClick={() => setDetailUser(null)}>
                Close
              </button>
            </div>
          </div>
        </div>
      )}

      <ConfirmDialog
        open={pendingAction !== null}
        title={pendingAction?.type === 'status' ? 'Update Account Status' : 'Update User Roles'}
        message={
          pendingAction?.type === 'status'
            ? `Are you sure you want to ${pendingAction.user.enabled ? 'disable' : 'enable'} ${pendingAction.user.email}?`
            : `Are you sure you want to ${pendingAction?.user.roles.includes('ADMIN') ? 'revoke ADMIN from' : 'grant ADMIN to'} ${pendingAction?.user.email}?`
        }
        confirmLabel="Confirm"
        danger={pendingAction?.type === 'status' && pendingAction.user.enabled}
        busy={busy}
        onConfirm={handleConfirmAction}
        onCancel={() => setPendingAction(null)}
      />
    </div>
  )
}
