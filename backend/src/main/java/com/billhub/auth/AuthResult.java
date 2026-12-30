package com.billhub.auth;

import com.billhub.auth.dto.UserDto;

public record AuthResult(String token, UserDto user) {
}
