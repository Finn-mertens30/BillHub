package com.billhub.auth.dto;

public record ChangePasswordRequest(String oldPassword, String newPassword) {
}
