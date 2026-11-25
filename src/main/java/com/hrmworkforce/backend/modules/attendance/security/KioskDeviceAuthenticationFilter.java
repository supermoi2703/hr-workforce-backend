package com.hrmworkforce.backend.modules.attendance.security;

import com.hrmworkforce.backend.modules.attendance.service.KioskDeviceService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@RequiredArgsConstructor
public class KioskDeviceAuthenticationFilter extends OncePerRequestFilter {

    public static final String TOKEN_HEADER = "X-Kiosk-Token";
    public static final String TOKEN_SCHEME = "kioskToken";

    private final KioskDeviceService devices;
    private final RequestMatcher tokenRoutes;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !tokenRoutes.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        devices.authenticate(request.getHeader(TOKEN_HEADER)).ifPresent(principal -> {
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null,
                    List.of(new SimpleGrantedAuthority(PermissionCodes.ATTENDANCE_KIOSK))));
            SecurityContextHolder.setContext(context);
        });
        chain.doFilter(request, response);
    }
}
