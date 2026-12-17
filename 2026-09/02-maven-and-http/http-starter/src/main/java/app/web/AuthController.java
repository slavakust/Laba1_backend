package app.web;

import app.security.CurrentUser;
import app.security.UserPrincipal;
import app.service.AuthService;
import app.web.dto.RegisterRequest;
import app.web.dto.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest req) {
        UserResponse created = authService.register(req.id(), req.username(), req.password());
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/auth/users/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal UserPrincipal principal) {
        CurrentUser user = principal.toCurrentUser();
        return new UserResponse(user.id(), user.username(), user.role());
    }

    @GetMapping("/users/{id}")
    public UserResponse getUser(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        return authService.getUser(id, principal.toCurrentUser());
    }

    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> listUsers() {
        return authService.listUsers();
    }
}
