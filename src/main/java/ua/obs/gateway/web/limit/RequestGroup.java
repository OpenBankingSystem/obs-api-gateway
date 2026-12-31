package ua.obs.gateway.web.limit;

import java.util.List;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/** Requests with a limit of their own. Paths are matched like routes, so an encoded path cannot change its group. */
public enum RequestGroup {
    /** Reachable without a session: passwords, codes, SMS and the bank's catalog. */
    SIGN_IN("/api/auth/**", "/login/**", "/oauth2/**", "/api/public/**"),
    /** Servers of shops: one address sends the requests of many buyers. */
    MERCHANT("/api/merchant/**"),
    GENERAL("/**");

    private final List<PathPattern> patterns;

    RequestGroup(String... patterns) {
        this.patterns = List.of(patterns).stream().map(PathPatternParser.defaultInstance::parse).toList();
    }

    public static RequestGroup of(PathContainer path) {
        for (RequestGroup group : values()) {
            if (group.patterns.stream().anyMatch(pattern -> pattern.matches(path))) {
                return group;
            }
        }
        return GENERAL;
    }
}
