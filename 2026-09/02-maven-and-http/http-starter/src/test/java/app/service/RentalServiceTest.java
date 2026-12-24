package app.service;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.*;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.security.CurrentUser;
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

    private static final CurrentUser ALICE = new CurrentUser("usr-alice", "alice", Role.USER);
    private static final CurrentUser BOB = new CurrentUser("usr-bob", "bob", Role.USER);

    private CarRepository carRepository;
    private DriverRepository driverRepository;
    private RentalRepository rentalRepository;
    private RentalService service;

    private UserAccount aliceAccount;
    private UserAccount bobAccount;

    @BeforeEach
    void setUp() {
        carRepository = Mockito.mock(CarRepository.class);
        driverRepository = Mockito.mock(DriverRepository.class);
        rentalRepository = Mockito.mock(RentalRepository.class);
        service = new RentalService(
                carRepository, driverRepository, rentalRepository,
                new AccessGuard(), new DomainValidator(), new DtoMapper()
        );
        aliceAccount = new UserAccount("usr-alice", "alice", "hash", Role.USER);
        bobAccount = new UserAccount("usr-bob", "bob", "hash", Role.USER);

        when(carRepository.save(any(Car.class))).thenAnswer(inv -> inv.getArgument(0));
        when(carRepository.saveAndFlush(any(Car.class))).thenAnswer(inv -> inv.getArgument(0));
        when(driverRepository.save(any(Driver.class))).thenAnswer(inv -> inv.getArgument(0));
        when(rentalRepository.save(any(Rental.class))).thenAnswer(inv -> inv.getArgument(0));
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
    void testSwapCarSuccessAndRejectsSameOrForbiddenOrCompleted() {
        Driver aliceDriver = new Driver("d-alice", "Alice", "alice@test.com", 25, 3, false, aliceAccount);
        Car oldCar = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        oldCar.setStatus(CarStatus.RENTED);
        oldCar.setDriver(aliceDriver);
        Car newCar = new EconomyCar("c-2", "Skoda", "Octavia", "B222BB", 2022, 500.0);
        Rental rental = new Rental("r-1", oldCar, aliceDriver);

        when(rentalRepository.findByIdWithDetails("r-1")).thenReturn(Optional.of(rental));
        when(carRepository.findByIdWithDriver("c-2")).thenReturn(Optional.of(newCar));

        assertThrows(ForbiddenException.class, () -> service.swapCar("r-1", "c-2", BOB));
        assertThrows(ConflictException.class, () -> service.swapCar("r-1", "c-1", ALICE));

        RentalResponse swapped = service.swapCar("r-1", "c-2", ALICE);
        assertEquals("c-2", swapped.car().id());
        assertEquals(CarStatus.AVAILABLE, oldCar.getStatus());
        assertNull(oldCar.getDriver());
        assertEquals(CarStatus.RENTED, newCar.getStatus());
        assertEquals(aliceDriver, newCar.getDriver());

        rental.setActive(false);
        assertThrows(ConflictException.class, () -> service.swapCar("r-1", "c-1", ALICE));
    }

    @Test
    void testListRentalsFiltersByOwnerInSql() {
        Driver aliceDriver = new Driver("d-alice", "Alice", "alice@test.com", 25, 3, true, aliceAccount);
        Car eco = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(rentalRepository.findFilteredWithDetails(List.of(true), false, "usr-alice"))
                .thenReturn(List.of(new Rental("r-1", eco, aliceDriver)));

        List<RentalResponse> rentals = service.listRentals(true, ALICE);
        assertEquals(1, rentals.size());
        verify(rentalRepository).findFilteredWithDetails(List.of(true), false, "usr-alice");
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
