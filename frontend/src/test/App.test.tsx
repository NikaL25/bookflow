import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { AppRoutes } from '../App'
import { authApi } from '../api/authApi'
import { bookApi } from '../api/bookApi'
import { categoryApi } from '../api/categoryApi'
import { loanApi } from '../api/loanApi'
import { reservationApi } from '../api/reservationApi'
import { userApi } from '../api/userApi'
import { AuthProvider } from '../context/AuthContext'
import { ToastProvider } from '../context/ToastContext'
import type { BookResponse, PageResponse, UserResponse } from '../types/api'

vi.mock('../api/authApi', () => ({
  authApi: {
    login: vi.fn(),
    register: vi.fn(),
    refresh: vi.fn(),
    logout: vi.fn(),
  },
}))

vi.mock('../api/bookApi', () => ({
  bookApi: {
    search: vi.fn(),
    getById: vi.fn(),
  },
}))

vi.mock('../api/categoryApi', () => ({
  categoryApi: {
    list: vi.fn(),
  },
}))

vi.mock('../api/reservationApi', () => ({
  reservationApi: {
    create: vi.fn(),
    getBookQueue: vi.fn(),
    listMine: vi.fn(),
    cancel: vi.fn(),
  },
}))

vi.mock('../api/loanApi', () => ({
  loanApi: {
    listMine: vi.fn(),
    getStatistics: vi.fn(),
  },
}))

vi.mock('../api/userApi', () => ({
  userApi: {
    getMe: vi.fn(),
    getStats: vi.fn(),
  },
}))

const SAMPLE_USER: UserResponse = {
  id: '11111111-1111-1111-1111-111111111111',
  firstName: 'Ada',
  lastName: 'Lovelace',
  email: 'ada@bookflow.local',
  phoneNumber: '+15550001111',
  enabled: true,
  roles: ['USER'],
  createdAt: '2026-01-01T10:00:00',
  updatedAt: '2026-01-01T10:00:00',
}

const SAMPLE_ADMIN: UserResponse = {
  ...SAMPLE_USER,
  id: '22222222-2222-2222-2222-222222222222',
  firstName: 'Grace',
  lastName: 'Hopper',
  email: 'admin@bookflow.local',
  roles: ['USER', 'ADMIN'],
}

const SAMPLE_BOOK: BookResponse = {
  id: '33333333-3333-3333-3333-333333333333',
  isbn: '978-0132350884',
  title: 'Clean Code',
  description: 'A handbook of agile software craftsmanship.',
  publisher: 'Prentice Hall',
  publicationYear: 2008,
  authorId: '44444444-4444-4444-4444-444444444444',
  author: {
    id: '44444444-4444-4444-4444-444444444444',
    firstName: 'Robert',
    lastName: 'Martin',
    biography: null,
    birthDate: null,
    createdAt: '2026-01-01T10:00:00',
    updatedAt: '2026-01-01T10:00:00',
  },
  categoryId: '55555555-5555-5555-5555-555555555555',
  category: {
    id: '55555555-5555-5555-5555-555555555555',
    name: 'Software Engineering',
    description: null,
    createdAt: '2026-01-01T10:00:00',
    updatedAt: '2026-01-01T10:00:00',
  },
  archived: false,
  totalCopies: 3,
  availableCopies: 2,
  reservedCopies: 1,
  loanedCopies: 0,
  maintenanceCopies: 0,
  lostCopies: 0,
  createdAt: '2026-01-01T10:00:00',
  updatedAt: '2026-01-01T10:00:00',
}

function emptyPage<T>(content: T[] = []): PageResponse<T> {
  return {
    content,
    page: 0,
    size: 12,
    totalElements: content.length,
    totalPages: content.length > 0 ? 1 : 0,
    first: true,
    last: true,
  }
}

function renderAt(initialRoute: string) {
  return render(
    <MemoryRouter initialEntries={[initialRoute]}>
      <ToastProvider>
        <AuthProvider>
          <AppRoutes />
        </AuthProvider>
      </ToastProvider>
    </MemoryRouter>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(authApi.refresh).mockResolvedValue(null)
  vi.mocked(categoryApi.list).mockResolvedValue(emptyPage([SAMPLE_BOOK.category]))
  vi.mocked(bookApi.search).mockResolvedValue(emptyPage([SAMPLE_BOOK]))
  vi.mocked(bookApi.getById).mockResolvedValue(SAMPLE_BOOK)
  vi.mocked(reservationApi.getBookQueue).mockResolvedValue({
    bookId: SAMPLE_BOOK.id,
    bookTitle: SAMPLE_BOOK.title,
    waitingCount: 0,
    readyForPickupCount: 1,
    currentUserQueuePosition: null,
    currentUserReservationStatus: null,
    entries: [],
  })
  vi.mocked(loanApi.getStatistics).mockResolvedValue({
    totalBooks: 10,
    archivedBooks: 1,
    totalCopies: 25,
    availableCopies: 15,
    reservedCopies: 3,
    loanedCopies: 7,
    maintenanceCopies: 0,
    lostCopies: 0,
    activeReservations: 4,
    waitingReservations: 1,
    readyForPickupReservations: 3,
    totalLoans: 40,
    activeLoans: 6,
    overdueLoans: 1,
    returnedLoans: 33,
  })
  vi.mocked(userApi.getStats).mockResolvedValue({
    totalUsers: 12,
    activeUsers: 11,
    blockedUsers: 1,
  })
})

describe('BookFlow Frontend MVP', () => {
  it('renders book catalog with title, author, category, ISBN, and availability', async () => {
    renderAt('/')

    expect(await screen.findByRole('heading', { name: 'Clean Code' })).toBeInTheDocument()
    expect(screen.getByText('Robert Martin')).toBeInTheDocument()
    expect(screen.getByText(/Software Engineering · ISBN 978-0132350884/)).toBeInTheDocument()
    expect(screen.getByText('2 of 3 available')).toBeInTheDocument()
  })

  it('triggers book search with query parameter', async () => {
    const user = userEvent.setup()
    renderAt('/')

    await screen.findByRole('heading', { name: 'Clean Code' })
    const searchInput = screen.getByLabelText(/search books by title or isbn/i)
    await user.type(searchInput, 'Clean')
    await user.click(screen.getByRole('button', { name: 'Search' }))

    await waitFor(() => {
      expect(bookApi.search).toHaveBeenCalledWith(
        expect.objectContaining({ query: 'Clean', page: 0 }),
      )
    })
  })

  it('displays friendly API error message when catalog request fails', async () => {
    vi.mocked(bookApi.search).mockRejectedValueOnce(new Error('Library service unavailable'))
    renderAt('/')

    expect(await screen.findByRole('alert')).toHaveTextContent('Library service unavailable')
  })

  it('validates and submits the login form', async () => {
    const user = userEvent.setup()
    vi.mocked(authApi.login).mockResolvedValueOnce({
      accessToken: 'test-token',
      tokenType: 'Bearer',
      expiresInSeconds: 900,
      user: SAMPLE_USER,
    })

    renderAt('/login')
    await user.click(screen.getByRole('button', { name: /sign in/i }))
    expect(screen.getByRole('alert')).toHaveTextContent(/enter both your email/i)

    await user.type(screen.getByLabelText(/^email$/i), 'ada@bookflow.local')
    await user.type(screen.getByLabelText(/^password$/i), 'SecurePass1')
    await user.click(screen.getByRole('button', { name: /sign in/i }))

    await waitFor(() => {
      expect(authApi.login).toHaveBeenCalledWith({
        email: 'ada@bookflow.local',
        password: 'SecurePass1',
      })
    })
    expect(await screen.findByRole('heading', { name: 'Library Catalog' })).toBeInTheDocument()
  })

  it('validates and submits the registration form', async () => {
    const user = userEvent.setup()
    vi.mocked(authApi.register).mockResolvedValueOnce(SAMPLE_USER)
    vi.mocked(authApi.login).mockResolvedValueOnce({
      accessToken: 'new-token',
      tokenType: 'Bearer',
      expiresInSeconds: 900,
      user: SAMPLE_USER,
    })

    renderAt('/register')
    await user.type(screen.getByLabelText(/first name/i), 'Ada')
    await user.type(screen.getByLabelText(/last name/i), 'Lovelace')
    await user.type(screen.getByLabelText(/^email$/i), 'ada@bookflow.local')
    await user.type(screen.getByLabelText(/^password$/i), 'weak')
    await user.type(screen.getByLabelText(/confirm password/i), 'weak')
    await user.click(screen.getByRole('button', { name: /create account/i }))

    expect(screen.getByRole('alert')).toHaveTextContent(/at least 8 characters/i)

    await user.clear(screen.getByLabelText(/^password$/i))
    await user.clear(screen.getByLabelText(/confirm password/i))
    await user.type(screen.getByLabelText(/^password$/i), 'StrongPass1')
    await user.type(screen.getByLabelText(/confirm password/i), 'StrongPass1')
    await user.click(screen.getByRole('button', { name: /create account/i }))

    await waitFor(() => {
      expect(authApi.register).toHaveBeenCalledWith(
        expect.objectContaining({
          firstName: 'Ada',
          lastName: 'Lovelace',
          email: 'ada@bookflow.local',
        }),
      )
    })
  })

  it('redirects unauthenticated users from protected routes to login', async () => {
    renderAt('/reservations')
    expect(await screen.findByRole('heading', { name: /sign in to bookflow/i })).toBeInTheDocument()
  })

  it('shows USER navigation without Admin link and blocks USER from /admin with 403', async () => {
    vi.mocked(authApi.refresh).mockResolvedValue({
      accessToken: 'user-token',
      tokenType: 'Bearer',
      expiresInSeconds: 900,
      user: SAMPLE_USER,
    })

    renderAt('/admin')

    expect(await screen.findByText(/403 — Access Denied/i)).toBeInTheDocument()
    const mainNav = screen.getByRole('navigation', { name: /main navigation/i })
    expect(mainNav).toHaveTextContent('My Reservations')
    expect(mainNav).toHaveTextContent('My Loans')
    expect(mainNav).not.toHaveTextContent('Admin')
  })

  it('shows ADMIN navigation and loads Admin Dashboard metrics for ADMIN role', async () => {
    vi.mocked(authApi.refresh).mockResolvedValue({
      accessToken: 'admin-token',
      tokenType: 'Bearer',
      expiresInSeconds: 900,
      user: SAMPLE_ADMIN,
    })

    renderAt('/admin')

    expect(await screen.findByRole('heading', { name: 'Admin Dashboard' })).toBeInTheDocument()
    const mainNav = screen.getByRole('navigation', { name: /main navigation/i })
    expect(mainNav).toHaveTextContent('Admin')
    expect(await screen.findByText('25')).toBeInTheDocument()
    expect(await screen.findByText('12')).toBeInTheDocument()
  })

  it('allows an authenticated user to reserve a book from Book Details', async () => {
    const user = userEvent.setup()
    vi.mocked(authApi.refresh).mockResolvedValue({
      accessToken: 'user-token',
      tokenType: 'Bearer',
      expiresInSeconds: 900,
      user: SAMPLE_USER,
    })
    vi.mocked(reservationApi.create).mockResolvedValueOnce({
      id: 'res-1',
      reservationId: 'res-1',
      userId: SAMPLE_USER.id,
      bookId: SAMPLE_BOOK.id,
      bookTitle: SAMPLE_BOOK.title,
      bookIsbn: SAMPLE_BOOK.isbn,
      assignedCopyId: 'copy-1',
      assignedInventoryCode: 'CC-001',
      status: 'READY_FOR_PICKUP',
      queuePosition: null,
      createdAt: '2026-01-01T10:00:00',
      assignedAt: '2026-01-01T10:00:00',
      expiresAt: '2026-01-03T10:00:00',
      fulfilledAt: null,
      cancelledAt: null,
      updatedAt: '2026-01-01T10:00:00',
    })

    renderAt(`/books/${SAMPLE_BOOK.id}`)
    const reserveBtn = await screen.findByRole('button', { name: /reserve book/i })
    await user.click(reserveBtn)

    await waitFor(() => {
      expect(reservationApi.create).toHaveBeenCalledWith(SAMPLE_BOOK.id)
    })
    expect(
      await screen.findByText(/physical copy has been reserved for you/i),
    ).toBeInTheDocument()
  })
})
