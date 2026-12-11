package ru.ifmo.se.security;

import java.security.Principal;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;
import ru.ifmo.se.dto.response.ErrorDto;
import ru.ifmo.se.exception.ErrorCodes;

@Provider
@Priority(Priorities.AUTHENTICATION)
public class JwtAuthFilter implements ContainerRequestFilter {
    @Inject
    private JwtService jwtService;

    @Override
    public void filter(ContainerRequestContext request) {
        var segments = request.getUriInfo().getPathSegments();
        if ("OPTIONS".equals(request.getMethod()) || segments.isEmpty()
            || !segments.getFirst().getPath().equals("import")) {
            return;
        }
        String header = request.getHeaderString(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            unauthorized(request);
            return;
        }
        var user = jwtService.verify(header.substring(7).trim());
        if (user.isEmpty()) {
            unauthorized(request);
            return;
        }
        var authenticatedUser = user.get();
        boolean secure = request.getSecurityContext().isSecure();
        request.setSecurityContext(new SecurityContext() {
            @Override
            public Principal getUserPrincipal() {
                return authenticatedUser::login;
            }

            @Override
            public boolean isUserInRole(String role) {
                return authenticatedUser.role().name().equals(role);
            }

            @Override
            public boolean isSecure() {
                return secure;
            }

            @Override
            public String getAuthenticationScheme() {
                return "Bearer";
            }
        });
    }

    private void unauthorized(ContainerRequestContext request) {
        request.abortWith(Response.status(Response.Status.UNAUTHORIZED)
            .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
            .type(MediaType.APPLICATION_JSON)
            .entity(ErrorDto.builder().code(ErrorCodes.UNAUTHORIZED)
                .message("Войдите в систему, чтобы продолжить.").build())
            .build());
    }
}
