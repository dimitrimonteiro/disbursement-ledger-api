package com.dimitrimonteiro.disbursement.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record LoginRequest(@Email @NotBlank String email, @NotBlank String password) {}

    public record LoginResponse(String accessToken, String tokenType, long expiresInSeconds) {}

    public record MeResponse(UUID userId, String email, String role) {}
}
