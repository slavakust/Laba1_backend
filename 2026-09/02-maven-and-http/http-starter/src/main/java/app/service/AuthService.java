package app.service;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.Role;
import app.model.UserAccount;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.web.dto.UserResponse;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AuthService {
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9._-]+$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserResponse register(String id, String username, String password) {
        return createUser(id, username, password, Role.USER);
    }

    @Transactional
    public UserResponse createUser(String id, String username, String password, Role role) {
        if (username == null || username.isBlank()) {
            throw new ValidationException("Username cannot be blank");
        }
        String normalizedUsername = username.trim().toLowerCase(Locale.ROOT);
        if (normalizedUsername.length() < 3 || normalizedUsername.length() > 64 || !VALID_USERNAME.matcher(normalizedUsername).matches()) {
            throw new ValidationException("Username must be 3..64 chars using letters, digits, '.', '-' or '_'");
        }
        if (password == null || password.isBlank() || password.length() < 6 || password.length() > 100) {
            throw new ValidationException("Password must be non-blank between 6 and 100 chars");
        }
        if (role == null) {
            throw new ValidationException("Role is required");
        }

        String userId = resolveOrGenerateId(id);
        if (userRepository.existsById(userId)) {
            throw new ConflictException("User with id " + userId + " already exists");
        }
        if (userRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new ConflictException("Username " + normalizedUsername + " is already taken");
        }

        UserAccount saved = userRepository.save(new UserAccount(
                userId,
                normalizedUsername,
                passwordEncoder.encode(password),
                role
        ));
        return new UserResponse(saved.getId(), saved.getUsername(), saved.getRole());
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(String id, CurrentUser currentUser) {
        if (currentUser == null || currentUser.id() == null) {
            throw new ForbiddenException("Authentication required");
        }
        if (id == null || id.isBlank()) {
            throw new ValidationException("User id is required");
        }
        String trimmedId = id.trim();
        if (!currentUser.isAdmin() && !currentUser.id().equals(trimmedId)) {
            throw new ForbiddenException("Access denied to another user's account");
        }
        UserAccount account = userRepository.findById(trimmedId)
                .orElseThrow(() -> new NotFoundException("User " + trimmedId + " not found"));
        return new UserResponse(account.getId(), account.getUsername(), account.getRole());
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listUsers() {
        return userRepository.findAll(Sort.by("id")).stream()
                .map(u -> new UserResponse(u.getId(), u.getUsername(), u.getRole()))
                .toList();
    }

    private String resolveOrGenerateId(String id) {
        if (id == null || id.isBlank()) {
            return UUID.randomUUID().toString();
        }
        if (id.length() > 64 || !SAFE_ID.matcher(id).matches()) {
            throw new ValidationException("ID must contain only letters, digits, '-' or '_' up to 64 chars");
        }
        return id;
    }
}
