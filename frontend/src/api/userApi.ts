import { apiClient } from './client'
import type { PageResponse, RoleName, UserResponse, UserStatsResponse } from '../types/api'

export interface ProfileUpdatePayload {
  firstName: string
  lastName: string
  phoneNumber?: string
}

export interface ChangePasswordPayload {
  currentPassword: string
  newPassword: string
}

export const userApi = {
  async getMe(): Promise<UserResponse> {
    const { data } = await apiClient.get<UserResponse>('/api/users/me')
    return data
  },

  async updateMe(payload: ProfileUpdatePayload): Promise<UserResponse> {
    const { data } = await apiClient.put<UserResponse>('/api/users/me', payload)
    return data
  },

  async changePassword(payload: ChangePasswordPayload): Promise<void> {
    await apiClient.post('/api/users/me/password', payload)
  },

  async listUsers(params: {
    search?: string
    enabled?: boolean
    page?: number
    size?: number
  } = {}): Promise<PageResponse<UserResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<UserResponse>>('/api/users', {
      params: cleaned,
    })
    return data
  },

  async getById(id: string): Promise<UserResponse> {
    const { data } = await apiClient.get<UserResponse>(`/api/users/${id}`)
    return data
  },

  async getStats(): Promise<UserStatsResponse> {
    const { data } = await apiClient.get<UserStatsResponse>('/api/users/stats')
    return data
  },

  async updateStatus(id: string, enabled: boolean): Promise<UserResponse> {
    const { data } = await apiClient.patch<UserResponse>(`/api/users/${id}/status`, { enabled })
    return data
  },

  async updateRoles(id: string, roles: RoleName[]): Promise<UserResponse> {
    const { data } = await apiClient.patch<UserResponse>(`/api/users/${id}/role`, { roles })
    return data
  },
}
