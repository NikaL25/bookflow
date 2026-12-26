package com.bookflow.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Set;
import java.util.UUID;

/**
 * Strips untrusted client-supplied identity headers, attaches a correlation ID,
 * and logs non-sensitive request metadata (never logging tokens, cookies, or credentials).
 */
@Slf4j
@Component
public class RequestLoggingAndSanitizationFilter implements GlobalFilter, Ordered {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    private static final Set<String> UNTRUSTED_IDENTITY_HEADERS = Set.of(
            "X-User-Id",
            "X-User-Email",
            "X-User-Roles",
            "X-Forwarded-User"
    );

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        long startNanos = System.nanoTime();
        String incomingCorrelationId = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);
        String correlationId = (incomingCorrelationId != null && !incomingCorrelationId.isBlank()
                && incomingCorrelationId.length() <= 64)
                ? incomingCorrelationId
                : UUID.randomUUID().toString();

        ServerHttpRequest sanitizedRequest = exchange.getRequest().mutate()
                .headers(headers -> {
                    UNTRUSTED_IDENTITY_HEADERS.forEach(headers::remove);
                    headers.set(CORRELATION_ID_HEADER, correlationId);
                })
                .build();

        exchange.getResponse().getHeaders().set(CORRELATION_ID_HEADER, correlationId);

        ServerWebExchange mutatedExchange = exchange.mutate().request(sanitizedRequest).build();
        String method = sanitizedRequest.getMethod().name();
        String path = sanitizedRequest.getURI().getRawPath();

        return chain.filter(mutatedExchange)
                .doFinally(signal -> {
                    long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                    Route route = mutatedExchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
                    String routeId = route != null ? route.getId() : "unmatched";
                    int statusCode = mutatedExchange.getResponse().getStatusCode() != null
                            ? mutatedExchange.getResponse().getStatusCode().value()
                            : 0;
                    log.info("gateway request method={} path={} route={} status={} durationMs={} correlationId={}",
                            method, path, routeId, statusCode, elapsedMs, correlationId);
                });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
