import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { configureAuthInterceptors, setInMemoryAccessToken } from '../../shared/api/httpClient';
import { authApi, type AuthUserSummary, type RegisterRequest } from './authApi';
import { AuthContext, type AuthContextValue } from './useAuth';

const STANDALONE_PUBLIC_PREFIXES = [
  '/verify-email',
  '/verify-pending',
  '/forgot-password',
  '/reset-password',
  '/legal/',
];

function isStandalonePublicRoute(): boolean {
  if (typeof window === 'undefined') {
    return false;
  }
  return STANDALONE_PUBLIC_PREFIXES.some((prefix) => window.location.pathname.startsWith(prefix));
}

export const AuthProvider: React.FC<{
  children: React.ReactNode;
  skipInitialRefresh?: boolean;
}> = ({ children, skipInitialRefresh = false }) => {
  const [shouldSkipBootstrap] = useState(() => skipInitialRefresh || isStandalonePublicRoute());
  const [user, setUser] = useState<AuthUserSummary | null>(null);
  const [sessionId, setSessionId] = useState<string | null>(null);
  const [isBootstrapping, setIsBootstrapping] = useState(!shouldSkipBootstrap);
  const [sessionExpiredNotice, setSessionExpiredNotice] = useState<string | null>(null);
  const inFlightRefreshRef = useRef<Promise<string | null> | null>(null);

  const clearSessionState = useCallback(() => {
    setInMemoryAccessToken(null);
    setUser(null);
    setSessionId(null);
  }, []);

  const refreshSession = useCallback(async (): Promise<string | null> => {
    if (inFlightRefreshRef.current) {
      return inFlightRefreshRef.current;
    }
    const promise = (async () => {
      try {
        const response = await authApi.refresh();
        setInMemoryAccessToken(response.accessToken);
        setUser(response.user);
        setSessionId(response.sessionId);
        setSessionExpiredNotice(null);
        return response.accessToken;
      } catch {
        clearSessionState();
        return null;
      } finally {
        inFlightRefreshRef.current = null;
      }
    })();
    inFlightRefreshRef.current = promise;
    return promise;
  }, [clearSessionState]);

  useEffect(() => {
    configureAuthInterceptors({
      onRefresh: refreshSession,
      onSessionExpired: () => {
        clearSessionState();
        setSessionExpiredNotice('Your session has expired. Please sign in again.');
      },
    });
  }, [refreshSession, clearSessionState]);

  useEffect(() => {
    if (shouldSkipBootstrap) {
      return;
    }
    let mounted = true;
    void refreshSession().finally(() => {
      if (mounted) {
        setIsBootstrapping(false);
      }
    });
    return () => {
      mounted = false;
    };
  }, [refreshSession, shouldSkipBootstrap]);

  const login = useCallback(async (email: string, password: string) => {
    const response = await authApi.login(email, password);
    setInMemoryAccessToken(response.accessToken);
    setUser(response.user);
    setSessionId(response.sessionId);
    setSessionExpiredNotice(null);
  }, []);

  const register = useCallback(async (payload: RegisterRequest) => {
    return authApi.register(payload);
  }, []);

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } finally {
      clearSessionState();
    }
  }, [clearSessionState]);

  const clearSessionExpiredNotice = useCallback(() => {
    setSessionExpiredNotice(null);
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      sessionId,
      isAuthenticated: user !== null,
      isBootstrapping,
      sessionExpiredNotice,
      clearSessionExpiredNotice,
      login,
      register,
      logout,
      refreshSession,
    }),
    [
      user,
      sessionId,
      isBootstrapping,
      sessionExpiredNotice,
      clearSessionExpiredNotice,
      login,
      register,
      logout,
      refreshSession,
    ],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};
