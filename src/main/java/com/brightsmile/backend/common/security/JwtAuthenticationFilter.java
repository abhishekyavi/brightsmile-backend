package com.brightsmile.backend.common.security;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads "Authorization: Bearer <jwt>" and populates SecurityContext for either a patient
 * (principal = account UUID, ROLE_PATIENT) or a staff member (principal = StaffPrincipal,
 * ROLE_STAFF + ROLE_<ROLE>).
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String raw = header.substring(7).trim();
            jwtService.parsePatientToken(raw).ifPresentOrElse(accountId -> {
                var auth = new UsernamePasswordAuthenticationToken(accountId, null,
                        List.of(new SimpleGrantedAuthority("ROLE_PATIENT")));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }, () -> jwtService.parseStaffToken(raw).ifPresent(staff -> {
                var auth = new UsernamePasswordAuthenticationToken(staff, null, List.of(
                        new SimpleGrantedAuthority("ROLE_STAFF"),
                        new SimpleGrantedAuthority("ROLE_" + staff.role().toUpperCase(Locale.ROOT))));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }));
        }
        chain.doFilter(request, response);
    }
}
