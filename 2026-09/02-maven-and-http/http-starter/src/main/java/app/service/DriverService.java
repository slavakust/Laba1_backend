package app.service;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.Driver;
import app.model.UserAccount;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.web.dto.DriverResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DriverService {
    private final DriverRepository driverRepository;
    private final CarRepository carRepository;
    private final RentalRepository rentalRepository;
    private final UserRepository userRepository;
    private final AccessGuard accessGuard;
    private final DomainValidator validator;
    private final DtoMapper mapper;

    public DriverService(
            DriverRepository driverRepository,
            CarRepository carRepository,
            RentalRepository rentalRepository,
            UserRepository userRepository,
            AccessGuard accessGuard,
            DomainValidator validator,
            DtoMapper mapper
    ) {
        this.driverRepository = driverRepository;
        this.carRepository = carRepository;
        this.rentalRepository = rentalRepository;
        this.userRepository = userRepository;
        this.accessGuard = accessGuard;
        this.validator = validator;
        this.mapper = mapper;
    }

    @Transactional
    public DriverResponse createDriver(String id, String name, String email, Integer age, Integer experience, Boolean hasDeposit, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        if (!currentUser.isAdmin() && Boolean.TRUE.equals(hasDeposit)) {
            throw new ForbiddenException("Only admin can set deposit status");
        }
        validator.validateDriverName(name);
        String normalizedEmail = validator.validateAndNormalizeEmail(email);
        validator.validateAgeAndExperience(age, experience);

        String driverId = validator.resolveOrGenerateId(id);
        if (driverRepository.existsById(driverId)) {
            throw new ConflictException("Driver with id " + driverId + " already exists");
        }
        if (driverRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Driver with email " + normalizedEmail + " already exists");
        }

        UserAccount owner = userRepository.findById(currentUser.id())
                .orElseThrow(() -> new NotFoundException("User " + currentUser.id() + " not found"));

        boolean effectiveDeposit = currentUser.isAdmin() && Boolean.TRUE.equals(hasDeposit);
        Driver driver = new Driver(driverId, name.trim(), normalizedEmail, age, experience, effectiveDeposit, owner);
        return mapper.toDriverResponse(driverRepository.save(driver));
    }

    @Transactional(readOnly = true)
    public DriverResponse getDriver(String id, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validId = validator.requireLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        accessGuard.requireDriverAccess(driver, currentUser);
        return mapper.toDriverResponse(driver);
    }

    @Transactional(readOnly = true)
    public List<DriverResponse> listDrivers(Integer minAge, Boolean hasCar, Boolean hasDeposit, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        int effectiveMinAge = (minAge != null) ? minAge : 0;
        List<Boolean> depositValues = (hasDeposit == null) ? List.of(true, false) : List.of(hasDeposit);
        boolean requireHasCar = Boolean.TRUE.equals(hasCar);
        boolean requireNoCar = Boolean.FALSE.equals(hasCar);

        return driverRepository.findFilteredWithDetails(
                        effectiveMinAge, depositValues, requireHasCar, requireNoCar,
                        currentUser.isAdmin(), currentUser.id()
                ).stream()
                .map(mapper::toDriverResponse)
                .toList();
    }

    @Transactional
    public DriverResponse updateDriver(String id, String name, String email, Integer age, Integer experience, Boolean hasDeposit, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validId = validator.requireLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        accessGuard.requireDriverAccess(driver, currentUser);

        if (!currentUser.isAdmin() && hasDeposit != null) {
            throw new ForbiddenException("Only admin can modify deposit status");
        }

        boolean ageChanged = age != null && age != driver.getAge();
        boolean expChanged = experience != null && experience != driver.getExperience();
        boolean depChanged = hasDeposit != null && hasDeposit != driver.isHasDeposit();
        boolean hasActiveRental = carRepository.existsByDriverId(validId) || rentalRepository.existsByDriverIdAndActiveTrue(validId);
        if (hasActiveRental && (ageChanged || expChanged || depChanged)) {
            throw new ConflictException("Cannot change age, experience or deposit status while driver has an active rental");
        }

        String targetName = driver.getName();
        if (name != null) {
            validator.validateDriverName(name);
            targetName = name.trim();
        }

        String targetEmail = driver.getEmail();
        if (email != null) {
            String newEmail = validator.validateAndNormalizeEmail(email);
            if (!newEmail.equalsIgnoreCase(driver.getEmail())) {
                if (driverRepository.existsByEmailIgnoreCase(newEmail)) {
                    throw new ConflictException("Email " + newEmail + " already registered");
                }
                targetEmail = newEmail;
            }
        }

        int targetAge = age != null ? age : driver.getAge();
        int targetExp = experience != null ? experience : driver.getExperience();
        validator.validateAgeAndExperience(targetAge, targetExp);

        boolean targetDeposit = hasDeposit != null ? hasDeposit : driver.isHasDeposit();

        driver.setName(targetName);
        driver.setEmail(targetEmail);
        driver.setAge(targetAge);
        driver.setExperience(targetExp);
        driver.setHasDeposit(targetDeposit);

        return mapper.toDriverResponse(driverRepository.save(driver));
    }

    @Transactional
    public DriverResponse updateDeposit(String id, Boolean hasDeposit, CurrentUser currentUser) {
        accessGuard.requireAdmin(currentUser);
        if (hasDeposit == null) {
            throw new ValidationException("hasDeposit is required");
        }
        String validId = validator.requireLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        boolean hasActiveRental = carRepository.existsByDriverId(validId) || rentalRepository.existsByDriverIdAndActiveTrue(validId);
        if (hasActiveRental && hasDeposit != driver.isHasDeposit()) {
            throw new ConflictException("Cannot change deposit status while driver has an active rental");
        }
        driver.setHasDeposit(hasDeposit);
        return mapper.toDriverResponse(driverRepository.save(driver));
    }

    @Transactional
    public DriverResponse assignOwner(String driverId, String userId, CurrentUser currentUser) {
        accessGuard.requireAdmin(currentUser);
        String validDriverId = validator.requireLookupId(driverId, "Driver");
        String validUserId = validator.requireLookupId(userId, "User");
        Driver driver = driverRepository.findByIdWithDetails(validDriverId)
                .orElseThrow(() -> new NotFoundException("Driver " + validDriverId + " not found"));
        if (driver.getOwner() != null) {
            throw new ConflictException("Driver " + validDriverId + " already has an assigned owner");
        }
        UserAccount targetUser = userRepository.findById(validUserId)
                .orElseThrow(() -> new NotFoundException("User " + validUserId + " not found"));
        driver.setOwner(targetUser);
        return mapper.toDriverResponse(driverRepository.save(driver));
    }

    @Transactional
    public void deleteDriver(String id, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validId = validator.requireLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithOwner(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        accessGuard.requireDriverAccess(driver, currentUser);

        if (carRepository.existsByDriverId(validId) || rentalRepository.existsByDriverIdAndActiveTrue(validId)) {
            throw new ConflictException("Cannot delete driver with active car rental");
        }
        if (rentalRepository.existsByDriverId(validId)) {
            throw new ConflictException("Cannot delete driver " + validId + " with rental history");
        }
        driverRepository.delete(driver);
    }
}
