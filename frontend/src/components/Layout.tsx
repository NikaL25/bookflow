import { useState, type ReactNode } from 'react'
import { Link, NavLink, useNavigate } from 'react-router-dom'
import {
  BookMarked,
  BookOpen,
  BookmarkCheck,
  LogIn,
  LogOut,
  Menu,
  Shield,
  User,
  UserPlus,
  X,
} from 'lucide-react'
import { useAuth } from '../context/AuthContext'
import { useToast } from '../context/ToastContext'

export function Layout({ children }: { children: ReactNode }) {
  const { user, isAuthenticated, isAdmin, logout } = useAuth()
  const { notifyInfo } = useToast()
  const navigate = useNavigate()
  const [mobileOpen, setMobileOpen] = useState(false)

  async function handleLogout() {
    await logout()
    setMobileOpen(false)
    notifyInfo('You have been signed out.')
    navigate('/login')
  }

  const closeMenu = () => setMobileOpen(false)

  return (
    <div className="app-shell">
      <header className="navbar">
        <div className="navbar-inner">
          <Link to="/" className="brand" onClick={closeMenu}>
            <BookOpen size={22} />
            <span>BookFlow</span>
          </Link>

          <nav className="nav-links" aria-label="Main navigation">
            <NavLink to="/" end className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>
              <BookOpen size={16} />
              Catalog
            </NavLink>
            {isAuthenticated && (
              <>
                <NavLink
                  to="/reservations"
                  className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
                >
                  <BookmarkCheck size={16} />
                  My Reservations
                </NavLink>
                <NavLink
                  to="/loans"
                  className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
                >
                  <BookMarked size={16} />
                  My Loans
                </NavLink>
                <NavLink
                  to="/profile"
                  className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
                >
                  <User size={16} />
                  Profile
                </NavLink>
              </>
            )}
            {isAdmin && (
              <NavLink
                to="/admin"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Shield size={16} />
                Admin
              </NavLink>
            )}
          </nav>

          <div className="nav-actions">
            {isAuthenticated && user ? (
              <>
                <span className="nav-user-pill">
                  {user.firstName} {user.lastName}
                  {isAdmin && <span className="badge badge-info">ADMIN</span>}
                </span>
                <button type="button" className="btn btn-ghost-light btn-sm" onClick={handleLogout}>
                  <LogOut size={15} />
                  Logout
                </button>
              </>
            ) : (
              <>
                <Link to="/login" className="btn btn-ghost-light btn-sm">
                  <LogIn size={15} />
                  Sign In
                </Link>
                <Link to="/register" className="btn btn-secondary btn-sm">
                  <UserPlus size={15} />
                  Register
                </Link>
              </>
            )}
          </div>

          <button
            type="button"
            className="mobile-menu-btn"
            aria-label="Toggle navigation menu"
            onClick={() => setMobileOpen((prev) => !prev)}
          >
            {mobileOpen ? <X size={20} /> : <Menu size={20} />}
          </button>
        </div>

        <div className={`mobile-drawer${mobileOpen ? ' open' : ''}`}>
          <NavLink to="/" end className="nav-link" onClick={closeMenu}>
            Catalog
          </NavLink>
          {isAuthenticated ? (
            <>
              <NavLink to="/reservations" className="nav-link" onClick={closeMenu}>
                My Reservations
              </NavLink>
              <NavLink to="/loans" className="nav-link" onClick={closeMenu}>
                My Loans
              </NavLink>
              <NavLink to="/profile" className="nav-link" onClick={closeMenu}>
                Profile
              </NavLink>
              {isAdmin && (
                <NavLink to="/admin" className="nav-link" onClick={closeMenu}>
                  Admin Dashboard
                </NavLink>
              )}
              <button
                type="button"
                className="btn btn-ghost-light btn-sm"
                style={{ marginTop: '0.5rem', width: '100%' }}
                onClick={handleLogout}
              >
                <LogOut size={15} />
                Logout
              </button>
            </>
          ) : (
            <>
              <NavLink to="/login" className="nav-link" onClick={closeMenu}>
                Sign In
              </NavLink>
              <NavLink to="/register" className="nav-link" onClick={closeMenu}>
                Register
              </NavLink>
            </>
          )}
        </div>
      </header>

      <main className="main-content">{children}</main>

      <footer className="footer">
        BookFlow Physical Library Management &amp; Reservation Platform
      </footer>
    </div>
  )
}
