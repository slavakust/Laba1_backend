package app.service;

import app.exception.ConflictException;
import app.exception.NotFoundException;
import app.model.Car;
import app.model.CarStatus;
import app.model.Driver;
import app.model.Rental;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.security.CurrentUser;
import app.web.dto.RentResponse;
import app.web.dto.RentalResponse;
import app.web.dto.ReturnResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class RentalService {
    private final CarRepository carRepository;
    private final DriverRepository driverRepository;
    private final RentalRepository rentalRepository;
    private final AccessGuard accessGuard;
    private final DomainValidator validator;
    private final DtoMapper mapper;

    public RentalService(
            CarRepository carRepository,
            DriverRepository driverRepository,
            RentalRepository rentalRepository,
            AccessGuard accessGuard,
            DomainValidator validator,
            DtoMapper mapper
    ) {
        this.carRepository = carRepository;
        this.driverRepository = driverRepository;
        this.rentalRepository = rentalRepository;
        this.accessGuard = accessGuard;
        this.validator = validator;
        this.mapper = mapper;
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
        return mapper.toRentalResponse(createRentalInternal(rentalId, carId, driverId, currentUser));
    }

    private Rental createRentalInternal(String rentalId, String carId, String driverId, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String trimmedCarId = validator.requireLookupId(carId, "Car");
        String trimmedDriverId = validator.requireLookupId(driverId, "Driver");
        String effRentalId = validator.resolveOrGenerateId(rentalId);

        if (rentalRepository.existsById(effRentalId)) {
            throw new ConflictException("Rental with id " + effRentalId + " already exists");
        }

        Car car = carRepository.findByIdWithDriver(trimmedCarId)
                .orElseThrow(() -> new NotFoundException("Car " + trimmedCarId + " not found"));
        Driver driver = driverRepository.findByIdWithOwner(trimmedDriverId)
                .orElseThrow(() -> new NotFoundException("Driver " + trimmedDriverId + " not found"));

        accessGuard.requireDriverAccess(driver, currentUser);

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
    public RentalResponse swapCar(String rentalId, String newCarId, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validRentalId = validator.requireLookupId(rentalId, "Rental");
        String validNewCarId = validator.requireLookupId(newCarId, "Car");

        Rental rental = rentalRepository.findByIdWithDetails(validRentalId)
                .orElseThrow(() -> new NotFoundException("Rental " + validRentalId + " not found"));
        accessGuard.requireDriverAccess(rental.getDriver(), currentUser);

        if (!rental.isActive()) {
            throw new ConflictException("Rental " + validRentalId + " is already completed");
        }
        Car oldCar = rental.getCar();
        if (oldCar.getStatus() != CarStatus.RENTED) {
            throw new ConflictException("Car " + oldCar.getId() + " is not currently rented");
        }
        if (oldCar.getId().equals(validNewCarId)) {
            throw new ConflictException("Rental already uses car " + validNewCarId);
        }

        Driver driver = rental.getDriver();
        oldCar.setStatus(CarStatus.AVAILABLE);
        oldCar.setDriver(null);
        carRepository.saveAndFlush(oldCar);

        Car newCar = carRepository.findByIdWithDriver(validNewCarId)
                .orElseThrow(() -> new NotFoundException("Car " + validNewCarId + " not found"));
        if (newCar.getStatus() == CarStatus.RENTED) {
            throw new ConflictException("Car " + validNewCarId + " is already rented");
        }
        newCar.validateDriver(driver);

        newCar.setStatus(CarStatus.RENTED);
        newCar.setDriver(driver);
        carRepository.save(newCar);

        rental.setCar(newCar);
        return mapper.toRentalResponse(rentalRepository.save(rental));
    }

    @Transactional
    public ReturnResponse returnCar(String carId, Long hours, Double distance, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validCarId = validator.requireLookupId(carId, "Car");
        Car car = carRepository.findByIdWithDriver(validCarId)
                .orElseThrow(() -> new NotFoundException("Car " + validCarId + " not found"));
        if (car.getStatus() != CarStatus.RENTED) {
            throw new ConflictException("Car " + validCarId + " is not currently rented");
        }
        Rental rental = rentalRepository.findFirstByCarIdAndActiveTrue(validCarId)
                .orElseThrow(() -> new ConflictException("Active rental not found for car " + validCarId));
        accessGuard.requireDriverAccess(rental.getDriver(), currentUser);
        return completeRentalReturn(car, rental, hours, distance);
    }

    @Transactional
    public ReturnResponse returnRentalById(String rentalId, Long hours, Double distance, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validRentalId = validator.requireLookupId(rentalId, "Rental");
        Rental rental = rentalRepository.findByIdWithDetails(validRentalId)
                .orElseThrow(() -> new NotFoundException("Rental " + validRentalId + " not found"));
        accessGuard.requireDriverAccess(rental.getDriver(), currentUser);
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
        double updatedMileage = car.getMileage() + effectiveDistance;
        validator.validateReturnMetrics(effectiveHours, effectiveDistance, updatedMileage);

        double totalCost = car.calculateCost(effectiveHours, effectiveDistance);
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
        accessGuard.requireAuthenticated(currentUser);
        List<Boolean> activeValues = (active == null) ? List.of(true, false) : List.of(active);
        return rentalRepository.findFilteredWithDetails(activeValues, currentUser.isAdmin(), currentUser.id()).stream()
                .map(mapper::toRentalResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public RentalResponse getRental(String id, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validId = validator.requireLookupId(id, "Rental");
        Rental rental = rentalRepository.findByIdWithDetails(validId)
                .orElseThrow(() -> new NotFoundException("Rental " + validId + " not found"));
        accessGuard.requireDriverAccess(rental.getDriver(), currentUser);
        return mapper.toRentalResponse(rental);
    }
}
