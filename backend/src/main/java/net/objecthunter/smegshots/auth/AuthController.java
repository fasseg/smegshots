package net.objecthunter.smegshots.auth;

import java.time.Duration;

import net.objecthunter.smegshots.user.UserDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Duration COOKIE_MAX_AGE = Duration.ofDays(365);

    private final AuthService authService;

    public AuthController(final AuthService authService) {
        this.authService = authService;
    }

    /** Returns the token in the body for apps and additionally sets it as an HttpOnly cookie for browsers. */
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody final LoginRequest request, final HttpServletRequest http) {
        final AuthService.Login login = authService.login(request.username(), request.password(), request.deviceName(), http.getRemoteAddr());
        final ResponseCookie cookie = cookie(login.token(), COOKIE_MAX_AGE, http.isSecure());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new LoginResponse(login.token(), UserDto.from(login.user())));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal final AuthenticatedUser user, final HttpServletRequest http) {
        authService.logout(user.tokenId());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO, http.isSecure()).toString())
                .build();
    }

    private static ResponseCookie cookie(final String value, final Duration maxAge, final boolean secure) {
        return ResponseCookie.from(TokenAuthenticationFilter.COOKIE_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
    }
}
