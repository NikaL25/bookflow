import { apiClient } from './client'
import type {
  BookQueueResponse,
  PageResponse,
  ReservationResponse,
  ReservationStatus,
} from '../types/api'

export const reservationApi = {
  async create(bookId: string): Promise<ReservationResponse> {
    const { data } = await apiClient.post<ReservationResponse>('/api/reservations', { bookId })
    return data
  },

  async listMine(params: { status?: ReservationStatus | ''; page?: number; size?: number } = {}): Promise<PageResponse<ReservationResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<ReservationResponse>>('/api/reservations/my', {
      params: cleaned,
    })
    return data
  },

  async cancel(id: string): Promise<ReservationResponse> {
    const { data } = await apiClient.delete<ReservationResponse>(`/api/reservations/${id}`)
    return data
  },

  async getBookQueue(bookId: string): Promise<BookQueueResponse> {
    const { data } = await apiClient.get<BookQueueResponse>(`/api/books/${bookId}/queue`)
    return data
  },

  async listAdmin(params: {
    status?: ReservationStatus | ''
    bookId?: string
    userId?: string
    page?: number
    size?: number
  } = {}): Promise<PageResponse<ReservationResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<ReservationResponse>>(
      '/api/admin/reservations',
      { params: cleaned },
    )
    return data
  },

  async adminCancel(id: string): Promise<ReservationResponse> {
    const { data } = await apiClient.patch<ReservationResponse>(
      `/api/admin/reservations/${id}/cancel`,
    )
    return data
  },
}
