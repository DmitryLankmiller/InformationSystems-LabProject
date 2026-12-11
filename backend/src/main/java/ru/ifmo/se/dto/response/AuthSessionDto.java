package ru.ifmo.se.dto.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AuthSessionDto {
    private final UserDto user;
    private final String accessToken;
}
