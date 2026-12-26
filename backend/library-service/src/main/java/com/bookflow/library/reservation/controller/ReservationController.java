package com.bookflow.library.reservation.controller;

import com.bookflow.library.common.PageResponse;
import com.bookflow.library.common.PaginationUtils;
import com.bookflow.library.reservation.dto.BookQueueResponse;
import com.bookflow.library.reservation.dto.ReservationRequest;
import com.bookflow.library.reservation.dto.ReservationResponse;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.service.ReservationService;
import com.bookflow.library.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@Tag(name = "Reservations", description = "User FIFO book reservations and queue status")
public class ReservationController {

    private static final Set<String> ALLOWED_SORTS = Set.of("createdAt", "assignedAt", "expiresAt", "status", "updatedAt");

    private final ReservationService reservationService;

    @PostMapping("/api/reservations")
    @Operation(summary = "Create a reservation (immediate allocation if copy available, otherwise joins FIFO queue)")
    public ResponseEntity<ReservationResponse> createReservation(@Valid @RequestBody ReservationRequest request) {
        ReservationResponse created = reservationService.createReservation(SecurityUtils.currentUserId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/api/reservations/my")
    @Operation(summary = "List authenticated user's reservations")
    public ResponseEntity<PageResponse<ReservationResponse>> getMyReservations(
            @RequestParam(required = false) ReservationStatus status,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(reservationService.getMyReservations(SecurityUtils.currentUserId(), status, safePageable));
    }

    @GetMapping("/api/reservations/{id}")
    @Operation(summary = "Get reservation details (owner or ADMIN)")
    public ResponseEntity<ReservationResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(reservationService.getById(id, SecurityUtils.currentUser()));
    }

    @DeleteMapping("/api/reservations/{id}")
    @Operation(summary = "Cancel an active WAITING or READY_FOR_PICKUP reservation and trigger FIFO reassignment")
    public ResponseEntity<ReservationResponse> cancel(@PathVariable UUID id) {
        return ResponseEntity.ok(reservationService.cancelReservation(id, SecurityUtils.currentUser()));
    }

    @GetMapping("/api/books/{bookId}/queue")
    @Operation(summary = "View reservation queue summary and caller's queue position for a book")
    public ResponseEntity<BookQueueResponse> getBookQueue(@PathVariable UUID bookId) {
        return ResponseEntity.ok(reservationService.getBookQueue(bookId, SecurityUtils.currentUser()));
    }
}
