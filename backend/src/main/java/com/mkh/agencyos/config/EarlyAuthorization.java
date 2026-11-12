package com.mkh.agencyos.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Applies each endpoint's declared permission BEFORE the request body is read and validated. Spring evaluates
 * {@code @PreAuthorize} only after argument binding, so without this a caller without the permission would get 400/422
 * (and the server would parse their payload) instead of 403. Method security still runs afterwards; this is an
 * earlier, identical check for the two expression shapes the code base uses: hasAuthority('X') and
 * hasAnyAuthority('X','Y'). Any other expression is left to method security alone.
 */
@Configuration(proxyBeanMethods = false)
class EarlyAuthorization implements WebMvcConfigurer {

    private static final Pattern SHAPE = Pattern.compile("^has(?:Any)?Authority\\((.*)\\)$");
    private static final Pattern QUOTED = Pattern.compile("'([A-Z_]+)'");

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new Gate()).addPathPatterns("/api/**");
    }

    static final class Gate implements HandlerInterceptor {
        private final Map<HandlerMethod, List<String>> cache = new ConcurrentHashMap<>();

        @Override
        public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
            if (!(handler instanceof HandlerMethod hm)) return true;
            List<String> required = cache.computeIfAbsent(hm, Gate::required);
            if (required.isEmpty()) return true;
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null) return true; // unauthenticated requests are refused earlier by the filter chain
            for (GrantedAuthority a : auth.getAuthorities()) if (required.contains(a.getAuthority())) return true;
            throw new AccessDeniedException("Missing permission");
        }

        private static List<String> required(HandlerMethod hm) {
            PreAuthorize pa = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), PreAuthorize.class);
            if (pa == null) pa = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), PreAuthorize.class);
            if (pa == null) return List.of();
            Matcher m = SHAPE.matcher(pa.value().trim());
            if (!m.matches()) return List.of();
            return QUOTED.matcher(m.group(1)).results().map(r -> r.group(1)).toList();
        }
    }
}
