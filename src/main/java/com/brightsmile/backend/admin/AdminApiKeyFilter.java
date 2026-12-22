package com.brightsmile.backend.admin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import com.brightsmile.backend.common.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates /api/admin/** requests using the X-Admin-Key header matched against app.admin.api-key.
 * When app.admin.api-key is unset or blank, no request is authenticated as ADMIN.
 */
public class AdminApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Admin-Key";

    private final byte[] expectedKey;

    public AdminApiKeyFilter(AppProperties properties) {
        String key = properties.admin() == null || properties.admin().apiKey() == null
                ? ""
                : properties.admin().apiKey().trim();
        this.expectedKey = key.isEmpty() ? null : key.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (expectedKey != null && request.getRequestURI().startsWith("/api/admin/")) {
            String provided = request.getHeader(HEADER);
            if (provided != null
                    && MessageDigest.isEqual(expectedKey, provided.trim().getBytes(StandardCharsets.UTF_8))) {
                var auth = new UsernamePasswordAuthenticationToken("admin", null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }
        chain.doFilter(request, response);
    }
}
