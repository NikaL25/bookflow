package com.bookflow.library.loan.controller;

import com.bookflow.library.common.PageResponse;
import com.bookflow.library.common.PaginationUtils;
import com.bookflow.library.loan.dto.LibraryStatisticsResponse;
import com.bookflow.library.loan.dto.LoanRequest;
import com.bookflow.library.loan.dto.LoanResponse;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.service.LoanService;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin Loans & Statistics", description = "Administrative book issuance, returns, overdue tracking, and library metrics")
public class AdminLoanController {

    private static final Set<String> ALLOWED_SORTS = Set.of("issuedAt", "dueDate", "returnedAt", "status", "createdAt");

    private final LoanService loanService;

    @PostMapping("/api/admin/loans/issue")
    @Operation(summary = "Issue a reserved or directly available physical copy (ADMIN)")
    public ResponseEntity<LoanResponse> issueLoan(@Valid @RequestBody LoanRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(loanService.issueLoan(request));
    }

    @PostMapping("/api/admin/loans/{id}/return")
    @Operation(summary = "Register a physical book return and trigger FIFO queue allocation (ADMIN)")
    public ResponseEntity<LoanResponse> returnLoanPost(@PathVariable UUID id) {
        return ResponseEntity.ok(loanService.returnLoan(id));
    }

    @PatchMapping("/api/admin/loans/{id}/return")
    @Operation(summary = "Register a physical book return (PATCH alias) and trigger FIFO queue allocation (ADMIN)")
    public ResponseEntity<LoanResponse> returnLoanPatch(@PathVariable UUID id) {
        return ResponseEntity.ok(loanService.returnLoan(id));
    }

    @GetMapping("/api/admin/loans")
    @Operation(summary = "List all loans with optional status, userId, and bookId filters (ADMIN)")
    public ResponseEntity<PageResponse<LoanResponse>> listAll(
            @RequestParam(required = false) LoanStatus status,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) UUID bookId,
            @PageableDefault(size = 20, sort = "issuedAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.DESC, "issuedAt"));
        return ResponseEntity.ok(loanService.listAdminLoans(status, userId, bookId, safePageable));
    }

    @GetMapping("/api/admin/loans/overdue")
    @Operation(summary = "List all overdue loans (ADMIN)")
    public ResponseEntity<PageResponse<LoanResponse>> listOverdue(
            @PageableDefault(size = 20, sort = "dueDate", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.ASC, "dueDate"));
        return ResponseEntity.ok(loanService.listOverdueLoans(safePageable));
    }

    @GetMapping("/api/admin/loans/{id}")
    @Operation(summary = "Get any loan details by ID (ADMIN)")
    public ResponseEntity<LoanResponse> getLoanById(@PathVariable UUID id) {
        return ResponseEntity.ok(loanService.getById(id, SecurityUtils.currentUser()));
    }

    @GetMapping({"/api/admin/loans/statistics", "/api/admin/statistics"})
    @Operation(summary = "Get real-time catalog, inventory, reservation queue, and loan statistics (ADMIN)")
    public ResponseEntity<LibraryStatisticsResponse> getStatistics() {
        return ResponseEntity.ok(loanService.getStatistics());
    }
}
