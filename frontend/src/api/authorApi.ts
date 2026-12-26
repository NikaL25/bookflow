import { apiClient } from './client'
import type { AuthorRequest, AuthorResponse, PageResponse } from '../types/api'

export const authorApi = {
  async list(params: { search?: string; page?: number; size?: number; sort?: string } = {}): Promise<PageResponse<AuthorResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<AuthorResponse>>('/api/authors', {
      params: cleaned,
    })
    return data
  },

  async getById(id: string): Promise<AuthorResponse> {
    const { data } = await apiClient.get<AuthorResponse>(`/api/authors/${id}`)
    return data
  },

  async create(payload: AuthorRequest): Promise<AuthorResponse> {
    const { data } = await apiClient.post<AuthorResponse>('/api/authors', payload)
    return data
  },

  async replace(id: string, payload: AuthorRequest): Promise<AuthorResponse> {
    const { data } = await apiClient.put<AuthorResponse>(`/api/authors/${id}`, payload)
    return data
  },

  async remove(id: string): Promise<void> {
    await apiClient.delete(`/api/authors/${id}`)
  },
}
