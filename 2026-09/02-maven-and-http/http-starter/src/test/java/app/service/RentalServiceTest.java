package app.service;

import app.exception.ConflictException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.*;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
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

    private CarRepository carRepository;
    private DriverRepository driverRepository;
    private RentalRepository rentalRepository;
    private RentalService service;

    @BeforeEach
    void setUp() {
        carRepository = Mockito.mock(CarRepository.class);
        driverRepository = Mockito.mock(DriverRepository.class);
        rentalRepository = Mockito.mock(RentalRepository.class);
        service = new RentalService(carRepository, driverRepository, rentalRepository);

        when(carRepository.save(any(Car.class))).thenAnswer(inv -> inv.getArgument(0));
        when(driverRepository.save(any(Driver.class))).thenAnswer(inv -> inv.getArgument(0));
        when(rentalRepository.save(any(Rental.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void testCreateCarSuccessAndGeneratedUuid() {
        when(carRepository.existsById(anyString())).thenReturn(false);
        when(carRepository.existsByPlateNumberIgnoreCase("A111AA")).thenReturn(false);

        CarResponse car = service.createCar("c-1", "Kia", "Rio", "a111aa", 2021, 1000.0, CarType.ECONOMY);
        assertEquals("c-1", car.id());
        assertEquals("A111AA", car.plateNumber());
        assertEquals(CarStatus.AVAILABLE, car.status());

        CarResponse generated = service.createCar(null, "Kia", "Rio", "B222BB", 2021, 1000.0, CarType.ECONOMY);
        assertEquals(36, generated.id().length());
    }

    @Test
    void testCreateRejectsUnsafeIdsAndNonFiniteNumbers() {
        assertThrows(ValidationException.class, () ->
                service.createCar("car 123", "Kia", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("car/123", "Kia", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 2021, Double.NaN, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 2021, Double.POSITIVE_INFINITY, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createDriver("drv 123", "Bob", "bob@test.com", 25, 2, true));
        assertThrows(ValidationException.class, () ->
                service.createRental("rent 123", "c-1", "d-1"));

        verify(carRepository, never()).save(any());
        verify(driverRepository, never()).save(any());
        verify(rentalRepository, never()).save(any());
    }

    @Test
    void testCreateCarDuplicatePlateAndIdThrowConflict() {
        when(carRepository.existsById("c-2")).thenReturn(false);
        when(carRepository.existsByPlateNumberIgnoreCase("A111AA")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                service.createCar("c-2", "Hyundai", "Solaris", "a111aa", 2022, 500.0, CarType.ECONOMY));

        when(carRepository.existsById("c-1")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                service.createCar("c-1", "Hyundai", "Solaris", "B222BB", 2022, 500.0, CarType.ECONOMY));
    }

    @Test
    void testCreateCarInvalidInputsThrowValidation() {
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "", "Rio", "A111AA", 2021, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", " ", "A111AA", 2021, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "", 2021, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 1980, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 2099, 1000.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 2021, -1.0, CarType.ECONOMY));
        assertThrows(ValidationException.class, () ->
                service.createCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0, null));
    }

    @Test
    void testUpdateCarAtomicityAndValidation() {
        Car existing = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(existing));

        assertThrows(ValidationException.class, () ->
                service.updateCar("c-1", "ChangedBrand", "ChangedModel", "A111AA", 1980, 1000.0));
        assertEquals("Kia", existing.getBrand());
        assertEquals(2021, existing.getProductionYear());

        when(carRepository.existsByPlateNumberIgnoreCase("B222BB")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                service.updateCar("c-1", null, null, "B222BB", null, null));

        existing.setStatus(CarStatus.RENTED);
        assertThrows(ConflictException.class, () ->
                service.updateCar("c-1", "NewBrand", null, null, null, null));

        verify(carRepository, never()).save(any());
    }

    @Test
    void testDeleteCarRulesAndEntityDelete() {
        Car available = new EconomyCar("c-free", "Kia", "Rio", "A111AA", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-free")).thenReturn(Optional.of(available));
        when(rentalRepository.existsByCarId("c-free")).thenReturn(false);

        service.deleteCar("c-free");
        verify(carRepository).delete(available);

        Car withHistory = new EconomyCar("c-hist", "Kia", "Rio", "B222BB", 2021, 1000.0);
        when(carRepository.findByIdWithDriver("c-hist")).thenReturn(Optional.of(withHistory));
        when(rentalRepository.existsByCarId("c-hist")).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.deleteCar("c-hist"));

        Car rented = new EconomyCar("c-rent", "Kia", "Rio", "C333CC", 2021, 1000.0);
        rented.setStatus(CarStatus.RENTED);
        when(carRepository.findByIdWithDriver("c-rent")).thenReturn(Optional.of(rented));
        assertThrows(ConflictException.class, () -> service.deleteCar("c-rent"));

        when(carRepository.findByIdWithDriver("c-missing")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.deleteCar("c-missing"));
    }

    @Test
    void testListMethodsDelegateFiltersToSqlRepositories() {
        when(carRepository.findFilteredWithDriver(List.of(PremiumCar.class), List.of(CarStatus.AVAILABLE), 2022, "%panamera%"))
                .thenReturn(List.of(new PremiumCar("c-2", "Porsche", "Panamera", "P777PP", 2024, 2000.0)));

        List<CarResponse> cars = service.listCars(CarType.PREMIUM, CarStatus.AVAILABLE, 2022, " Panamera ");
        assertEquals(1, cars.size());
        verify(carRepository).findFilteredWithDriver(List.of(PremiumCar.class), List.of(CarStatus.AVAILABLE), 2022, "%panamera%");

        when(driverRepository.findFilteredWithDetails(25, List.of(true), true, false))
                .thenReturn(List.of(new Driver("d-1", "Bob", "bob@test.com", 30, 5, true)));
        List<DriverResponse> drivers = service.listDrivers(25, true, true);
        assertEquals(1, drivers.size());
        verify(driverRepository).findFilteredWithDetails(25, List.of(true), true, false);

        Car eco = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        Driver bob = new Driver("d-1", "Bob", "bob@test.com", 30, 5, true);
        when(rentalRepository.findFilteredWithDetails(List.of(true)))
                .thenReturn(List.of(new Rental("r-1", eco, bob)));
        List<RentalResponse> rentals = service.listRentals(true);
        assertEquals(1, rentals.size());
        verify(rentalRepository).findFilteredWithDetails(List.of(true));
    }

    @Test
    void testCreateDriverSuccessAndValidationFailures() {
        when(driverRepository.existsById("d-1")).thenReturn(false);
        when(driverRepository.existsByEmailIgnoreCase("bob@test.com")).thenReturn(false);

        DriverResponse driver = service.createDriver("d-1", "Bob", "BOB@test.com", 19, 3, true);
        assertEquals("d-1", driver.id());
        assertEquals("bob@test.com", driver.email());

        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "", "bob@test.com", 25, 2, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "not-an-email", 25, 2, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "a@b", 25, 2, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 17, 0, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 121, 0, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 25, -1, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 19, 5, true));
        assertThrows(ValidationException.class, () ->
                service.createDriver("d-1", "Bob", "bob@test.com", 25, 2, null));
    }

    @Test
    void testUpdateDriverAtomicityAndActiveRentalRestrictions() {
        Driver driver = new Driver("d-1", "Bob", "bob@test.com", 30, 7, true);
        when(driverRepository.findByIdWithDetails("d-1")).thenReturn(Optional.of(driver));
        when(carRepository.existsByDriverId("d-1")).thenReturn(false);
        when(rentalRepository.existsByDriverIdAndActiveTrue("d-1")).thenReturn(false);

        assertThrows(ValidationException.class, () ->
                service.updateDriver("d-1", "Changed", "changed@test.com", 19, 10, false));
        assertEquals("Bob", driver.getName());
        assertEquals(30, driver.getAge());

        when(carRepository.existsByDriverId("d-1")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                service.updateDriver("d-1", null, null, 20, null, null));
        assertThrows(ConflictException.class, () ->
                service.updateDriver("d-1", null, null, null, 1, null));
        assertThrows(ConflictException.class, () ->
                service.updateDriver("d-1", null, null, null, null, false));

        DriverResponse renamed = service.updateDriver("d-1", "Robert", null, 30, 7, true);
        assertEquals("Robert", renamed.name());
    }

    @Test
    void testDeleteDriverRulesAndEntityDelete() {
        Driver free = new Driver("d-free", "Alice", "alice@test.com", 20, 1, false);
        when(driverRepository.findById("d-free")).thenReturn(Optional.of(free));
        when(carRepository.existsByDriverId("d-free")).thenReturn(false);
        when(rentalRepository.existsByDriverIdAndActiveTrue("d-free")).thenReturn(false);
        when(rentalRepository.existsByDriverId("d-free")).thenReturn(false);

        service.deleteDriver("d-free");
        verify(driverRepository).delete(free);

        Driver withHistory = new Driver("d-hist", "Bob", "bob@test.com", 25, 2, true);
        when(driverRepository.findById("d-hist")).thenReturn(Optional.of(withHistory));
        when(rentalRepository.existsByDriverId("d-hist")).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.deleteDriver("d-hist"));

        Driver active = new Driver("d-act", "Eve", "eve@test.com", 25, 2, true);
        when(driverRepository.findById("d-act")).thenReturn(Optional.of(active));
        when(carRepository.existsByDriverId("d-act")).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.deleteDriver("d-act"));
    }

    @Test
    void testRentCarSuccessUpdatesLinkedEntities() {
        Car car = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        Driver driver = new Driver("d-1", "Alice", "alice@test.com", 20, 1, false);

        when(rentalRepository.existsById(anyString())).thenReturn(false);
        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(car));
        when(driverRepository.findById("d-1")).thenReturn(Optional.of(driver));
        when(carRepository.existsByDriverId("d-1")).thenReturn(false);
        when(rentalRepository.existsByDriverIdAndActiveTrue("d-1")).thenReturn(false);

        RentResponse resp = service.rentCar("c-1", "d-1");
        assertNotNull(resp.rentalId());
        assertEquals(CarStatus.RENTED, car.getStatus());
        assertEquals(driver, car.getDriver());
        assertEquals(1, driver.getRentalCount());
        verify(rentalRepository).save(any(Rental.class));
    }

    @Test
    void testRentCarRejectsNonExistentAndInvalid() {
        Car rented = new EconomyCar("c-rented", "Kia", "Rio", "A111AA", 2021, 1000.0);
        rented.setStatus(CarStatus.RENTED);
        Car premium = new PremiumCar("c-prem", "Porsche", "Panamera", "P777PP", 2024, 2000.0);
        Driver youngNoDep = new Driver("d-young", "Young", "y@test.com", 22, 1, false);

        when(carRepository.findByIdWithDriver("c-missing")).thenReturn(Optional.empty());
        when(carRepository.findByIdWithDriver("c-rented")).thenReturn(Optional.of(rented));
        when(carRepository.findByIdWithDriver("c-prem")).thenReturn(Optional.of(premium));
        when(driverRepository.findById("d-young")).thenReturn(Optional.of(youngNoDep));
        when(driverRepository.findById("d-missing")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.rentCar("c-missing", "d-young"));
        assertThrows(NotFoundException.class, () -> service.rentCar("c-prem", "d-missing"));
        assertThrows(ConflictException.class, () -> service.rentCar("c-rented", "d-young"));
        assertThrows(ValidationException.class, () -> service.rentCar("c-prem", "d-young"));
    }

    @Test
    void testReturnCarAndReturnRentalByIdSuccess() {
        Driver driver = new Driver("d-1", "Alice", "alice@test.com", 20, 1, false);
        Car car = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        car.setStatus(CarStatus.RENTED);
        car.setDriver(driver);
        Rental rental = new Rental("r-1", car, driver);

        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(car));
        when(rentalRepository.findFirstByCarIdAndActiveTrue("c-1")).thenReturn(Optional.of(rental));

        ReturnResponse ret = service.returnCar("c-1", 2L, 50.0);
        assertEquals(80.0, ret.totalCost());
        assertEquals(1050.0, ret.mileage());
        assertEquals(CarStatus.AVAILABLE, car.getStatus());
        assertNull(car.getDriver());
        assertFalse(rental.isActive());

        car.setStatus(CarStatus.RENTED);
        car.setDriver(driver);
        Rental rental2 = new Rental("r-2", car, driver);
        when(rentalRepository.findByIdWithDetails("r-2")).thenReturn(Optional.of(rental2));

        ReturnResponse ret2 = service.returnRentalById("r-2", null, null);
        assertEquals(15.0, ret2.totalCost());
        assertEquals(1050.0, ret2.mileage());
        assertFalse(rental2.isActive());
    }

    @Test
    void testReturnValidationAndErrors() {
        Driver driver = new Driver("d-1", "Alice", "alice@test.com", 20, 1, false);
        Car rented = new EconomyCar("c-1", "Kia", "Rio", "A111AA", 2021, 1000.0);
        rented.setStatus(CarStatus.RENTED);
        rented.setDriver(driver);
        Rental rental = new Rental("r-1", rented, driver);

        when(carRepository.findByIdWithDriver("c-1")).thenReturn(Optional.of(rented));
        when(rentalRepository.findFirstByCarIdAndActiveTrue("c-1")).thenReturn(Optional.of(rental));

        assertThrows(ValidationException.class, () -> service.returnCar("c-1", 0L, 10.0));
        assertThrows(ValidationException.class, () -> service.returnCar("c-1", 1L, -5.0));
        assertThrows(ValidationException.class, () -> service.returnCar("c-1", 1L, Double.NaN));

        rental.setActive(false);
        when(rentalRepository.findByIdWithDetails("r-1")).thenReturn(Optional.of(rental));
        assertThrows(ConflictException.class, () -> service.returnRentalById("r-1", 1L, 10.0));

        when(rentalRepository.findByIdWithDetails("r-missing")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.returnRentalById("r-missing", 1L, 10.0));
    }
}
