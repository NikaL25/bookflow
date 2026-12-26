import { apiClient } from './client'
import type {
  LibraryStatisticsResponse,
  LoanIssueRequest,
  LoanResponse,
  LoanStatus,
  PageResponse,
} from '../types/api'

export const loanApi = {
  async listMine(params: { status?: LoanStatus | ''; page?: number; size?: number } = {}): Promise<PageResponse<LoanResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<LoanResponse>>('/api/loans/my', {
      params: cleaned,
    })
    return data
  },

  async renew(id: string): Promise<LoanResponse> {
    const { data } = await apiClient.post<LoanResponse>(`/api/loans/${id}/renew`)
    return data
  },

  async listAdmin(params: {
    status?: LoanStatus | ''
    userId?: string
    bookId?: string
    page?: number
    size?: number
  } = {}): Promise<PageResponse<LoanResponse>> {
    const cleaned = Object.fromEntries(
      Object.entries(params).filter(([, v]) => v !== undefined && v !== '' && v !== null),
    )
    const { data } = await apiClient.get<PageResponse<LoanResponse>>('/api/admin/loans', {
      params: cleaned,
    })
    return data
  },

  async listOverdue(params: { page?: number; size?: number } = {}): Promise<PageResponse<LoanResponse>> {
    const { data } = await apiClient.get<PageResponse<LoanResponse>>('/api/admin/loans/overdue', {
      params,
    })
    return data
  },

  async issue(payload: LoanIssueRequest): Promise<LoanResponse> {
    const { data } = await apiClient.post<LoanResponse>('/api/admin/loans/issue', payload)
    return data
  },

  async registerReturn(id: string): Promise<LoanResponse> {
    const { data } = await apiClient.post<LoanResponse>(`/api/admin/loans/${id}/return`)
    return data
  },

  async getStatistics(): Promise<LibraryStatisticsResponse> {
    const { data } = await apiClient.get<LibraryStatisticsResponse>('/api/admin/loans/statistics')
    return data
  },
}
