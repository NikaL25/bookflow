# JWT Authentication & Cookie Security Architecture

## 1. Asymmetric RS256 Token Signing

BookFlow uses **RS256 (RSA Signature with SHA-256)** asymmetric cryptography:

- **Auth Service** mounts both the **RSA 2048-bit Private Key** (`private.pem`) and **Public Key** (`public.pem`). Only Auth Service can issue or sign tokens.
- **API Gateway** and **Library Service** mount **only the RSA Public Key** (`public.pem`). Neither service can forge or issue tokens, yet both verify token authenticity, expiration (`exp`), and issuer (`iss`) locally with zero per-request network round-trips to Auth Service.

### Access Token Specification
- **Default Lifetime**: 15 minutes (`900` seconds, configurable via `JWT_ACCESS_EXPIRATION_SECONDS`).
- **Transport**: `Authorization: Bearer <token>` HTTP header; stored exclusively in React memory (never `localStorage` or `sessionStorage`).
- **Claims**:
  - `sub`: User `UUID`
  - `email`: Normalized user email
  - `roles`: Array of role names (`["USER"]` or `["USER", "ADMIN"]`)
  - `iss`: Configurable issuer (`bookflow-auth-service`)
  - `iat`: Issued-at UTC epoch timestamp
  - `exp`: Expiration UTC epoch timestamp
  - `jti`: Unique token `UUID`

## 2. Refresh Token Rotation & Reuse Detection

- **Default Lifetime**: 7 days (`604800` seconds, configurable via `JWT_REFRESH_EXPIRATION_SECONDS`).
- **Storage in Browser**: `HttpOnly` cookie (`bookflow_refresh_token`) restricted to `Path=/api/auth` so the cookie is never transmitted on ordinary catalog/library API calls and cannot be read by JavaScript (mitigating XSS token theft).
- **Storage in PostgreSQL**: Only the **SHA-256 hash** (`token_hash`) of the 256-bit cryptographically random opaque token is stored in `refresh_tokens`.
- **Rotation & Reuse Policy**:
  1. Every `/api/auth/login` starts a new `family_id`.
  2. `/api/auth/refresh` locks the matching `RefreshToken` row with `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`).
  3. If the token was already rotated (`replaced_by_token_id IS NOT NULL`), **refresh token reuse** is detected: Auth Service immediately revokes **every token in that `family_id`** inside an independent transaction, clears the browser cookie, and returns `401 Unauthorized`.
  4. Otherwise, the current token is marked `revoked = true`, a new opaque refresh token is persisted in the same `family_id`, and a fresh Access Token + rotated `HttpOnly` cookie are returned.

## 3. CSRF Protection for Cookie-Authenticated Endpoints

Ordinary `/api/**` operations authenticate via the `Authorization: Bearer` header (immune to browser-automatic CSRF). However, `/api/auth/refresh` and `/api/auth/logout` rely on the `bookflow_refresh_token` `HttpOnly` cookie.

To protect cookie-authenticated state-changing endpoints:
1. **SameSite Cookie Policy**: Cookies use `SameSite=Lax` (development HTTP) and `SameSite=Strict` + `Secure=true` (production HTTPS, controlled via `APP_COOKIE_SECURE` and `APP_COOKIE_SAME_SITE`).
2. **Double-Submit CSRF Token**: Auth Service issues a non-HttpOnly `XSRF-TOKEN` cookie alongside the refresh cookie (and exposes `GET /api/auth/csrf` if needed). `POST /api/auth/refresh` and `POST /api/auth/logout` require a matching `X-XSRF-TOKEN` request header (constant-time comparison) and validate the `Origin` header when present against the configured allowed CORS origins.

## 4. Stateless Revocation Trade-Off

Disabling an account (`PATCH /api/users/{id}/status`) or logging out immediately revokes all active refresh tokens in PostgreSQL so no new Access Tokens can be minted. Because Access Tokens are stateless JWTs, an already-issued Access Token remains valid until its short 15-minute `exp` elapses (except during asynchronous queue copy assignment, where Library Service checks Auth Service directly before assigning a physical copy).
