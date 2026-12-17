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
import app.web.dto.CarResponse;
import app.web.dto.DriverResponse;
import app.web.dto.RentalResponse;
import app.web.dto.RentResponse;
import app.web.dto.ReturnResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class RentalServiceTest {

    private static final CurrentUser ADMIN = new CurrentUser("usr-admin", "admin", Role.ADMIN);
    private static final CurrentUser ALICE = new CurrentUser("usr-alice", "alice", Role.USER);
    private static final CurrentUser BOB = new CurrentUser("usr-bob", "bob", Role.USER);

    private CarRepository carRepository;
    private DriverRepository driverRepository;
    private RentalRepository rentalRepository;
    private UserRepository userRepository;
    private RentalService service;

    private UserAccount aliceAccount;
    private UserAccount bobAccount;

    @BeforeEach
    void setUp() {
        carRepository = Mockito.mock(CarRepository.class);
        driverRepository = Mockito.mock(DriverRepository.class);
        rentalRepository = Mockito.mock(RentalRepository.class);
        userRepository = Mockito.mock(UserRepository.class);
        service = new RentalService(carRepository, driverRepository, rentalRepository, userRepository);

        aliceAccount = new UserAccount("usr-alice", "alice", "hash", Role.USER);
        bobAccount = new UserAccount("usr-bob", "bob", "hash", Role.USER);

        when(carRepository.save(any(Car.class))).thenAnswer(inv -> inv.getArgument(0));
        when(driverRepository.save(any(Driver.class))).thenAnswer(inv -> inv.getArgument(0));
        when(rentalRepository.save(any(Rental.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById("usr-alice")).thenReturn(Optional.of(aliceAccount));
        when(userRepository.findById("usr-bob")).thenReturn(Optional.of(bobAccount));
    }

    @Test
    void testCreateCarSuccessAndGeneratedUuidForAdmin() {
        when(carRepository.existsById(anyString())).thenReturn(false);
        when(carRepository.existsByPlateNumberIgnoreCase("A111AA")).thenReturn(false);

        CarResponse car = service.createCar("c-1", "Kia", "Rio", "a111aa", 2021, 1000.0, CarType.ECONOMY, ADMIN);
        assertEquals("c-1", car.id());
        assertEquals("A111AA", car.plateNumber());
        assertEquals(CarStatus.AVAILABLE, car.status());

        CarResponse generated = service.createCar(null, "Kia", "Rio", "B222BB", 2021, 1000.0, CarType.ECONOMY, ADMIN);
        assertEquals(36, generated.id().length());
    }

    @Test
    void testNonAdminCannotManageCarsAndLeavesStateUnchanged() {
        Car existing = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(existing));

        assertThrows(ForbiddenException.class, () ->
                service.createCar("c-2", "Kia", "Rio", "B222BB", 2021, 1000.0, CarType.ECONOMY, ALICE));
        assertThrows(ForbiddenException.class, () ->
                service.updateCar("c-1", "BMW", null, null, null, null, ALICE));
        assertThrows(ForbiddenException.class, () ->
                service.deleteCar("c-1", ALICE));

        assertEquals("Kia", existing.getBrand());
        verify(carRepository, never()).save(any());
        verify(carRepository, never()).delete(any());
    }

    @Test
    void testCreateRejectsUnsafeIdsAndNonFiniteNumbers() {
        assertThrows(ValidationException.class, () ->
                service.createCar("car 123", "Kia", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY, ADMIN));
        assertThrows(ValidationException.class, () ->
                service.createCar("car/123", "Kia", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY, ADMIN));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 2021, Double.NaN, CarType.ECONOMY, ADMIN));
        assertThrows(ValidationException.class, () ->
                service.createDriver("drv 123", "Bob", "bob@test.com", 25, 2, true, BOB));
        assertThrows(ValidationException.class, () ->
                service.createRental("rent 123", "c-1", "d-1", ALICE));

        verify(carRepository, never()).save(any());
        verify(driverRepository, never()).save(any());
        verify(rentalRepository, never()).save(any());
    }

    @Test
    void testUpdateCarAtomicityAndValidation() {
        Car existing = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(existing));

        assertThrows(ValidationException.class, () ->
                service.updateCar("c-1", "ChangedBrand", "ChangedModel", "A111AA", 1980, 1000.0, ADMIN));
        assertEquals("Kia", existing.getBrand());
        assertEquals(2021, existing.getProductionYear());

        when(carRepository.existsByPlateNumberIgnoreCase("B222BB")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                service.updateCar("c-1", null, null, "B222BB", null, null, ADMIN));

        existing.setStatus(CarStatus.RENTED);
        assertThrows(ConflictException.class, () ->
                service.updateCar("c-1", "NewBrand", null, null, null, null, ADMIN));

        verify(carRepository, never()).save(any());
    }

    @Test
    void testDeleteCarRulesAndEntityDelete() {
        Car available = new EconomyCar("c-free", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-free")).thenReturn(Optional.of(available));
        when(rentalRepository.existsByCarId("c-free")).thenReturn(false);

        service.deleteCar("c-free", ADMIN);
        verify(carRepository).delete(available);

        Car withHistory = new EconomyCar("c-hist", "Kia", "Rio", "B222BB", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-hist")).thenReturn(Optional.of(withHistory));
        when(rentalRepository.existsByCarId("c-hist")).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.deleteCar("c-hist", ADMIN));

        Car rented = new EconomyCar("c-rent", "Kia", "Rio", "C333CC", 2021, 1000.0);
        rented.setStatus(CarStatus.RENTED);
        when(carRepository.findByIdWithDriver("c-rent")).thenReturn(Optional.of(rented));
        assertThrows(ConflictException.class, () -> service.deleteCar("c-rent", ADMIN));
    }

    @Test
    void testListCarsHidesOtherUsersDriverPii() {
        Driver bobDriver = new Driver("d-bob", "Bob", "bob@test.com", 30, 5, true, bobAccount);
        Car rentedByBob = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        rentedByBob.setStatus(CarStatus.RENTED);
        rentedByBob.setDriver(bobDriver);

        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(rentedByBob));

        CarResponse aliceView = service.getCar("c-1", ALICE);
        assertEquals(CarStatus.RENTED, aliceView.status());
        assertNull(aliceView.driverId());
        assertNull(aliceView.driver());

        CarResponse bobView = service.getCar("c-1", BOB);
        assertEquals("d-bob", bobView.driverId());
        assertNotNull(bobView.driver());

        CarResponse adminView = service.getCar("c-1", ADMIN);
        assertEquals("d-bob", adminView.driverId());
        assertNotNull(adminView.driver());
    }

    @Test
    void testListMethodsDelegateOwnerFilteringToSqlRepositories() {
        Driver aliceDriver = new Driver("d-alice", "Alice", "alice@test.com", 25, 3, true, aliceAccount);
        when(driverRepository.findFilteredWithDetails(25, List.of(true), true, false, false, "usr-alice"))
                .thenReturn(List.of(aliceDriver));

        List<DriverResponse> drivers = service.listDrivers(25, true, true, ALICE);
        assertEquals(1, drivers.size());
        verify(driverRepository).findFilteredWithDetails(25, List.of(true), true, false, false, "usr-alice");

        when(driverRepository.findFilteredWithDetails(0, List.of(true, false), false, false, true, "usr-admin"))
                .thenReturn(List.of(aliceDriver));
        service.listDrivers(null, null, null, ADMIN);
        verify(driverRepository).findFilteredWithDetails(0, List.of(true, false), false, false, true, "usr-admin");

        Car eco = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(rentalRepository.findFilteredWithDetails(List.of(true), false, "usr-alice"))
                .thenReturn(List.of(new Rental("r-1", eco, aliceDriver)));
        List<RentalResponse> rentals = service.listRentals(true, ALICE);
        assertEquals(1, rentals.size());
        verify(rentalRepository).findFilteredWithDetails(List.of(true), false, "usr-alice");
    }

    @Test
    void testDriverOwnershipEnforcement() {
        Driver bobDriver = new Driver("d-bob", "Bob", "bob@test.com", 30, 7, true, bobAccount);
        when(driverRepository.findByIdWithDetails("d-bob")).thenReturn(Optional.of(bobDriver));
        when(driverRepository.findByIdWithOwner("d-bob")).thenReturn(Optional.of(bobDriver));

        assertThrows(ForbiddenException.class, () -> service.getDriver("d-bob", ALICE));
        assertThrows(ForbiddenException.class, () ->
                service.updateDriver("d-bob", "Hacked", null, null, null, null, ALICE));
        assertThrows(ForbiddenException.class, () -> service.deleteDriver("d-bob", ALICE));

        assertEquals("Bob", bobDriver.getName());
        verify(driverRepository, never()).save(any());
        verify(driverRepository, never()).delete(any());

        DriverResponse adminView = service.getDriver("d-bob", ADMIN);
        assertEquals("d-bob", adminView.id());
        assertEquals("bob", adminView.ownerUsername());
    }

    @Test
    void testCreateDriverSuccessAndValidationFailures() {
        when(driverRepository.existsById("d-1")).thenReturn(false);
        when(driverRepository.existsByEmailIgnoreCase("bob@test.com")).thenReturn(false);

        DriverResponse driver = service.createDriver("d-1", "Bob", "BOB@test.com", 19, 3, true, BOB);
        assertEquals("d-1", driver.id());
        assertEquals("bob@test.com", driver.email());
        assertEquals("usr-bob", driver.ownerId());

        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "", "bob@test.com", 25, 2, true, BOB));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "a@b", 25, 2, true, BOB));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 17, 0, true, BOB));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 19, 5, true, BOB));
    }

    @Test
    void testRentAndReturnOwnershipAndDomainRules() {
        Car car = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        Driver aliceDriver = new Driver("d-alice", "Alice", "alice@test.com", 20, 1, false, aliceAccount);
        Driver bobDriver = new Driver("d-bob", "Bob", "bob@test.com", 30, 5, true, bobAccount);

        when(rentalRepository.existsById(anyString())).thenReturn(false);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(car));
        when(driverRepository.findByIdWithOwner("d-alice")).thenReturn(Optional.of(aliceDriver));
        when(driverRepository.findByIdWithOwner("d-bob")).thenReturn(Optional.of(bobDriver));
        when(carRepository.existsByDriverId(anyString())).thenReturn(false);
        when(rentalRepository.existsByDriverIdAndActiveTrue(anyString())).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> service.rentCar("c-1", "d-bob", ALICE));
        assertEquals(CarStatus.AVAILABLE, car.getStatus());
        verify(rentalRepository, never()).save(any());

        RentResponse rentResp = service.rentCar("c-1", "d-alice", ALICE);
        assertEquals("c-1", rentResp.carId());
        assertEquals(CarStatus.RENTED, car.getStatus());
        assertEquals(1, aliceDriver.getRentalCount());

        Rental rental = new Rental(rentResp.rentalId(), car, aliceDriver);
        when(rentalRepository.findFirstByCarIdAndActiveTrue("c-1")).thenReturn(Optional.of(rental));
        when(rentalRepository.findByIdWithDetails(rentResp.rentalId())).thenReturn(Optional.of(rental));

        assertThrows(ForbiddenException.class, () -> service.returnCar("c-1", 2L, 50.0, BOB));
        assertThrows(ForbiddenException.class, () -> service.returnRentalById(rentResp.rentalId(), 2L, 50.0, BOB));
        assertThrows(ForbiddenException.class, () -> service.getRental(rentResp.rentalId(), BOB));
        assertEquals(CarStatus.RENTED, car.getStatus());
        assertTrue(rental.isActive());

        ReturnResponse ret = service.returnCar("c-1", 2L, 50.0, ALICE);
        assertEquals(80.0, ret.totalCost());
        assertEquals(1050.0, ret.mileage());
        assertEquals(CarStatus.AVAILABLE, car.getStatus());
        assertFalse(rental.isActive());
    }

    @Test
    void testReturnValidationAndNotFound() {
        Driver driver = new Driver("d-1", "Alice", "alice@test.com", 20, 1, false, aliceAccount);
        Car rented = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        rented.setStatus(CarStatus.RENTED);
        rented.setDriver(driver);
        Rental rental = new Rental("r-1", rented, driver);

        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(rented));
        when(rentalRepository.findFirstByCarIdAndActiveTrue("c-1")).thenReturn(Optional.of(rental));

        assertThrows(ValidationException.class, () -> service.returnCar("c-1", 0L, 10.0, ALICE));
        assertThrows(ValidationException.class, () -> service.returnCar("c-1", 1L, -5.0, ALICE));
        assertThrows(ValidationException.class, () -> service.returnCar("c-1", 1L, Double.NaN, ALICE));

        when(rentalRepository.findByIdWithDetails("r-missing")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.returnRentalById("r-missing", 1L, 10.0, ALICE));
    }
}
