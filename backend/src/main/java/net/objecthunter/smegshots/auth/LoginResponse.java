package net.objecthunter.smegshots.auth;

import net.objecthunter.smegshots.user.UserDto;

public record LoginResponse(String token, UserDto user) {
}
