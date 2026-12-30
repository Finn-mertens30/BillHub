package com.billhub.auth.dto;

public record AuthResponse(String token, UserDto user) {
}
