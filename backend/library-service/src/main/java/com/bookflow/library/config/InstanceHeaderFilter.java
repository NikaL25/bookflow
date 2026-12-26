package com.bookflow.library.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Emits X-Service-Instance only when explicitly enabled (e.g., development/Compose verification)
 * so load-balanced routing between library-service-1 and library-service-2 can be observed.
 */
@Component
@RequiredArgsConstructor
public class InstanceHeaderFilter extends OncePerRequestFilter {

    private final LibraryProperties libraryProperties;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (libraryProperties.getDiagnostics().isInstanceHeaderEnabled()) {
            response.setHeader("X-Service-Instance", libraryProperties.getInstanceId());
        }
        filterChain.doFilter(request, response);
    }
}
