package app.service;

import app.model.Car;
import app.model.Driver;
import app.model.Rental;
import app.model.UserAccount;
import app.web.dto.*;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class DtoMapper {

    public CarSummary toCarSummary(Car car) {
        return new CarSummary(car.getId(), car.getBrand(), car.getModel(), car.getPlateNumber(), car.getType(), car.getStatus());
    }

    public DriverSummary toDriverSummary(Driver driver) {
        return new DriverSummary(driver.getId(), driver.getName(), driver.getEmail(), driver.getAge(), driver.getExperience(), driver.isHasDeposit());
    }

    public CarResponse toCarResponse(Car car, boolean showDriver) {
        Driver driver = car.getDriver();
        boolean visible = showDriver && driver != null;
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
                visible ? driver.getId() : null,
                visible ? toDriverSummary(driver) : null
        );
    }

    public DriverResponse toDriverResponse(Driver driver) {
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

    public RentalResponse toRentalResponse(Rental rental) {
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
