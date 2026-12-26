export type RoleName = 'USER' | 'ADMIN'

export type BookCopyStatus = 'AVAILABLE' | 'RESERVED' | 'LOANED' | 'MAINTENANCE' | 'LOST'

export type ReservationStatus =
  | 'WAITING'
  | 'READY_FOR_PICKUP'
  | 'FULFILLED'
  | 'EXPIRED'
  | 'CANCELLED'

export type LoanStatus = 'ACTIVE' | 'OVERDUE' | 'RETURNED'

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  first: boolean
  last: boolean
}

export interface ApiErrorResponse {
  timestamp?: string
  status?: number
  error?: string
  message?: string
  path?: string
  fieldErrors?: Record<string, string>
}

export interface UserResponse {
  id: string
  firstName: string
  lastName: string
  email: string
  phoneNumber: string | null
  enabled: boolean
  roles: RoleName[]
  createdAt: string
  updatedAt: string
}

export interface AuthenticationResponse {
  accessToken: string
  tokenType: string
  expiresInSeconds: number
  user: UserResponse
}

export interface UserStatsResponse {
  totalUsers: number
  activeUsers: number
  blockedUsers: number
}

export interface AuthorResponse {
  id: string
  firstName: string
  lastName: string
  biography: string | null
  birthDate: string | null
  createdAt: string
  updatedAt: string
}

export interface AuthorRequest {
  firstName: string
  lastName: string
  biography?: string | null
  birthDate?: string | null
}

export interface CategoryResponse {
  id: string
  name: string
  description: string | null
  createdAt: string
  updatedAt: string
}

export interface CategoryRequest {
  name: string
  description?: string | null
}

export interface BookResponse {
  id: string
  isbn: string
  title: string
  description: string | null
  publisher: string | null
  publicationYear: number | null
  authorId: string
  author: AuthorResponse
  categoryId: string
  category: CategoryResponse
  archived: boolean
  totalCopies: number
  availableCopies: number
  reservedCopies: number
  loanedCopies: number
  maintenanceCopies: number
  lostCopies: number
  createdAt: string
  updatedAt: string
}

export interface BookRequest {
  isbn: string
  title: string
  description?: string | null
  publisher?: string | null
  publicationYear?: number | null
  authorId: string
  categoryId: string
}

export interface BookCopyResponse {
  id: string
  inventoryCode: string
  bookId: string
  bookTitle: string
  status: BookCopyStatus
  createdAt: string
  updatedAt: string
}

export interface ReservationResponse {
  id: string
  reservationId: string
  userId: string
  bookId: string
  bookTitle: string
  bookIsbn: string
  assignedCopyId: string | null
  assignedInventoryCode: string | null
  status: ReservationStatus
  queuePosition: number | null
  createdAt: string
  assignedAt: string | null
  expiresAt: string | null
  fulfilledAt: string | null
  cancelledAt: string | null
  updatedAt: string
}

export interface BookQueueEntry {
  reservationId: string
  userId: string
  queuePosition: number
  status: ReservationStatus
  createdAt: string
}

export interface BookQueueResponse {
  bookId: string
  bookTitle: string
  waitingCount: number
  readyForPickupCount: number
  currentUserQueuePosition: number | null
  currentUserReservationStatus: ReservationStatus | null
  entries: BookQueueEntry[]
}

export interface LoanResponse {
  id: string
  userId: string
  bookCopyId: string
  inventoryCode: string
  bookId: string
  bookTitle: string
  bookIsbn: string
  reservationId: string | null
  issuedAt: string
  dueDate: string
  returnedAt: string | null
  renewalCount: number
  status: LoanStatus
  createdAt: string
  updatedAt: string
}

export interface LoanIssueRequest {
  userId: string
  reservationId?: string | null
  bookCopyId?: string | null
  bookId?: string | null
}

export interface LibraryStatisticsResponse {
  totalBooks: number
  archivedBooks: number
  totalCopies: number
  availableCopies: number
  reservedCopies: number
  loanedCopies: number
  maintenanceCopies: number
  lostCopies: number
  activeReservations: number
  waitingReservations: number
  readyForPickupReservations: number
  totalLoans: number
  activeLoans: number
  overdueLoans: number
  returnedLoans: number
}
