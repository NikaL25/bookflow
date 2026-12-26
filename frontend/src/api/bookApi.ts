import { apiClient } from './client'
import type {
  BookCopyResponse,
  BookCopyStatus,
  BookRequest,
  BookResponse,
  PageResponse,
} from '../types/api'

export interface BookSearchParams {
  query?: string
  title?: string
  isbn?: string
  authorId?: string
  categoryId?: string
  publicationYear?: number
  availableOnly?: boolean
  includeArchived?: boolean
  page?: number
  size?: number
  sort?: string
}

export const bookApi = {
  async search(params: BookSearchParams = {}): Promise<PageResponse<BookResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<BookResponse>>('/api/books', {
      params: cleaned,
    })
    return data
  },

  async getById(id: string): Promise<BookResponse> {
    const { data } = await apiClient.get<BookResponse>(`/api/books/${id}`)
    return data
  },

  async create(payload: BookRequest): Promise<BookResponse> {
    const { data } = await apiClient.post<BookResponse>('/api/books', payload)
    return data
  },

  async replace(id: string, payload: BookRequest): Promise<BookResponse> {
    const { data } = await apiClient.put<BookResponse>(`/api/books/${id}`, payload)
    return data
  },

  async deleteOrArchive(id: string): Promise<void> {
    await apiClient.delete(`/api/books/${id}`)
  },

  async listCopies(bookId: string): Promise<BookCopyResponse[]> {
    const { data } = await apiClient.get<BookCopyResponse[]>(`/api/books/${bookId}/copies`)
    return data
  },

  async addCopy(bookId: string, inventoryCode: string): Promise<BookCopyResponse> {
    const { data } = await apiClient.post<BookCopyResponse>(`/api/books/${bookId}/copies`, {
      inventoryCode,
    })
    return data
  },

  async updateCopyStatus(copyId: string, status: BookCopyStatus): Promise<BookCopyResponse> {
    const { data } = await apiClient.patch<BookCopyResponse>(`/api/copies/${copyId}/status`, {
      status,
    })
    return data
  },

  async deleteCopy(copyId: string): Promise<void> {
    await apiClient.delete(`/api/copies/${copyId}`)
  },
}
