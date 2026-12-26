import { apiClient, performTokenRefresh, setAccessToken } from './client'
import type { AuthenticationResponse, UserResponse } from '../types/api'

export interface RegisterPayload {
  firstName: string
  lastName: string
  email: string
  password: string
  phoneNumber?: string
}

export interface LoginPayload {
  email: string
  password: string
}

export const authApi = {
  async register(payload: RegisterPayload): Promise<UserResponse> {
    const { data } = await apiClient.post<UserResponse>('/api/auth/register', payload)
    return data
  },

  async login(payload: LoginPayload): Promise<AuthenticationResponse> {
    const { data } = await apiClient.post<AuthenticationResponse>('/api/auth/login', payload)
    setAccessToken(data.accessToken)
    return data
  },

  async refresh(): Promise<AuthenticationResponse | null> {
    return performTokenRefresh()
  },

  async logout(): Promise<void> {
    try {
      await apiClient.post('/api/auth/logout')
    } finally {
      setAccessToken(null)
    }
  },
}
