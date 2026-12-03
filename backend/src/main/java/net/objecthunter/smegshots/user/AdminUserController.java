package net.objecthunter.smegshots.user;

import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final UserService userService;

    public AdminUserController(final UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public List<UserDto> list() {
        return userService.listUsers().stream().map(UserDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserDto create(@Valid @RequestBody final CreateUserRequest request) {
        return UserDto.from(userService.createUser(
                request.username(), request.password(), request.displayName(), request.admin()));
    }

    @PutMapping("/{id}")
    public UserDto update(
            @AuthenticationPrincipal final AuthenticatedUser actor,
            @PathVariable final UUID id,
            @Valid @RequestBody final UpdateUserRequest request) {
        return UserDto.from(userService.updateUser(actor.id(), id, request.username(), request.displayName(), request.admin()));
    }

    @PutMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable final UUID id, @Valid @RequestBody final ResetPasswordRequest request) {
        userService.resetPassword(id, request.newPassword());
    }
}
