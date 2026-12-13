package com.example.projtrack.auth.login;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Auth", description = "로그인·로그아웃")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final LoginService loginService;
    private final Environment env;

    @Schema(name = "LoginRequest")
    public record LoginRequest(@NotBlank @Size(max = 200) String username, @NotBlank @Size(max = 200) String password) {}

    /** dev: local 프로필(로그인 화면 없음, X-Dev-User) / form: 아이디·비밀번호 / none: 로그인 미설정 */
    @Schema(name = "AuthConfig")
    public record AuthConfig(String mode) {}

    @Operation(operationId = "getAuthConfig", summary = "로그인 방식")
    @GetMapping("/config")
    public AuthConfig config() {
        return new AuthConfig(env.acceptsProfiles(Profiles.of("local")) ? "dev" : loginService.mode());
    }

    @Operation(operationId = "login", summary = "로그인 (AD 아이디·비밀번호)")
    @PostMapping("/login")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void login(@Valid @RequestBody LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        loginService.login(req.username(), req.password(), request, response);
    }

    @Operation(operationId = "logout", summary = "로그아웃")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        loginService.logout(request, response);
    }
}
