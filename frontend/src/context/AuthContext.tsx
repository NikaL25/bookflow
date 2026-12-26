import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react'
import { authApi, type LoginPayload, type RegisterPayload } from '../api/authApi'
import { setAccessToken, setSessionExpiredHandler } from '../api/client'
import { userApi } from '../api/userApi'
import type { UserResponse } from '../types/api'

interface AuthContextValue {
  user: UserResponse | null
  isAuthenticated: boolean
  isAdmin: boolean
  isLoading: boolean
  sessionNotice: string | null
  clearSessionNotice: () => void
  login: (payload: LoginPayload) => Promise<UserResponse>
  register: (payload: RegisterPayload) => Promise<UserResponse>
  logout: () => Promise<void>
  refreshProfile: () => Promise<void>
  setUser: (user: UserResponse | null) => void
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [sessionNotice, setSessionNotice] = useState<string | null>(null)

  useEffect(() => {
    setSessionExpiredHandler(() => {
      setUser(null)
      setAccessToken(null)
      setSessionNotice('Your session has expired. Please sign in again.')
    })

    let cancelled = false
    async function restoreSession() {
      try {
        const refreshed = await authApi.refresh()
        if (!cancelled && refreshed) {
          setUser(refreshed.user)
        }
      } catch {
        if (!cancelled) {
          setAccessToken(null)
          setUser(null)
        }
      } finally {
        if (!cancelled) {
          setIsLoading(false)
        }
      }
    }

    restoreSession()
    return () => {
      cancelled = true
      setSessionExpiredHandler(null)
    }
  }, [])

  const login = useCallback(async (payload: LoginPayload): Promise<UserResponse> => {
    setSessionNotice(null)
    const response = await authApi.login(payload)
    setUser(response.user)
    return response.user
  }, [])

  const register = useCallback(async (payload: RegisterPayload): Promise<UserResponse> => {
    return authApi.register(payload)
  }, [])

  const logout = useCallback(async (): Promise<void> => {
    try {
      await authApi.logout()
    } finally {
      setUser(null)
      setAccessToken(null)
    }
  }, [])

  const refreshProfile = useCallback(async (): Promise<void> => {
    const profile = await userApi.getMe()
    setUser(profile)
  }, [])

  const clearSessionNotice = useCallback(() => setSessionNotice(null), [])

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      isAuthenticated: user !== null,
      isAdmin: user?.roles.includes('ADMIN') ?? false,
      isLoading,
      sessionNotice,
      clearSessionNotice,
      login,
      register,
      logout,
      refreshProfile,
      setUser,
    }),
    [user, isLoading, sessionNotice, clearSessionNotice, login, register, logout, refreshProfile],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider')
  }
  return ctx
}
