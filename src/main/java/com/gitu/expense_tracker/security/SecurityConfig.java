package com.gitu.expense_tracker.security;

import tools.jackson.databind.ObjectMapper;
import com.gitu.expense_tracker.exception.ApiError;
import com.gitu.expense_tracker.repository.UserRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.session.DisableEncodeUrlFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.filter.CorsFilter;


@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtService jwtService,
                                                   UserRepository userRepository,
                                                   BrowserSessions sessions,
                                                   ApiRateLimits rateLimits,
                                                   ObjectMapper objectMapper,
                                                   @Value("${RENDER:false}") boolean renderHosted,
                                                   @Value("${app.release.maintenance:false}") boolean releaseMaintenance,
                                                   @Value("${app.trusted-ingress-cidrs:}") String trustedIngress) throws Exception {
        http
                // BrowserAuthController checks the exact Origin and a non-simple header for cookie routes.
                // All other authenticated routes use explicit bearer credentials.
                .csrf(csrf -> csrf.disable())
                .formLogin(login -> login.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                .cors(Customizer.withDefaults())
                .headers(headers -> headers
                        .cacheControl(Customizer.withDefaults())
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER))
                        .contentSecurityPolicy(policy -> policy.policyDirectives(
                                "default-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'"))
                        .httpStrictTransportSecurity(hsts -> hsts
                                // Render redirects public HTTP and terminates HTTPS before the app.
                                .requestMatcher(request -> renderHosted || request.isSecure())
                                .maxAgeInSeconds(31536000)
                                .includeSubDomains(true)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(apiErrorEntryPoint(objectMapper))
                        .accessDeniedHandler(apiErrorAccessDeniedHandler(objectMapper)))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/forgot-password", "/api/auth/reset-password", "/api/auth/verify-email").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/browser/login",
                                "/api/auth/browser/{id}/refresh", "/api/auth/browser/{id}/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/health").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(new ApiRequestFilter(objectMapper), DisableEncodeUrlFilter.class)
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, userRepository, sessions, objectMapper),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new ApiRateLimitFilter(rateLimits, objectMapper, new ClientPeer(trustedIngress)),
                        JwtAuthenticationFilter.class);
        if (releaseMaintenance) {
            http.addFilterAfter(new ReleaseMaintenanceFilter(objectMapper), CorsFilter.class);
        }
        return http.build();
    }

    private AuthenticationEntryPoint apiErrorEntryPoint(ObjectMapper json) {
        return (request, response, exception) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            ApiError.write(request, response, json, HttpStatus.UNAUTHORIZED, "Authentication is required");
        };
    }

    private AccessDeniedHandler apiErrorAccessDeniedHandler(ObjectMapper json) {
        return (request, response, exception) -> ApiError.write(request, response, json, HttpStatus.FORBIDDEN,
                "You do not have permission to access this resource");
    }
}
