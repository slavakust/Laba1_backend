package app.service;

import app.exception.ConflictException;
import app.exception.NotFoundException;
import app.model.*;
import app.repository.CarRepository;
import app.repository.RentalRepository;
import app.security.CurrentUser;
import app.web.dto.CarResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CarService {
    private final CarRepository carRepository;
    private final RentalRepository rentalRepository;
    private final AccessGuard accessGuard;
    private final DomainValidator validator;
    private final DtoMapper mapper;

    public CarService(
            CarRepository carRepository,
            RentalRepository rentalRepository,
            AccessGuard accessGuard,
            DomainValidator validator,
            DtoMapper mapper
    ) {
        this.carRepository = carRepository;
        this.rentalRepository = rentalRepository;
        this.accessGuard = accessGuard;
        this.validator = validator;
        this.mapper = mapper;
    }

    @Transactional
    public CarResponse createCar(String id, String brand, String model, String plateNumber, Integer year, Double mileage, CarType type, CurrentUser currentUser) {
        accessGuard.requireAdmin(currentUser);
        validator.validateNewCar(brand, model, plateNumber, year, mileage, type);

        String plate = validator.normalizePlate(plateNumber);
        String carId = validator.resolveOrGenerateId(id);

        if (carRepository.existsById(carId)) {
            throw new ConflictException("Car with id " + carId + " already exists");
        }
        if (carRepository.existsByPlateNumberIgnoreCase(plate)) {
            throw new ConflictException("Car with plate " + plate + " already exists");
        }

        Car car = (type == CarType.PREMIUM)
                ? new PremiumCar(carId, brand.trim(), model.trim(), plate, year, mileage)
                : new EconomyCar(carId, brand.trim(), model.trim(), plate, year, mileage);

        return mapper.toCarResponse(carRepository.save(car), true);
    }

    @Transactional(readOnly = true)
    public CarResponse getCar(String id, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        String validId = validator.requireLookupId(id, "Car");
        Car car = carRepository.findByIdWithDriver(validId)
                .orElseThrow(() -> new NotFoundException("Car " + validId + " not found"));
        return mapper.toCarResponse(car, accessGuard.canViewDriver(car.getDriver(), currentUser));
    }

    @Transactional(readOnly = true)
    public List<CarResponse> listCars(CarType type, CarStatus status, Integer minYear, String modelQuery, CurrentUser currentUser) {
        accessGuard.requireAuthenticated(currentUser);
        List<Class<? extends Car>> carClasses = switch (type) {
            case ECONOMY -> List.of(EconomyCar.class);
            case PREMIUM -> List.of(PremiumCar.class);
            case null -> List.of(EconomyCar.class, PremiumCar.class);
        };
        List<CarStatus> statuses = (status == null)
                ? List.of(CarStatus.AVAILABLE, CarStatus.RENTED)
                : List.of(status);
        int effectiveMinYear = (minYear != null) ? minYear : Integer.MIN_VALUE;
        String pattern = validator.toLikePattern(modelQuery);

        return carRepository.findFilteredWithDriver(carClasses, statuses, effectiveMinYear, pattern).stream()
                .map(car -> mapper.toCarResponse(car, accessGuard.canViewDriver(car.getDriver(), currentUser)))
                .toList();
    }

    @Transactional
    public CarResponse updateCar(String id, String brand, String model, String plateNumber, Integer year, Double mileage, CurrentUser currentUser) {
        accessGuard.requireAdmin(currentUser);
        String validId = validator.requireLookupId(id, "Car");
        Car car = carRepository.findByIdWithDriver(validId)
                .orElseThrow(() -> new NotFoundException("Car " + validId + " not found"));

        if (car.getStatus() == CarStatus.RENTED) {
            throw new ConflictException("Cannot edit car while it is rented");
        }

        String targetBrand = car.getBrand();
        if (brand != null) {
            validator.validateCarText(brand, "Brand", 100);
            targetBrand = brand.trim();
        }

        String targetModel = car.getModel();
        if (model != null) {
            validator.validateCarText(model, "Model", 100);
            targetModel = model.trim();
        }

        String targetPlate = car.getPlateNumber();
        if (plateNumber != null) {
            validator.validateCarText(plateNumber, "Plate number", 32);
            String newPlate = validator.normalizePlate(plateNumber);
            if (!newPlate.equalsIgnoreCase(car.getPlateNumber())) {
                if (carRepository.existsByPlateNumberIgnoreCase(newPlate)) {
                    throw new ConflictException("Plate " + newPlate + " is already in use");
                }
                targetPlate = newPlate;
            }
        }

        int targetYear = car.getProductionYear();
        if (year != null) {
            validator.validateProductionYear(year);
            targetYear = year;
        }

        double targetMileage = car.getMileage();
        if (mileage != null) {
            validator.validateMileage(mileage);
            targetMileage = mileage;
        }

        car.setBrand(targetBrand);
        car.setModel(targetModel);
        car.setPlateNumber(targetPlate);
        car.setProductionYear(targetYear);
        car.setMileage(targetMileage);

        return mapper.toCarResponse(carRepository.save(car), true);
    }

    @Transactional
    public void deleteCar(String id, CurrentUser currentUser) {
        accessGuard.requireAdmin(currentUser);
        String validId = validator.requireLookupId(id, "Car");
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
}
