import { apiRequest } from '../../shared/api/httpClient';

export const CURRENT_TOS_VERSION = 'v1.0';

export interface UserProfileDto {
  userId: string;
  displayName: string;
  locale: string;
  timeZone: string;
  preferredCurrency: string;
  version: number;
}

export interface AuthUserSummary {
  userId: string;
  email: string;
  emailVerified: boolean;
  accountStatus: string;
  profile: UserProfileDto;
}

export interface AuthTokenResponse {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  sessionId: string;
  user: AuthUserSummary;
}

export interface RegisterRequest {
  email: string;
  password: string;
  displayName: string;
  tosVersion: string;
  locale?: string;
  timeZone?: string;
  preferredCurrency?: string;
}

export interface RegisterResponse {
  userId: string;
  email: string;
  emailVerified: boolean;
  accountStatus: string;
  profile: UserProfileDto;
  createdAt: string;
}

export interface VerifyEmailResponse {
  emailVerified: boolean;
  verifiedAt: string;
}

export interface AcceptedMessageResponse {
  status: string;
  message: string;
}

export interface PasswordResetConfirmResponse {
  passwordUpdated: boolean;
  sessionsRevoked: boolean;
}

export const authApi = {
  register: (payload: RegisterRequest) =>
    apiRequest<RegisterResponse>('/api/v1/auth/register', {
      method: 'POST',
      body: JSON.stringify(payload),
      skipAuthRefresh: true,
    }),

  verifyEmail: (token: string) =>
    apiRequest<VerifyEmailResponse>('/api/v1/auth/verify-email', {
      method: 'POST',
      body: JSON.stringify({ token }),
      skipAuthRefresh: true,
    }),

  resendVerification: (email: string) =>
    apiRequest<AcceptedMessageResponse>('/api/v1/auth/verify-email/resend', {
      method: 'POST',
      body: JSON.stringify({ email }),
      skipAuthRefresh: true,
    }),

  login: (email: string, password: string) =>
    apiRequest<AuthTokenResponse>('/api/v1/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
      skipAuthRefresh: true,
    }),

  refresh: () =>
    apiRequest<AuthTokenResponse>('/api/v1/auth/refresh', {
      method: 'POST',
      skipAuthRefresh: true,
    }),

  logout: () =>
    apiRequest<void>('/api/v1/auth/logout', {
      method: 'POST',
      skipAuthRefresh: true,
    }),

  requestPasswordReset: (email: string) =>
    apiRequest<AcceptedMessageResponse>('/api/v1/auth/password-reset/request', {
      method: 'POST',
      body: JSON.stringify({ email }),
      skipAuthRefresh: true,
    }),

  confirmPasswordReset: (token: string, newPassword: string) =>
    apiRequest<PasswordResetConfirmResponse>('/api/v1/auth/password-reset/confirm', {
      method: 'POST',
      body: JSON.stringify({ token, newPassword }),
      skipAuthRefresh: true,
    }),
};
