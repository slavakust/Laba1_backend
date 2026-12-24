package app.security;

import app.model.Role;
import app.model.UserAccount;
import app.repository.UserRepository;
import app.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private final UserRepository userRepository;
    private final AuthService authService;
    private final TransactionTemplate transactionTemplate;
    private final String adminUsername;
    private final String adminPassword;

    public AdminBootstrap(
            UserRepository userRepository,
            AuthService authService,
            TransactionTemplate transactionTemplate,
            @Value("${app.admin.username:}") String adminUsername,
            @Value("${app.admin.password:}") String adminPassword
    ) {
        this.userRepository = userRepository;
        this.authService = authService;
        this.transactionTemplate = transactionTemplate;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean hasUser = adminUsername != null && !adminUsername.isBlank();
        boolean hasPass = adminPassword != null && !adminPassword.isBlank();
        if (!hasUser && !hasPass) {
            return;
        }
        if (hasUser != hasPass) {
            throw new IllegalStateException("Both APP_ADMIN_USERNAME and APP_ADMIN_PASSWORD must be provided");
        }
        String normalized = adminUsername.trim();
        transactionTemplate.executeWithoutResult(status -> {
            Optional<UserAccount> existing = userRepository.findByUsernameIgnoreCase(normalized);
            if (existing.isPresent()) {
                if (existing.get().getRole() != Role.ADMIN) {
                    throw new IllegalStateException("Configured admin username belongs to a non-admin user");
                }
                return;
            }
            authService.createUser(null, normalized, adminPassword, Role.ADMIN);
        });
    }
}
