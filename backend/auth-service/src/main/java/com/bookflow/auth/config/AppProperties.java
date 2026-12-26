package com.bookflow.auth.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Jwt jwt = new Jwt();
    private final Cookie cookie = new Cookie();
    private final Cors cors = new Cors();
    private final Seed seed = new Seed();

    @Getter
    @Setter
    public static class Jwt {
        private String issuer = "bookflow-auth-service";
        private String privateKeyLocation;
        private String publicKeyLocation;
        private String privateKeyPem;
        private String publicKeyPem;
        private long accessExpirationSeconds = 900;
        private long refreshExpirationSeconds = 604800;
    }

    @Getter
    @Setter
    public static class Cookie {
        private String refreshCookieName = "bookflow_refresh_token";
        private String csrfCookieName = "XSRF-TOKEN";
        private String csrfHeaderName = "X-XSRF-TOKEN";
        private boolean secure = false;
        private String sameSite = "Lax";
    }

    @Getter
    @Setter
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>();
        private List<String> allowedOriginPatterns = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean demoUsers = false;
        private String adminEmail = "admin@bookflow.local";
        private String adminPassword = "";
        private String readerEmail = "reader@bookflow.local";
        private String readerPassword = "";
    }
}
