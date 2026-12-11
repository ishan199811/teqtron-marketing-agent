package com.salesswift.marketing.config;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Named pilot reviewers per Section 5 ("A person sends everything") and Section 13 (Reviewers).
     * Practice leads approve their offer line; backups and admin can review across lines.
     */
    @Bean
    public UserDetailsService userDetailsService(
            PasswordEncoder encoder,
            @Value("${teqtron.auth.admin-password:teqtron-admin-2026}") String adminPassword,
            @Value("${teqtron.auth.reviewer-password:teqtron-pilot-2026}") String reviewerPassword) {

        UserDetails darshan = User.builder()
                .username("darshan")
                .password(encoder.encode(adminPassword))
                .roles("ADMIN", "PRACTICE_LEAD", "REVIEWER")
                .build();

        UserDetails ediLead = User.builder()
                .username("edi-lead")
                .password(encoder.encode(reviewerPassword))
                .roles("PRACTICE_LEAD", "REVIEWER")
                .build();

        UserDetails plmLead = User.builder()
                .username("plm-lead")
                .password(encoder.encode(reviewerPassword))
                .roles("PRACTICE_LEAD", "REVIEWER")
                .build();

        UserDetails integrationLead = User.builder()
                .username("integration-lead")
                .password(encoder.encode(reviewerPassword))
                .roles("PRACTICE_LEAD", "REVIEWER")
                .build();

        UserDetails aiLead = User.builder()
                .username("ai-lead")
                .password(encoder.encode(reviewerPassword))
                .roles("PRACTICE_LEAD", "REVIEWER")
                .build();

        return new InMemoryUserDetailsManager(darshan, ediLead, plmLead, integrationLead, aiLead);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .httpBasic(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth
                // Approval Desk static UI & public CAN-SPAM unsubscribe endpoint & OpenAPI docs
                .requestMatchers("/", "/index.html", "/styles.css", "/app.js", "/favicon.ico").permitAll()
                .requestMatchers("/api/v1/unsubscribe/**").permitAll()
                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                // Practice lead / Admin write access to Knowledge Base, ICPs, DNC, Inboxes, and Pilot Controls
                .requestMatchers(HttpMethod.POST, "/api/v1/knowledge/**", "/api/v1/icps/**", "/api/v1/dnc/**", "/api/v1/inboxes/**").hasAnyRole("PRACTICE_LEAD", "ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/v1/knowledge/**", "/api/v1/icps/**", "/api/v1/dnc/**", "/api/v1/inboxes/**").hasAnyRole("PRACTICE_LEAD", "ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/v1/knowledge/**", "/api/v1/icps/**", "/api/v1/dnc/**", "/api/v1/inboxes/**").hasAnyRole("PRACTICE_LEAD", "ADMIN")
                // All other API endpoints require an authenticated named reviewer
                .requestMatchers("/api/**").authenticated()
                .anyRequest().permitAll()
            );
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of("http://localhost:3000", "http://localhost:5173", "http://localhost:8080"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
