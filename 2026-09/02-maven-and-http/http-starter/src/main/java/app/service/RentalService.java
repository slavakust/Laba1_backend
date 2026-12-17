package app.service;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.*;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.web.dto.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class RentalService {
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern VALID_EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final double MAX_MILEAGE = 10_000_000.0;
    private static final double MAX_DISTANCE = 1_000_000.0;
    private static final long MAX_HOURS = 10_000L;

    private final CarRepository carRepository;
    private final DriverRepository driverRepository;
    private final RentalRepository rentalRepository;
    private final UserRepository userRepository;

    public RentalService(
            CarRepository carRepository,
            DriverRepository driverRepository,
            RentalRepository rentalRepository,
            UserRepository userRepository
    ) {
        this.carRepository = carRepository;
        this.driverRepository = driverRepository;
        this.rentalRepository = rentalRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public CarResponse createCar(String id, String brand, String model, String plateNumber, Integer year, Double mileage, CarType type, CurrentUser currentUser) {
        requireAdmin(currentUser);
        if (brand == null || brand.isBlank() || brand.trim().length() > 100) throw new ValidationException("Brand must be non-blank up to 100 chars");
        if (model == null || model.isBlank() || model.trim().length() > 100) throw new ValidationException("Model must be non-blank up to 100 chars");
        if (plateNumber == null || plateNumber.isBlank() || plateNumber.trim().length() > 32) throw new ValidationException("Plate number must be non-blank up to 32 chars");
        if (type == null) throw new ValidationException("Car type must be ECONOMY or PREMIUM");
        if (year == null) throw new ValidationException("Production year is required");
        if (mileage == null || !Double.isFinite(mileage) || mileage < 0 || mileage > MAX_MILEAGE) {
            throw new ValidationException("Mileage must be finite between 0 and " + MAX_MILEAGE);
        }

        int maxYear = Year.now().getValue() + 1;
        if (year < 1990 || year > maxYear) throw new ValidationException("Year must be between 1990 and " + maxYear);

        String plate = plateNumber.trim().toUpperCase(Locale.ROOT);
        String carId = resolveOrGenerateId(id);

        if (carRepository.existsById(carId)) {
            throw new ConflictException("Car with id " + carId + " already exists");
        }
        if (carRepository.existsByPlateNumberIgnoreCase(plate)) {
            throw new ConflictException("Car with plate " + plate + " already exists");
        }

        Car car = (type == CarType.PREMIUM)
                ? new PremiumCar(carId, brand.trim(), model.trim(), plate, year, mileage)
                : new EconomyCar(carId, brand.trim(), model.trim(), plate, year, mileage);

        return toCarResponse(carRepository.save(car), currentUser);
    }

    @Transactional(readOnly = true)
    public CarResponse getCar(String id, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validId = requireExistingLookupId(id, "Car");
        Car car = carRepository.findByIdWithDriver(validId)
                .orElseThrow(() -> new NotFoundException("Car " + validId + " not found"));
        return toCarResponse(car, currentUser);
    }

    @Transactional(readOnly = true)
    public List<CarResponse> listCars(CarType type, CarStatus status, Integer minYear, String modelQuery, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        List<Class<? extends Car>> carClasses = switch (type) {
            case ECONOMY -> List.of(EconomyCar.class);
            case PREMIUM -> List.of(PremiumCar.class);
            case null -> List.of(EconomyCar.class, PremiumCar.class);
        };
        List<CarStatus> statuses = (status == null)
                ? List.of(CarStatus.AVAILABLE, CarStatus.RENTED)
                : List.of(status);
        int effectiveMinYear = (minYear != null) ? minYear : Integer.MIN_VALUE;
        String pattern;
        if (modelQuery == null || modelQuery.isBlank()) {
            pattern = "%";
        } else {
            String escaped = modelQuery.trim().toLowerCase(Locale.ROOT)
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_");
            pattern = "%" + escaped + "%";
        }

        return carRepository.findFilteredWithDriver(carClasses, statuses, effectiveMinYear, pattern).stream()
                .map(car -> toCarResponse(car, currentUser))
                .toList();
    }

    @Transactional
    public CarResponse updateCar(String id, String brand, String model, String plateNumber, Integer year, Double mileage, CurrentUser currentUser) {
        requireAdmin(currentUser);
        String validId = requireExistingLookupId(id, "Car");
        Car car = carRepository.findByIdWithDriver(validId)
                .orElseThrow(() -> new NotFoundException("Car " + validId + " not found"));

        if (car.getStatus() == CarStatus.RENTED) {
            throw new ConflictException("Cannot edit car while it is rented");
        }

        String targetBrand = car.getBrand();
        if (brand != null) {
            if (brand.isBlank() || brand.trim().length() > 100) throw new ValidationException("Brand must be non-blank up to 100 chars");
            targetBrand = brand.trim();
        }

        String targetModel = car.getModel();
        if (model != null) {
            if (model.isBlank() || model.trim().length() > 100) throw new ValidationException("Model must be non-blank up to 100 chars");
            targetModel = model.trim();
        }

        String targetPlate = car.getPlateNumber();
        if (plateNumber != null) {
            if (plateNumber.isBlank() || plateNumber.trim().length() > 32) throw new ValidationException("Plate number must be non-blank up to 32 chars");
            String newPlate = plateNumber.trim().toUpperCase(Locale.ROOT);
            if (!newPlate.equalsIgnoreCase(car.getPlateNumber())) {
                if (carRepository.existsByPlateNumberIgnoreCase(newPlate)) {
                    throw new ConflictException("Plate " + newPlate + " is already in use");
                }
                targetPlate = newPlate;
            }
        }

        int targetYear = car.getProductionYear();
        if (year != null) {
            int maxYear = Year.now().getValue() + 1;
            if (year < 1990 || year > maxYear) throw new ValidationException("Invalid production year");
            targetYear = year;
        }

        double targetMileage = car.getMileage();
        if (mileage != null) {
            if (!Double.isFinite(mileage) || mileage < 0 || mileage > MAX_MILEAGE) {
                throw new ValidationException("Mileage must be finite between 0 and " + MAX_MILEAGE);
            }
            targetMileage = mileage;
        }

        car.setBrand(targetBrand);
        car.setModel(targetModel);
        car.setPlateNumber(targetPlate);
        car.setProductionYear(targetYear);
        car.setMileage(targetMileage);

        return toCarResponse(carRepository.save(car), currentUser);
    }

    @Transactional
    public void deleteCar(String id, CurrentUser currentUser) {
        requireAdmin(currentUser);
        String validId = requireExistingLookupId(id, "Car");
        Car car = carRepository.findByIdWithDriver(validId)
                .orElseThrow(() -> new NotFoundException("Car " + validId + " not found"));
        if (car.getStatus() == CarStatus.RENTED) {
            throw new ConflictException("Cannot delete rented car " + validId);
        }
        if (rentalRepository.existsByCarId(validId)) {
            throw new ConflictException("Cannot delete car " + validId + " with rental history");
        }
        carRepository.delete(car);
    }

    @Transactional
    public DriverResponse createDriver(String id, String name, String email, Integer age, Integer experience, Boolean hasDeposit, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        if (name == null || name.isBlank() || name.trim().length() > 100) throw new ValidationException("Driver name must be non-blank up to 100 chars");
        if (email == null || email.trim().length() > 150 || !VALID_EMAIL.matcher(email.trim()).matches()) {
            throw new ValidationException("Valid email is required");
        }
        if (age == null || age < 18 || age > 120) throw new ValidationException("Driver age must be between 18 and 120");
        if (experience == null || experience < 0) throw new ValidationException("Experience cannot be negative");
        if (experience > (age - 16)) throw new ValidationException("Experience cannot exceed age minus 16");
        if (hasDeposit == null) throw new ValidationException("hasDeposit is required");

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String driverId = resolveOrGenerateId(id);

        if (driverRepository.existsById(driverId)) {
            throw new ConflictException("Driver with id " + driverId + " already exists");
        }
        if (driverRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Driver with email " + normalizedEmail + " already exists");
        }

        UserAccount owner = userRepository.findById(currentUser.id())
                .orElseThrow(() -> new NotFoundException("User " + currentUser.id() + " not found"));

        Driver driver = new Driver(driverId, name.trim(), normalizedEmail, age, experience, hasDeposit, owner);
        return toDriverResponse(driverRepository.save(driver));
    }

    @Transactional(readOnly = true)
    public DriverResponse getDriver(String id, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validId = requireExistingLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        requireDriverAccess(driver, currentUser);
        return toDriverResponse(driver);
    }

    @Transactional(readOnly = true)
    public List<DriverResponse> listDrivers(Integer minAge, Boolean hasCar, Boolean hasDeposit, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        int effectiveMinAge = (minAge != null) ? minAge : 0;
        List<Boolean> depositValues = (hasDeposit == null) ? List.of(true, false) : List.of(hasDeposit);
        boolean requireHasCar = Boolean.TRUE.equals(hasCar);
        boolean requireNoCar = Boolean.FALSE.equals(hasCar);

        return driverRepository.findFilteredWithDetails(
                        effectiveMinAge, depositValues, requireHasCar, requireNoCar,
                        currentUser.isAdmin(), currentUser.id()
                ).stream()
                .map(this::toDriverResponse)
                .toList();
    }

    @Transactional
    public DriverResponse updateDriver(String id, String name, String email, Integer age, Integer experience, Boolean hasDeposit, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validId = requireExistingLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        requireDriverAccess(driver, currentUser);

        boolean ageChanged = age != null && age != driver.getAge();
        boolean expChanged = experience != null && experience != driver.getExperience();
        boolean depChanged = hasDeposit != null && hasDeposit != driver.isHasDeposit();
        boolean hasActiveRental = carRepository.existsByDriverId(validId) || rentalRepository.existsByDriverIdAndActiveTrue(validId);
        if (hasActiveRental && (ageChanged || expChanged || depChanged)) {
            throw new ConflictException("Cannot change age, experience or deposit status while driver has an active rental");
        }

        String targetName = driver.getName();
        if (name != null) {
            if (name.isBlank() || name.trim().length() > 100) throw new ValidationException("Driver name must be non-blank up to 100 chars");
            targetName = name.trim();
        }

        String targetEmail = driver.getEmail();
        if (email != null) {
            if (email.trim().length() > 150 || !VALID_EMAIL.matcher(email.trim()).matches()) {
                throw new ValidationException("Valid email is required");
            }
            String newEmail = email.trim().toLowerCase(Locale.ROOT);
            if (!newEmail.equalsIgnoreCase(driver.getEmail())) {
                if (driverRepository.existsByEmailIgnoreCase(newEmail)) {
                    throw new ConflictException("Email " + newEmail + " already registered");
                }
                targetEmail = newEmail;
            }
        }

        int targetAge = age != null ? age : driver.getAge();
        int targetExp = experience != null ? experience : driver.getExperience();
        if (targetAge < 18 || targetAge > 120) throw new ValidationException("Age must be between 18 and 120");
        if (targetExp < 0 || targetExp > (targetAge - 16)) throw new ValidationException("Experience cannot exceed age minus 16");

        boolean targetDeposit = hasDeposit != null ? hasDeposit : driver.isHasDeposit();

        driver.setName(targetName);
        driver.setEmail(targetEmail);
        driver.setAge(targetAge);
        driver.setExperience(targetExp);
        driver.setHasDeposit(targetDeposit);

        return toDriverResponse(driverRepository.save(driver));
    }

    @Transactional
    public void deleteDriver(String id, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validId = requireExistingLookupId(id, "Driver");
        Driver driver = driverRepository.findByIdWithOwner(validId)
                .orElseThrow(() -> new NotFoundException("Driver " + validId + " not found"));
        requireDriverAccess(driver, currentUser);

        if (carRepository.existsByDriverId(validId) || rentalRepository.existsByDriverIdAndActiveTrue(validId)) {
            throw new ConflictException("Cannot delete driver with active car rental");
        }
        if (rentalRepository.existsByDriverId(validId)) {
            throw new ConflictException("Cannot delete driver " + validId + " with rental history");
        }
        driverRepository.delete(driver);
    }

    @Transactional
    public RentResponse rentCar(String carId, String driverId, CurrentUser currentUser) {
        Rental rental = createRentalInternal(null, carId, driverId, currentUser);
        return new RentResponse(
                rental.getId(),
                rental.getCar().getId(),
                rental.getDriver().getId(),
                rental.getCar().getType(),
                "Car " + rental.getCar().getId() + " successfully rented to " + rental.getDriver().getName()
        );
    }

    @Transactional
    public RentalResponse createRental(String rentalId, String carId, String driverId, CurrentUser currentUser) {
        return toRentalResponse(createRentalInternal(rentalId, carId, driverId, currentUser));
    }

    private Rental createRentalInternal(String rentalId, String carId, String driverId, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String trimmedCarId = requireExistingLookupId(carId, "Car");
        String trimmedDriverId = requireExistingLookupId(driverId, "Driver");
        String effRentalId = resolveOrGenerateId(rentalId);

        if (rentalRepository.existsById(effRentalId)) {
            throw new ConflictException("Rental with id " + effRentalId + " already exists");
        }

        Car car = carRepository.findByIdWithDriver(trimmedCarId)
                .orElseThrow(() -> new NotFoundException("Car " + trimmedCarId + " not found"));
        Driver driver = driverRepository.findByIdWithOwner(trimmedDriverId)
                .orElseThrow(() -> new NotFoundException("Driver " + trimmedDriverId + " not found"));

        requireDriverAccess(driver, currentUser);

        if (car.getStatus() == CarStatus.RENTED) {
            throw new ConflictException("Car " + trimmedCarId + " is already rented");
        }
        if (carRepository.existsByDriverId(trimmedDriverId) || rentalRepository.existsByDriverIdAndActiveTrue(trimmedDriverId)) {
            throw new ConflictException("Driver " + trimmedDriverId + " already has an active rental");
        }

        car.validateDriver(driver);

        car.setStatus(CarStatus.RENTED);
        car.setDriver(driver);
        driver.setRentalCount(driver.getRentalCount() + 1);

        Rental rental = new Rental(effRentalId, car, driver);

        carRepository.save(car);
        driverRepository.save(driver);
        return rentalRepository.save(rental);
    }

    @Transactional
    public ReturnResponse returnCar(String carId, Long hours, Double distance, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validCarId = requireExistingLookupId(carId, "Car");
        Car car = carRepository.findByIdWithDriver(validCarId)
                .orElseThrow(() -> new NotFoundException("Car " + validCarId + " not found"));
        if (car.getStatus() != CarStatus.RENTED) {
            throw new ConflictException("Car " + validCarId + " is not currently rented");
        }
        Rental rental = rentalRepository.findFirstByCarIdAndActiveTrue(validCarId)
                .orElseThrow(() -> new ConflictException("Active rental not found for car " + validCarId));
        requireDriverAccess(rental.getDriver(), currentUser);
        return completeRentalReturn(car, rental, hours, distance);
    }

    @Transactional
    public ReturnResponse returnRentalById(String rentalId, Long hours, Double distance, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validRentalId = requireExistingLookupId(rentalId, "Rental");
        Rental rental = rentalRepository.findByIdWithDetails(validRentalId)
                .orElseThrow(() -> new NotFoundException("Rental " + validRentalId + " not found"));
        requireDriverAccess(rental.getDriver(), currentUser);
        if (!rental.isActive()) {
            throw new ConflictException("Rental " + validRentalId + " is already completed");
        }
        Car car = rental.getCar();
        if (car.getStatus() != CarStatus.RENTED) {
            throw new ConflictException("Car " + car.getId() + " is not currently rented");
        }
        return completeRentalReturn(car, rental, hours, distance);
    }

    private ReturnResponse completeRentalReturn(Car car, Rental rental, Long hours, Double distance) {
        long effectiveHours = (hours != null) ? hours : 1L;
        double effectiveDistance = (distance != null) ? distance : 0.0;

        if (effectiveHours <= 0 || effectiveHours > MAX_HOURS) {
            throw new ValidationException("Hours must be between 1 and " + MAX_HOURS);
        }
        if (!Double.isFinite(effectiveDistance) || effectiveDistance < 0 || effectiveDistance > MAX_DISTANCE) {
            throw new ValidationException("Distance must be finite between 0 and " + MAX_DISTANCE);
        }

        double totalCost = car.calculateCost(effectiveHours, effectiveDistance);
        double updatedMileage = car.getMileage() + effectiveDistance;
        if (!Double.isFinite(updatedMileage) || updatedMileage > MAX_MILEAGE) {
            throw new ValidationException("Resulting mileage exceeds maximum limit");
        }

        Driver driver = car.getDriver();
        String driverId = driver != null ? driver.getId() : rental.getDriver().getId();

        car.setMileage(updatedMileage);
        car.setStatus(CarStatus.AVAILABLE);
        car.setDriver(null);
        carRepository.save(car);

        rental.setHours(effectiveHours);
        rental.setDistance(effectiveDistance);
        rental.setTotalCost(totalCost);
        rental.setActive(false);
        rental.setEndedAt(Instant.now());
        rentalRepository.save(rental);

        return new ReturnResponse(
                rental.getId(),
                car.getId(),
                driverId,
                totalCost,
                car.getMileage(),
                "Car " + car.getId() + " returned. Total cost: $" + totalCost
        );
    }

    @Transactional(readOnly = true)
    public List<RentalResponse> listRentals(Boolean active, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        List<Boolean> activeValues = (active == null) ? List.of(true, false) : List.of(active);
        return rentalRepository.findFilteredWithDetails(activeValues, currentUser.isAdmin(), currentUser.id()).stream()
                .map(this::toRentalResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public RentalResponse getRental(String id, CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        String validId = requireExistingLookupId(id, "Rental");
        Rental rental = rentalRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Rental " + validId + " not found"));
        requireDriverAccess(rental.getDriver(), currentUser);
        return toRentalResponse(rental);
    }

    private void requireAuthenticated(CurrentUser currentUser) {
        if (currentUser == null || currentUser.id() == null) {
            throw new ForbiddenException("Authentication required");
        }
    }

    private void requireAdmin(CurrentUser currentUser) {
        requireAuthenticated(currentUser);
        if (!currentUser.isAdmin()) {
            throw new ForbiddenException("Admin role required");
        }
    }

    private void requireDriverAccess(Driver driver, CurrentUser currentUser) {
        if (currentUser.isAdmin()) {
            return;
        }
        UserAccount owner = driver.getOwner();
        if (owner == null || !owner.getId().equals(currentUser.id())) {
            throw new ForbiddenException("Access denied to another user's resource");
        }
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

    private String requireExistingLookupId(String id, String entityName) {
        if (id == null || id.isBlank()) {
            throw new ValidationException(entityName + " id is required");
        }
        return id.trim();
    }

    private CarSummary toCarSummary(Car car) {
        return new CarSummary(car.getId(), car.getBrand(), car.getModel(), car.getPlateNumber(), car.getType(), car.getStatus());
    }

    private DriverSummary toDriverSummary(Driver driver) {
        return new DriverSummary(driver.getId(), driver.getName(), driver.getEmail(), driver.getAge(), driver.getExperience(), driver.isHasDeposit());
    }

    private CarResponse toCarResponse(Car car, CurrentUser currentUser) {
        Driver driver = car.getDriver();
        boolean canSeeDriver = driver != null && (currentUser.isAdmin()
                || (driver.getOwner() != null && driver.getOwner().getId().equals(currentUser.id())));
        return new CarResponse(
                car.getId(),
                car.getBrand(),
                car.getModel(),
                car.getPlateNumber(),
                car.getProductionYear(),
                car.getMileage(),
                car.getStatus(),
                car.getType(),
                car.getMinAge(),
                car.getMinExperience(),
                car.isDepositRequired(),
                car.getHourlyRate(),
                car.getFreeKmPerHour(),
                car.getExtraKmRate(),
                canSeeDriver ? driver.getId() : null,
                canSeeDriver ? toDriverSummary(driver) : null
        );
    }

    private DriverResponse toDriverResponse(Driver driver) {
        Car activeCar = driver.getActiveCar();
        List<RentalSummary> rentals = driver.getRentals().stream()
                .map(r -> new RentalSummary(
                        r.getId(),
                        r.getCar().getId(),
                        r.getCar().getBrand(),
                        r.getCar().getModel(),
                        r.isActive(),
                        r.getTotalCost(),
                        r.getStartedAt(),
                        r.getEndedAt()
                ))
                .toList();
        UserAccount owner = driver.getOwner();
        return new DriverResponse(
                driver.getId(),
                driver.getName(),
                driver.getEmail(),
                driver.getAge(),
                driver.getExperience(),
                driver.isHasDeposit(),
                driver.getRentalCount(),
                owner != null ? owner.getId() : null,
                owner != null ? owner.getUsername() : null,
                activeCar != null ? activeCar.getId() : null,
                activeCar != null ? toCarSummary(activeCar) : null,
                rentals
        );
    }

    private RentalResponse toRentalResponse(Rental rental) {
        return new RentalResponse(
                rental.getId(),
                rental.isActive(),
                rental.getHours(),
                rental.getDistance(),
                rental.getTotalCost(),
                rental.getStartedAt(),
                rental.getEndedAt(),
                toCarSummary(rental.getCar()),
                toDriverSummary(rental.getDriver())
        );
    }
}
