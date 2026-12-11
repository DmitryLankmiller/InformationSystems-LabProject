package ru.ifmo.se.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.ToString;

@Data
public class LoginUserDto {
    @NotBlank(message = "Укажите логин.")
    @Size(max = 64, message = "Логин должен содержать не больше {max} символов.")
    private String login;

    @NotBlank(message = "Укажите пароль.")
    @Size(max = 128, message = "Пароль должен содержать не больше {max} символов.")
    @ToString.Exclude
    private String password;
}
