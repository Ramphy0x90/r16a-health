package dev.r16a.pulse.common.security;

import dev.r16a.pulse.common.config.PulseProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** Public paths are sign in and register, the session probe, and the heartbeat ping that machines call. */
    static final List<String> PUBLIC_API = List.of(
            "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/session");

    static final String HEARTBEAT_PREFIX = "/api/v1/hb/";

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, ApiAuthenticationEntryPoint entryPoint,
                                    PulseProperties properties, ObjectMapper mapper) throws Exception {
        // These filters are not Spring beans. A bean would also be registered with the servlet container,
        // so each request would run them twice, once outside the security chain.
        CsrfCookieFilter csrfCookie = new CsrfCookieFilter();
        OriginCheckFilter originCheck = new OriginCheckFilter(properties, mapper);
        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers(HEARTBEAT_PREFIX + "**"))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, PUBLIC_API.toArray(String[]::new)).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_API.toArray(String[]::new)).permitAll()
                        .requestMatchers(HEARTBEAT_PREFIX + "**").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // Probes for compose and Kubernetes. Only the health groups are open, and the management port has no public Service.
                        .requestMatchers("/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .anyRequest().authenticated())
                .sessionManagement(session -> session.sessionFixation(fix -> fix.changeSessionId()))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .cacheControl(cache -> { })
                        .frameOptions(frame -> frame.deny()))
                .addFilterAfter(csrfCookie, CsrfFilter.class)
                .addFilterBefore(originCheck, AnonymousAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        // Argon2id with 64 MiB of memory, three passes and one lane. Parameters are recorded in docs/DECISIONS.md.
        return new Argon2PasswordEncoder(16, 32, 1, 65536, 3);
    }

    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy() {
        return new ChangeSessionIdAuthenticationStrategy();
    }

    /**
     * The session cookie. The __Host- prefix requires Secure and Path=/, so it is used whenever
     * PULSE_PUBLIC_URL is https. The dev flag switches to a plain name for http://localhost only.
     */
    @Bean
    CookieSerializer cookieSerializer(PulseProperties properties) {
        boolean secure = !properties.devInsecureCookie();
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName(secure ? "__Host-pulse_session" : "pulse_session");
        serializer.setUseSecureCookie(secure);
        serializer.setUseHttpOnlyCookie(true);
        serializer.setSameSite("Lax");
        serializer.setCookiePath("/");
        return serializer;
    }

    /** Touches the CSRF token so its cookie is written on the first request, before any form is submitted. */
    static class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (token != null) {
                token.getToken();
            }
            chain.doFilter(request, response);
        }
    }

    /**
     * Rejects state changing requests that carry a session cookie but come from another origin.
     * Requests without a cookie are not checked here, because they cannot ride a user's session.
     */
    static class OriginCheckFilter extends OncePerRequestFilter {

        private final Set<String> allowedOrigins;
        private final ObjectMapper mapper;

        OriginCheckFilter(PulseProperties properties, ObjectMapper mapper) {
            // The public URL is always allowed. Extra origins come from PULSE_ALLOWED_ORIGINS, for example
            // a dev server on another port or a future domain.
            Set<String> origins = new HashSet<>();
            origins.add(originOf(properties.publicUrl()));
            if (properties.allowedOrigins() != null) {
                for (String entry : properties.allowedOrigins().split(",")) {
                    if (!entry.isBlank()) {
                        origins.add(originOf(entry.trim()));
                    }
                }
            }
            this.allowedOrigins = Set.copyOf(origins);
            this.mapper = mapper;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            boolean unsafe = !HttpMethod.GET.matches(request.getMethod()) && !HttpMethod.HEAD.matches(request.getMethod())
                    && !HttpMethod.OPTIONS.matches(request.getMethod());
            boolean machinePath = request.getRequestURI().startsWith(HEARTBEAT_PREFIX);
            if (unsafe && !machinePath && request.getCookies() != null) {
                String origin = request.getHeader(HttpHeaders.ORIGIN);
                if (origin == null || !isAllowed(origin)) {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType("application/problem+json");
                    mapper.writeValue(response.getOutputStream(), Map.of(
                            "type", "about:blank",
                            "title", "Forbidden",
                            "status", 403,
                            "detail", "This request did not come from the Pulse web app."));
                    return;
                }
            }
            chain.doFilter(request, response);
        }

        private boolean isAllowed(String origin) {
            String normalised = origin.trim().toLowerCase(Locale.ROOT);
            return allowedOrigins.contains(normalised);
        }

        static String originOf(String publicUrl) {
            URI uri = URI.create(publicUrl);
            String scheme = uri.getScheme();
            int port = uri.getPort();
            String portPart = port == -1 ? "" : ":" + port;
            return (scheme + "://" + uri.getHost() + portPart).toLowerCase(Locale.ROOT);
        }
    }
}
