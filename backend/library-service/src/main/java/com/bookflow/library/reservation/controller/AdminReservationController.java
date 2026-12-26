package com.bookflow.library.reservation.controller;

import com.bookflow.library.common.PageResponse;
import com.bookflow.library.common.PaginationUtils;
import com.bookflow.library.reservation.dto.BookQueueResponse;
import com.bookflow.library.reservation.dto.ReservationResponse;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.service.ReservationService;
import com.bookflow.library.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/reservations")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin Reservations", description = "Administrative reservation queue inspection and management")
public class AdminReservationController {

    private static final Set<String> ALLOWED_SORTS = Set.of("createdAt", "assignedAt", "expiresAt", "status", "updatedAt");

    private final ReservationService reservationService;

    @GetMapping
    @Operation(summary = "List all reservations with optional status, bookId, and userId filters (ADMIN)")
    public ResponseEntity<PageResponse<ReservationResponse>> listAll(
            @RequestParam(required = false) ReservationStatus status,
            @RequestParam(required = false) UUID bookId,
            @RequestParam(required = false) UUID userId,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(reservationService.listAdminReservations(status, bookId, userId, safePageable));
    }

    @GetMapping("/queue/{bookId}")
    @Operation(summary = "Inspect full FIFO reservation queue for a specific book (ADMIN)")
    public ResponseEntity<BookQueueResponse> getBookQueue(@PathVariable UUID bookId) {
        return ResponseEntity.ok(reservationService.getAdminBookQueue(bookId));
    }

    @PatchMapping("/{id}/cancel")
    @Operation(summary = "Administratively cancel an eligible reservation and reassign physical copy (ADMIN)")
    public ResponseEntity<ReservationResponse> cancelReservation(@PathVariable UUID id) {
        return ResponseEntity.ok(reservationService.cancelReservation(id, SecurityUtils.currentUser()));
    }
}
