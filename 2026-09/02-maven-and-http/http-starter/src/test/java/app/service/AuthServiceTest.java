package app.service;

import app.exception.ConflictException;
import app.exception.ValidationException;
import app.model.Role;
import app.model.UserAccount;
import app.repository.UserRepository;
import app.web.dto.UserResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class AuthServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = Mockito.mock(UserRepository.class);
        passwordEncoder = Mockito.mock(PasswordEncoder.class);
        authService = new AuthService(userRepository, passwordEncoder);

        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "encoded:" + inv.getArgument(0));
        when(userRepository.save(any(UserAccount.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void testRegisterAlwaysCreatesUserRoleAndNormalizesUsername() {
        when(userRepository.existsById("u-1")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("charlie")).thenReturn(false);

        UserResponse resp = authService.register("u-1", "  Charlie  ", "secret123");
        assertEquals("u-1", resp.id());
        assertEquals("charlie", resp.username());
        assertEquals(Role.USER, resp.role());
        verify(passwordEncoder).encode("secret123");
    }

    @Test
    void testRegisterDuplicateUsernameThrowsConflict() {
        when(userRepository.existsById(anyString())).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("alice")).thenReturn(true);

        assertThrows(ConflictException.class, () -> authService.register(null, "ALICE", "secret123"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void testRegisterValidationFailures() {
        assertThrows(ValidationException.class, () -> authService.register("u-1", "ab", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("u-1", "bad user", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("u-1", "validuser", "12345"));
        assertThrows(ValidationException.class, () -> authService.register("u-1", "validuser", "      "));
        assertThrows(ValidationException.class, () -> authService.register("bad id", "validuser", "secret123"));
        verify(userRepository, never()).save(any());
    }
}
