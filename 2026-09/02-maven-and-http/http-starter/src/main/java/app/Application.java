package app;

import app.model.CarType;
import app.model.Role;
import app.model.UserAccount;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.service.AuthService;
import app.service.RentalService;
import app.web.dto.UserResponse;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    @Bean
    @ConditionalOnProperty(name = "app.seed", havingValue = "true", matchIfMissing = true)
    public CommandLineRunner initData(
            CarRepository carRepository,
            DriverRepository driverRepository,
            UserRepository userRepository,
            AuthService authService,
            RentalService service,
            TransactionTemplate transactionTemplate
    ) {
        return args -> transactionTemplate.executeWithoutResult(status -> {
            if (carRepository.count() == 0 && driverRepository.count() == 0) {
                CurrentUser admin = resolveOrCreateUser(userRepository, authService, "usr-admin", "admin", "admin123", Role.ADMIN);
                CurrentUser alice = resolveOrCreateUser(userRepository, authService, "usr-alice", "alice", "alice123", Role.USER);
                CurrentUser bob = resolveOrCreateUser(userRepository, authService, "usr-bob", "bob", "bob123", Role.USER);
                service.createCar("car-eco-1", "Kia", "Rio", "A101AA", 2021, 45000.0, CarType.ECONOMY, admin);
                service.createCar("car-prem-1", "Porsche", "Panamera", "P777PP", 2024, 5000.0, CarType.PREMIUM, admin);
                service.createDriver("drv-1", "Alice Young", "alice@test.com", 19, 1, false, alice);
                service.createDriver("drv-2", "Bob Senior", "bob@test.com", 30, 7, true, bob);
            }
        });
    }

    private static CurrentUser resolveOrCreateUser(
            UserRepository userRepository,
            AuthService authService,
            String id,
            String username,
            String password,
            Role role
    ) {
        return userRepository.findByUsernameIgnoreCase(username)
                .map(u -> new CurrentUser(u.getId(), u.getUsername(), u.getRole()))
                .orElseGet(() -> {
                    UserResponse created = authService.createUser(id, username, password, role);
                    return new CurrentUser(created.id(), created.username(), created.role());
                });
    }
}
