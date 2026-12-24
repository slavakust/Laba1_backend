package app.service;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.ValidationException;
import app.model.*;
import app.repository.CarRepository;
import app.repository.RentalRepository;
import app.security.CurrentUser;
import app.web.dto.CarResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class CarServiceTest {

    private static final CurrentUser ADMIN = new CurrentUser("usr-admin", "admin", Role.ADMIN);
    private static final CurrentUser ALICE = new CurrentUser("usr-alice", "alice", Role.USER);
    private static final CurrentUser BOB = new CurrentUser("usr-bob", "bob", Role.USER);

    private CarRepository carRepository;
    private RentalRepository rentalRepository;
    private CarService carService;

    @BeforeEach
    void setUp() {
        carRepository = Mockito.mock(CarRepository.class);
        rentalRepository = Mockito.mock(RentalRepository.class);
        carService = new CarService(carRepository, rentalRepository, new AccessGuard(), new DomainValidator(), new DtoMapper());
        when(carRepository.save(any(Car.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void testCreateCarSuccessAndGeneratedUuidForAdmin() {
        when(carRepository.existsById(anyString())).thenReturn(false);
        when(carRepository.existsByPlateNumberIgnoreCase("A111AA")).thenReturn(false);

        CarResponse car = carService.createCar("c-1", "Kia", "Rio", "a111aa", 2021, 1000.0, CarType.ECONOMY, ADMIN);
        assertEquals("c-1", car.id());
        assertEquals("A111AA", car.plateNumber());
        assertEquals(CarStatus.AVAILABLE, car.status());

        CarResponse generated = carService.createCar(null, "Kia", "Rio", "B222BB", 2021, 1000.0, CarType.ECONOMY, ADMIN);
        assertEquals(36, generated.id().length());
    }

    @Test
    void testNonAdminCannotManageCarsAndLeavesStateUnchanged() {
        Car existing = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(existing));

        assertThrows(ForbiddenException.class, () ->
                carService.createCar("c-2", "Kia", "Rio", "B222BB", 2021, 1000.0, CarType.ECONOMY, ALICE));
        assertThrows(ForbiddenException.class, () ->
                carService.updateCar("c-1", "BMW", null, null, null, null, ALICE));
        assertThrows(ForbiddenException.class, () ->
                carService.deleteCar("c-1", ALICE));

        assertEquals("Kia", existing.getBrand());
        verify(carRepository, never()).save(any());
        verify(carRepository, never()).delete(any());
    }

    @Test
    void testCreateRejectsUnsafeIdsAndNonFiniteNumbers() {
        assertThrows(ValidationException.class, () ->
                carService.createCar("car 123", "Kia", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY, ADMIN));
        assertThrows(ValidationException.class, () ->
                carService.createCar("car/123", "Kia", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY, ADMIN));
        assertThrows(ValidationException.class, () ->
                carService.createCar("c-1", "Kia", "Rio", "A111AA", 2021, Double.NaN, CarType.ECONOMY, ADMIN));
        verify(carRepository, never()).save(any());
    }

    @Test
    void testUpdateCarAtomicityAndValidation() {
        Car existing = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(existing));

        assertThrows(ValidationException.class, () ->
                carService.updateCar("c-1", "ChangedBrand", "ChangedModel", "A111AA", 1980, 1000.0, ADMIN));
        assertEquals("Kia", existing.getBrand());
        assertEquals(2021, existing.getProductionYear());

        when(carRepository.existsByPlateNumberIgnoreCase("B222BB")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                carService.updateCar("c-1", null, null, "B222BB", null, null, ADMIN));

        existing.setStatus(CarStatus.RENTED);
        assertThrows(ConflictException.class, () ->
                carService.updateCar("c-1", "NewBrand", null, null, null, null, ADMIN));

        verify(carRepository, never()).save(any());
    }

    @Test
    void testDeleteCarRulesAndEntityDelete() {
        Car available = new EconomyCar("c-free", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-free")).thenReturn(Optional.of(available));
        when(rentalRepository.existsByCarId("c-free")).thenReturn(false);

        carService.deleteCar("c-free", ADMIN);
        verify(carRepository).delete(available);

        Car withHistory = new EconomyCar("c-hist", "Kia", "Rio", "B222BB", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-hist")).thenReturn(Optional.of(withHistory));
        when(rentalRepository.existsByCarId("c-hist")).thenReturn(true);
        assertThrows(ConflictException.class, () -> carService.deleteCar("c-hist", ADMIN));

        Car rented = new EconomyCar("c-rent", "Kia", "Rio", "C333CC", 2021, 1000.0);
        rented.setStatus(CarStatus.RENTED);
        when(carRepository.findByIdWithDriver("c-rent")).thenReturn(Optional.of(rented));
        assertThrows(ConflictException.class, () -> carService.deleteCar("c-rent", ADMIN));
    }

    @Test
    void testGetCarHidesOtherUsersDriverPii() {
        UserAccount bobAccount = new UserAccount("usr-bob", "bob", "hash", Role.USER);
        Driver bobDriver = new Driver("d-bob", "Bob", "bob@test.com", 30, 5, true, bobAccount);
        Car rentedByBob = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        rentedByBob.setStatus(CarStatus.RENTED);
        rentedByBob.setDriver(bobDriver);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(rentedByBob));

        CarResponse aliceView = carService.getCar("c-1", ALICE);
        assertEquals(CarStatus.RENTED, aliceView.status());
        assertNull(aliceView.driverId());
        assertNull(aliceView.driver());

        CarResponse bobView = carService.getCar("c-1", BOB);
        assertEquals("d-bob", bobView.driverId());
        assertNotNull(bobView.driver());

        CarResponse adminView = carService.getCar("c-1", ADMIN);
        assertEquals("d-bob", adminView.driverId());
        assertNotNull(adminView.driver());
    }
}
