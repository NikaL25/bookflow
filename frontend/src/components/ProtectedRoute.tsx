import type { ReactNode } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { ShieldAlert } from 'lucide-react'
import { useAuth } from '../context/AuthContext'

interface ProtectedRouteProps {
  children: ReactNode
  requireAdmin?: boolean
}

export function ProtectedRoute({ children, requireAdmin = false }: ProtectedRouteProps) {
  const { isAuthenticated, isAdmin, isLoading } = useAuth()
  const location = useLocation()

  if (isLoading) {
    return (
      <div className="card state-box">
        <p>Checking your session...</p>
      </div>
    )
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />
  }

  if (requireAdmin && !isAdmin) {
    return (
      <div className="card state-box">
        <ShieldAlert size={40} color="#991b1b" />
        <h3>403 — Access Denied</h3>
        <p>You need an administrator account to access this section.</p>
        <Link to="/" className="btn btn-primary" style={{ marginTop: '0.75rem' }}>
          Back to Catalog
        </Link>
      </div>
    )
  }

  return <>{children}</>
}
