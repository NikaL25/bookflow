# Authorization Rules & Role-Based Access Control

## 1. Roles

BookFlow defines two roles mapped to Spring Security `ROLE_` authorities:
- `USER` (`ROLE_USER`) — automatically assigned on public registration. Public registration can never grant `ADMIN`.
- `ADMIN` (`ROLE_ADMIN`) — seeded or promoted by an existing administrator.

## 2. Endpoint Authorization Matrix

### Auth Service (`/api/auth/**`, `/api/users/**`)

| Method & Path | Access | Ownership / Business Constraint |
|---------------|--------|---------------------------------|
| `POST /api/auth/register` | Public | Always assigns `USER` role |
| `POST /api/auth/login` | Public | Rejects `enabled = false` accounts |
| `POST /api/auth/refresh` | Public (Cookie + CSRF) | Rejects revoked, expired, reused tokens, or disabled accounts |
| `POST /api/auth/logout` | Public (Cookie + CSRF) | Revokes active refresh token and clears cookies |
| `GET /api/auth/csrf` | Public | Bootstraps `XSRF-TOKEN` cookie if absent |
| `GET /api/users/me` | Authenticated (`USER`/`ADMIN`) | Principal accesses own profile only |
| `PUT /api/users/me` | Authenticated (`USER`/`ADMIN`) | Replaces profile fields; cannot alter `email` role, status, or password |
| `PATCH /api/users/me` | Authenticated (`USER`/`ADMIN`) | Partial profile update; cannot alter role, status, or password |
| `POST /api/users/me/password` | Authenticated (`USER`/`ADMIN`) | Dedicated password change verifying current password |
| `GET /api/users` | `ADMIN` | Paginated, searchable user list |
| `GET /api/users/stats` | `ADMIN` | User counts for Admin Dashboard |
| `GET /api/users/{id}` | `ADMIN` | View user details |
| `PATCH /api/users/{id}/status` | `ADMIN` | Block/unblock account; prevents disabling the last active `ADMIN` |
| `PATCH /api/users/{id}/role` | `ADMIN` | Update roles; prevents removing `ADMIN` from the last active `ADMIN` |

### Library Service (`/api/books/**`, `/api/authors/**`, `/api/categories/**`, `/api/copies/**`, `/api/reservations/**`, `/api/loans/**`, `/api/admin/**`)

| Method & Path | Access | Ownership / Business Constraint |
|---------------|--------|---------------------------------|
| `GET /api/books`, `GET /api/books/{id}` | Public | Returns non-archived books by default |
| `POST / PUT / PATCH / DELETE /api/books/**` | `ADMIN` | Delete prevented when active loans/reservations exist; archives if history exists |
| `GET /api/authors/**`, `GET /api/categories/**` | Public | Cached read operations |
| `POST / PUT / PATCH / DELETE /api/authors/**` | `ADMIN` | Delete prevented when books reference author |
| `POST / PUT / PATCH / DELETE /api/categories/**` | `ADMIN` | Delete prevented when books reference category |
| `GET /api/books/{bookId}/copies`, `GET /api/copies/{id}` | Authenticated (`USER`/`ADMIN`) | Physical copy status visibility |
| `POST /api/books/{bookId}/copies` | `ADMIN` | Creates physical copy with unique `inventoryCode` |
| `PATCH /api/copies/{id}/status`, `DELETE /api/copies/{id}` | `ADMIN` | Cannot modify/delete copy with active loan or reservation |
| `POST /api/reservations` | Authenticated (`USER`/`ADMIN`) | `userId` extracted strictly from JWT `sub` |
| `GET /api/reservations/my` | Authenticated (`USER`/`ADMIN`) | Returns only principal's own reservations |
| `GET /api/reservations/{id}` | Authenticated (`USER`/`ADMIN`) | Enforces principal ownership unless caller has `ROLE_ADMIN` |
| `DELETE /api/reservations/{id}` | Authenticated (`USER`/`ADMIN`) | User cancels own `WAITING` / `READY_FOR_PICKUP` reservation |
| `GET /api/books/{bookId}/queue` | Authenticated (`USER`/`ADMIN`) | Returns anonymized queue summary for regular users, full details for `ADMIN` |
| `GET /api/admin/reservations` | `ADMIN` | Paginated reservation list with status/book/user filters |
| `PATCH /api/admin/reservations/{id}/cancel` | `ADMIN` | Administrative cancellation with FIFO reassignment |
| `GET /api/loans/my` | Authenticated (`USER`/`ADMIN`) | Returns only principal's own loans |
| `POST /api/admin/loans/issue` | `ADMIN` | Issues `READY_FOR_PICKUP` reservation copy into `ACTIVE` loan |
| `GET /api/admin/loans`, `/overdue`, `/{id}` | `ADMIN` | Administrative loan inspection |
| `PATCH /api/admin/loans/{id}/return` | `ADMIN` | Marks loan `RETURNED`, releases copy, triggers FIFO assignment |
| `GET /api/admin/statistics` | `ADMIN` | Real-time library inventory, queue, and loan metrics |
