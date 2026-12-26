# BookFlow REST API Contract Reference

All external requests enter through **API Gateway** (`http://localhost:8080`).

## 1. Standard Pagination Wrapper (`PageResponse<T>`)

All paginated endpoints accept `page` (default `0`), `size` (default `20`, max `100`), and `sort` (e.g. `createdAt,desc`) and return:

```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 120,
  "totalPages": 6,
  "first": true,
  "last": false
}
```

## 2. Standard Error Envelope (`ApiErrorResponse`)

All validation, security, domain, and unexpected errors return a uniform JSON body without stack traces or internal SQL details:

```json
{
  "timestamp": "2026-12-25T10:00:00Z",
  "status": 404,
  "error": "NOT_FOUND",
  "message": "Book not found with id: 3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "path": "/api/books/3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "fieldErrors": {}
}
```

### HTTP Status Codes
- `200 OK` — Successful read, `PUT`, or `PATCH`.
- `201 Created` — Successful resource creation (`POST`).
- `204 No Content` — Successful deletion or soft-archival (`DELETE`).
- `400 Bad Request` — Bean validation failure (`fieldErrors` populated) or malformed JSON/parameters.
- `401 Unauthorized` — Missing, expired, invalid, or revoked credentials/tokens.
- `403 Forbidden` — Authenticated user lacks required role or resource ownership.
- `404 Not Found` — Requested entity does not exist.
- `409 Conflict` — Duplicate email/ISBN/category/inventory code, duplicate active reservation, invalid state transition, or active dependencies blocking deletion.
- `422 Unprocessable Entity` — Business rule violation (e.g., max 3 active reservations reached).
- `500 Internal Server Error` — Unexpected server fault (logged internally, safe generic message returned).

## 3. Core Endpoint Contracts

### 3.1 Auth & User Endpoints (`auth-service`)
- `POST /api/auth/register` -> `201 Created` (`UserResponse`)
- `POST /api/auth/login` -> `200 OK` (`AuthenticationResponse`: `{ accessToken, tokenType, expiresInSeconds, user }` + `HttpOnly` refresh cookie + `XSRF-TOKEN` cookie)
- `POST /api/auth/refresh` -> `200 OK` (`AuthenticationResponse` + rotated cookies)
- `POST /api/auth/logout` -> `204 No Content` (revokes token + clears cookies)
- `GET /api/users/me` -> `200 OK` (`UserResponse`)
- `PUT /api/users/me` -> `200 OK` (`UserProfileUpdateRequest` -> `UserResponse`)
- `PATCH /api/users/me` -> `200 OK` (`UserProfilePatchRequest` -> `UserResponse`)
- `POST /api/users/me/password` -> `204 No Content` (`ChangePasswordRequest`)
- `GET /api/users?search=&enabled=&page=0&size=20` -> `200 OK` (`PageResponse<UserResponse>`, `ADMIN`)
- `GET /api/users/stats` -> `200 OK` (`UserStatsResponse`, `ADMIN`)
- `GET /api/users/{id}` -> `200 OK` (`UserResponse`, `ADMIN`)
- `PATCH /api/users/{id}/status` -> `200 OK` (`UpdateUserStatusRequest { enabled }` -> `UserResponse`, `ADMIN`)
- `PATCH /api/users/{id}/role` -> `200 OK` (`UpdateUserRoleRequest { roles }` -> `UserResponse`, `ADMIN`)

### 3.2 Catalog & Inventory Endpoints (`library-service`)
- `POST /api/authors`, `GET /api/authors`, `GET /api/authors/{id}`, `PUT /api/authors/{id}`, `PATCH /api/authors/{id}`, `DELETE /api/authors/{id}`
- `POST /api/categories`, `GET /api/categories`, `GET /api/categories/{id}`, `PUT /api/categories/{id}`, `PATCH /api/categories/{id}`, `DELETE /api/categories/{id}`
- `POST /api/books` -> `201 Created` (`BookRequest` -> `BookResponse`)
- `GET /api/books?query=&title=&isbn=&authorId=&categoryId=&publicationYear=&availableOnly=&page=0&size=12&sort=createdAt,desc` -> `200 OK` (`PageResponse<BookResponse>`)
- `GET /api/books/{id}` -> `200 OK` (`BookResponse` with derived `totalCopies`, `availableCopies`, and `waitingCount`)
- `PUT /api/books/{id}` -> `200 OK` (`BookRequest` -> `BookResponse`)
- `PATCH /api/books/{id}` -> `200 OK` (`BookUpdateRequest` -> `BookResponse`)
- `DELETE /api/books/{id}` -> `204 No Content`
- `POST /api/books/{bookId}/copies` -> `201 Created` (`BookCopyCreateRequest { inventoryCode }` -> `BookCopyResponse`)
- `GET /api/books/{bookId}/copies` -> `200 OK` (`List<BookCopyResponse>`)
- `GET /api/copies/{id}` -> `200 OK` (`BookCopyResponse`)
- `PATCH /api/copies/{id}/status` -> `200 OK` (`BookCopyStatusUpdateRequest { status }` -> `BookCopyResponse`)
- `DELETE /api/copies/{id}` -> `204 No Content`

### 3.3 Reservation & Loan Endpoints (`library-service`)
- `POST /api/reservations` -> `201 Created` (`ReservationRequest { bookId }` -> `ReservationResponse`)
- `GET /api/reservations/my?status=&page=0&size=20` -> `200 OK` (`PageResponse<ReservationResponse>`)
- `GET /api/reservations/{id}` -> `200 OK` (`ReservationResponse`)
- `DELETE /api/reservations/{id}` -> `200 OK` (`ReservationResponse` with `CANCELLED` state)
- `GET /api/books/{bookId}/queue` -> `200 OK` (`BookQueueResponse`)
- `GET /api/admin/reservations?status=&bookId=&userId=&page=0&size=20` -> `200 OK` (`PageResponse<ReservationResponse>`)
- `PATCH /api/admin/reservations/{id}/cancel` -> `200 OK` (`ReservationResponse`)
- `POST /api/admin/loans/issue` -> `201 Created` (`IssueLoanRequest { reservationId, userId }` -> `LoanResponse`)
- `GET /api/loans/my?status=&page=0&size=20` -> `200 OK` (`PageResponse<LoanResponse>`)
- `GET /api/admin/loans?status=&userId=&page=0&size=20` -> `200 OK` (`PageResponse<LoanResponse>`)
- `GET /api/admin/loans/overdue?page=0&size=20` -> `200 OK` (`PageResponse<LoanResponse>`)
- `GET /api/admin/loans/{id}` -> `200 OK` (`LoanResponse`)
- `PATCH /api/admin/loans/{id}/return` -> `200 OK` (`LoanResponse`)
- `GET /api/admin/statistics` -> `200 OK` (`LibraryStatisticsResponse`)
