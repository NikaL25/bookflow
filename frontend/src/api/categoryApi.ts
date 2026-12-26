import { apiClient } from './client'
import type { CategoryRequest, CategoryResponse, PageResponse } from '../types/api'

export const categoryApi = {
  async list(params: { search?: string; page?: number; size?: number; sort?: string } = {}): Promise<PageResponse<CategoryResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<CategoryResponse>>('/api/categories', {
      params: cleaned,
    })
    return data
  },

  async getById(id: string): Promise<CategoryResponse> {
    const { data } = await apiClient.get<CategoryResponse>(`/api/categories/${id}`)
    return data
  },

  async create(payload: CategoryRequest): Promise<CategoryResponse> {
    const { data } = await apiClient.post<CategoryResponse>('/api/categories', payload)
    return data
  },

  async replace(id: string, payload: CategoryRequest): Promise<CategoryResponse> {
    const { data } = await apiClient.put<CategoryResponse>(`/api/categories/${id}`, payload)
    return data
  },

  async remove(id: string): Promise<void> {
    await apiClient.delete(`/api/categories/${id}`)
  },
}
