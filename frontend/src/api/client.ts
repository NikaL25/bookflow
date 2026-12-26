import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import type { ApiErrorResponse, AuthenticationResponse } from '../types/api'

const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.trim().replace(/\/+$/, '') || ''

let inMemoryAccessToken: string | null = null
let inMemoryCsrfToken: string | null = null
let sessionExpiredHandler: (() => void) | null = null
let activeRefreshPromise: Promise<string | null> | null = null

export function setAccessToken(token: string | null): void {
  inMemoryAccessToken = token
}

export function getAccessToken(): string | null {
  return inMemoryAccessToken
}

export function setSessionExpiredHandler(handler: (() => void) | null): void {
  sessionExpiredHandler = handler
}

export function getCookie(name: string): string | null {
  if (typeof document === 'undefined') return null
  const prefix = `${name}=`
  const match = document.cookie
    .split(';')
    .map((part) => part.trim())
    .find((part) => part.startsWith(prefix))
  if (!match) return null
  return decodeURIComponent(match.slice(prefix.length))
}

function resolveCsrfToken(): string | null {
  return inMemoryCsrfToken || getCookie('XSRF-TOKEN')
}

async function ensureCsrfTokenForCrossOrigin(): Promise<string | null> {
  const existing = resolveCsrfToken()
  if (existing) return existing
  if (!API_BASE_URL.startsWith('http')) {
    return null
  }
  try {
    const res = await axios.get<{ csrfToken?: string }>(`${API_BASE_URL}/api/auth/csrf`, {
      withCredentials: true,
      headers: { Accept: 'application/json' },
    })
    const token = res.data?.csrfToken || (res.headers['x-xsrf-token'] as string | undefined) || null
    if (token) inMemoryCsrfToken = token
    return token
  } catch {
    return null
  }
}

export const apiClient = axios.create({
  baseURL: API_BASE_URL,
  withCredentials: true,
  headers: {
    'Content-Type': 'application/json',
    Accept: 'application/json',
  },
})

interface RetryableRequestConfig extends InternalAxiosRequestConfig {
  _retry?: boolean
}

apiClient.interceptors.request.use(async (config) => {
  if (inMemoryAccessToken) {
    config.headers.Authorization = `Bearer ${inMemoryAccessToken}`
  }

  const url = config.url ?? ''
  if (url.includes('/api/auth/refresh') || url.includes('/api/auth/logout')) {
    const csrf = (await ensureCsrfTokenForCrossOrigin()) || resolveCsrfToken()
    if (csrf) {
      config.headers['X-XSRF-TOKEN'] = csrf
    }
  }

  return config
})

export async function performTokenRefresh(): Promise<AuthenticationResponse | null> {
  const csrf = await ensureCsrfTokenForCrossOrigin()
  if (!csrf) {
    return null
  }
  const response = await axios.post<AuthenticationResponse>(
    `${API_BASE_URL}/api/auth/refresh`,
    undefined,
    {
      withCredentials: true,
      headers: {
        'X-XSRF-TOKEN': csrf,
        Accept: 'application/json',
      },
    },
  )
  const rotatedCsrf = response.headers['x-xsrf-token'] as string | undefined
  if (rotatedCsrf) {
    inMemoryCsrfToken = rotatedCsrf
  }
  setAccessToken(response.data.accessToken)
  return response.data
}

apiClient.interceptors.response.use(
  (response) => {
    const csrfHeader = response.headers['x-xsrf-token'] as string | undefined
    if (csrfHeader) {
      inMemoryCsrfToken = csrfHeader
    }
    return response
  },
  async (error: AxiosError<ApiErrorResponse>) => {
    const originalRequest = error.config as RetryableRequestConfig | undefined
    const status = error.response?.status
    const requestUrl = originalRequest?.url ?? ''

    const isAuthRoute =
      requestUrl.includes('/api/auth/login') ||
      requestUrl.includes('/api/auth/register') ||
      requestUrl.includes('/api/auth/refresh') ||
      requestUrl.includes('/api/auth/logout')

    if (status === 401 && originalRequest && !originalRequest._retry && !isAuthRoute) {
      originalRequest._retry = true
      try {
        if (!activeRefreshPromise) {
          activeRefreshPromise = performTokenRefresh()
            .then((res) => res?.accessToken ?? null)
            .catch(() => null)
            .finally(() => {
              activeRefreshPromise = null
            })
        }

        const newToken = await activeRefreshPromise
        if (newToken) {
          originalRequest.headers.Authorization = `Bearer ${newToken}`
          return apiClient(originalRequest)
        }
      } catch {
        // Fall through to session expiration cleanup
      }

      setAccessToken(null)
      sessionExpiredHandler?.()
    }

    return Promise.reject(error)
  },
)

export function extractApiError(error: unknown, fallback = 'Something went wrong. Please try again.'): string {
  if (axios.isAxiosError<ApiErrorResponse>(error)) {
    const data = error.response?.data
    if (data?.fieldErrors && Object.keys(data.fieldErrors).length > 0) {
      return Object.values(data.fieldErrors).join('. ')
    }
    if (data?.message) {
      return data.message
    }
    if (error.response?.status === 401) {
      return 'Your session has expired. Please sign in again.'
    }
    if (error.response?.status === 403) {
      return 'You do not have permission to perform this action.'
    }
    if (!error.response) {
      return 'Unable to reach the BookFlow server. Please check your connection.'
    }
  }
  if (error instanceof Error && error.message) {
    return error.message
  }
  return fallback
}
