import { createContext, useContext } from 'react';
import type { AuthUserSummary, RegisterRequest, RegisterResponse } from './authApi';

export interface AuthContextValue {
  user: AuthUserSummary | null;
  sessionId: string | null;
  isAuthenticated: boolean;
  isBootstrapping: boolean;
  sessionExpiredNotice: string | null;
  clearSessionExpiredNotice: () => void;
  login: (email: string, password: string) => Promise<void>;
  register: (payload: RegisterRequest) => Promise<RegisterResponse>;
  logout: () => Promise<void>;
  refreshSession: () => Promise<string | null>;
}

export const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
