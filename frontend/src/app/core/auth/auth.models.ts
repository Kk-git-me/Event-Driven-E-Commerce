export type UserType = 'BUYER' | 'SELLER';

export interface UserResponse {
  id: string;
  username: string;
  name: string;
  email: string | null;
  userType: UserType;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresInMs: number;
  user: UserResponse;
}

export interface RegisterRequest {
  username: string;
  name: string;
  email?: string;
  password: string;
  userType: UserType;
}

export interface LoginRequest {
  username: string;
  password: string;
}

export interface RefreshTokenRequest {
  refreshToken: string;
}

export interface LogoutRequest {
  refreshToken: string;
}

export interface GoogleOnboardingRequest {
  idToken: string;
  userType: UserType;
  username?: string;
}

export interface GoogleOnboardingRequiredPayload {
  errorCode: 'GOOGLE_ONBOARDING_REQUIRED';
  message: string;
  providerUserId: string;
  email?: string;
  name?: string;
}
