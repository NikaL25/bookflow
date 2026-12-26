package com.bookflow.library.loan.controller;

import com.bookflow.library.common.PageResponse;
import com.bookflow.library.common.PaginationUtils;
import com.bookflow.library.loan.dto.LoanResponse;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.service.LoanService;
import com.bookflow.library.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
@Tag(name = "Loans", description = "Authenticated user borrowing history and loan renewals")
public class LoanController {

    private static final Set<String> ALLOWED_SORTS = Set.of("issuedAt", "dueDate", "returnedAt", "status", "createdAt");

    private final LoanService loanService;

    @GetMapping("/my")
    @Operation(summary = "List authenticated user's loan history")
    public ResponseEntity<PageResponse<LoanResponse>> getMyLoans(
            @RequestParam(required = false) LoanStatus status,
            @PageableDefault(size = 20, sort = "issuedAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.DESC, "issuedAt"));
        return ResponseEntity.ok(loanService.getMyLoans(SecurityUtils.currentUserId(), status, safePageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get loan details (owner or ADMIN)")
    public ResponseEntity<LoanResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(loanService.getById(id, SecurityUtils.currentUser()));
    }

    @PostMapping("/{id}/renew")
    @Operation(summary = "Renew an active non-overdue loan if under limit and no users wait in queue")
    public ResponseEntity<LoanResponse> renewLoan(@PathVariable UUID id) {
        return ResponseEntity.ok(loanService.renewLoan(id, SecurityUtils.currentUser()));
    }
}
