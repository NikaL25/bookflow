package com.bookflow.library.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class LibraryProperties {

    private String instanceId = "library-service-local";
    private final Diagnostics diagnostics = new Diagnostics();
    private final Jwt jwt = new Jwt();
    private final AuthService authService = new AuthService();
    private final LibraryRules library = new LibraryRules();
    private final LoanSettings loan = new LoanSettings();
    private final Cache cache = new Cache();
    private final Seed seed = new Seed();

    @Getter
    @Setter
    public static class Diagnostics {
        private boolean instanceHeaderEnabled = false;
    }

    @Getter
    @Setter
    public static class Jwt {
        private String issuer = "bookflow-auth-service";
        private String publicKeyLocation;
        private String publicKeyPem;
    }

    @Getter
    @Setter
    public static class AuthService {
        private String baseUrl = "http://auth-service:8081";
        private int connectTimeoutMs = 1000;
        private int readTimeoutMs = 1500;
    }

    @Getter
    @Setter
    public static class LibraryRules {
        private int pickupWindowHours = 48;
        private int defaultLoanDays = 14;
        private int maxActiveReservations = 3;
    }

    @Getter
    @Setter
    public static class LoanSettings {
        private int maxRenewals = 2;
        private int renewalExtensionDays = 7;
        private boolean schedulerEnabled = true;
        private long overdueCheckIntervalMs = 60000;
        private int overdueBatchSize = 100;
    }

    @Getter
    @Setter
    public static class Cache {
        private boolean enabled = true;
        private long defaultTtlSeconds = 300;
        private long bookDetailsTtlSeconds = 300;
        private long bookCatalogTtlSeconds = 120;
        private long authorsTtlSeconds = 900;
        private long categoriesTtlSeconds = 1800;
        private long availabilityTtlSeconds = 45;
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean demoCatalog = false;
    }
}
