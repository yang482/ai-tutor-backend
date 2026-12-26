package com.aitutor.shared.web.auth.request;

public record ChangePasswordRequest(String currentPassword, String newPassword) { }
