package ru.ifmo.se.resource;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import ru.ifmo.se.dto.request.LoginUserDto;
import ru.ifmo.se.dto.request.RegisterUserDto;
import ru.ifmo.se.dto.response.AuthSessionDto;
import ru.ifmo.se.dto.response.ErrorDto;
import ru.ifmo.se.dto.response.UserDto;
import ru.ifmo.se.exception.ErrorCodes;
import ru.ifmo.se.model.User;
import ru.ifmo.se.security.JwtService;
import ru.ifmo.se.service.UserService;

@Path("auth")
@RequestScoped
@Produces(MediaType.APPLICATION_JSON)
public class AuthResource {
    @Inject
    private UserService userService;
    @Inject
    private JwtService jwtService;

    @POST
    @Path("register")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response register(@NotNull @Valid RegisterUserDto dto) {
        var user = userService.register(dto);
        if (user.isEmpty()) {
            return Response.status(Response.Status.CONFLICT)
                .entity(ErrorDto.builder()
                    .code(ErrorCodes.CONFLICT)
                    .message("Пользователь с таким логином уже существует.")
                    .build())
                .build();
        }
        return session(user.get(), Response.Status.CREATED);
    }

    @POST
    @Path("login")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response login(@NotNull @Valid LoginUserDto dto) {
        var user = userService.authenticate(dto.getLogin(), dto.getPassword());
        if (user.isEmpty()) {
            return Response.status(Response.Status.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .entity(ErrorDto.builder().code(ErrorCodes.UNAUTHORIZED)
                    .message("Неверный логин или пароль.").build())
                .build();
        }
        return session(user.get(), Response.Status.OK);
    }

    private Response session(User user, Response.Status status) {
        return Response.status(status)
            .entity(new AuthSessionDto(UserDto.from(user), jwtService.issue(user)))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .build();
    }
}
