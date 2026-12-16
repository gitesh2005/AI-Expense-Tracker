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
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import java.time.Instant;
import java.util.Map;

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
                                                   ApiRateLimits rateLimits,
                                                   ObjectMapper objectMapper,
                                                   @Value("${RENDER:false}") boolean renderHosted) throws Exception {
        http
                // Authentication only accepts an explicit Authorization bearer header.
                // Revisit CSRF protection before adding any browser-managed credentials.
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
                        .authenticationEntryPoint(apiErrorEntryPoint(HttpStatus.UNAUTHORIZED, "Authentication is required"))
                        .accessDeniedHandler(apiErrorAccessDeniedHandler()))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/health").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, userRepository),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new ApiRateLimitFilter(rateLimits, objectMapper), JwtAuthenticationFilter.class);
        return http.build();
    }

    private AuthenticationEntryPoint apiErrorEntryPoint(HttpStatus status, String message) {
        return (request, response, exception) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            writeError(response, status, message, request.getRequestURI());
        };
    }

    private AccessDeniedHandler apiErrorAccessDeniedHandler() {
        return (request, response, exception) -> writeError(response, HttpStatus.FORBIDDEN,
                "You do not have permission to access this resource", request.getRequestURI());
    }

    private void writeError(jakarta.servlet.http.HttpServletResponse response, HttpStatus status,
                            String message, String path) throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError error = new ApiError(Instant.now(), status.value(), status.getReasonPhrase(), message, path, Map.of());
        response.getWriter().write(new ObjectMapper().writeValueAsString(error));
    }
}
