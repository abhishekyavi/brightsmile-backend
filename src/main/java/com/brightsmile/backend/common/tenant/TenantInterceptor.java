package com.brightsmile.backend.common.tenant;

import java.util.Map;

import com.brightsmile.backend.common.security.StaffPrincipal;
import com.brightsmile.backend.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Resolves {slug} in /api/clinics/{slug}/** to the clinic's organization for the rest of the request,
 * and enforces that staff tokens match the resolved clinic's organization on staff endpoints.
 */
@Component
public class TenantInterceptor implements HandlerInterceptor {

    private final TenantResolver resolver;

    public TenantInterceptor(TenantResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        TenantContext.clear();
        @SuppressWarnings("unchecked")
        Map<String, String> vars = (Map<String, String>) request
                .getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars != null && vars.get("slug") != null) {
            TenantContext.Tenant tenant = resolver.resolve(vars.get("slug"));
            TenantContext.set(tenant);
            enforceStaffTenant(request, tenant);
        }
        return true;
    }

    private void enforceStaffTenant(HttpServletRequest request, TenantContext.Tenant tenant) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (!(pattern instanceof String p)
                || !p.startsWith("/api/clinics/{slug}/staff/")
                || p.startsWith("/api/clinics/{slug}/staff/auth/")) {
            return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof StaffPrincipal staff
                && !tenant.organizationId().equals(staff.organizationId())) {
            throw ApiException.forbidden("You do not have access to this clinic.");
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
            Exception ex) {
        TenantContext.clear();
    }
}
