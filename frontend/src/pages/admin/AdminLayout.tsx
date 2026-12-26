import { NavLink, Outlet } from 'react-router-dom'
import {
  BarChart3,
  BookCopy,
  BookMarked,
  BookOpen,
  BookmarkCheck,
  FolderTree,
  Users,
  UserPen,
} from 'lucide-react'

const ADMIN_LINKS = [
  { to: '/admin', label: 'Dashboard', icon: BarChart3, end: true },
  { to: '/admin/books', label: 'Books', icon: BookOpen, end: false },
  { to: '/admin/authors', label: 'Authors', icon: UserPen, end: false },
  { to: '/admin/categories', label: 'Categories', icon: FolderTree, end: false },
  { to: '/admin/copies', label: 'Copies', icon: BookCopy, end: false },
  { to: '/admin/reservations', label: 'Reservations', icon: BookmarkCheck, end: false },
  { to: '/admin/loans', label: 'Loans', icon: BookMarked, end: false },
  { to: '/admin/users', label: 'Users', icon: Users, end: false },
]

export function AdminLayout() {
  return (
    <div>
      <nav className="admin-tabs" aria-label="Admin sections">
        {ADMIN_LINKS.map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) => `admin-tab${isActive ? ' active' : ''}`}
          >
            <Icon size={15} />
            {label}
          </NavLink>
        ))}
      </nav>
      <Outlet />
    </div>
  )
}
