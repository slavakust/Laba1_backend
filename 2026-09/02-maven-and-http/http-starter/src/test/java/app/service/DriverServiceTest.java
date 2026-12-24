package app.service;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.ValidationException;
import app.model.Driver;
import app.model.Role;
import app.model.UserAccount;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.web.dto.DriverResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class DriverServiceTest {

    private static final CurrentUser ADMIN = new CurrentUser("usr-admin", "admin", Role.ADMIN);
    private static final CurrentUser ALICE = new CurrentUser("usr-alice", "alice", Role.USER);

    private DriverRepository driverRepository;
    private CarRepository carRepository;
    private RentalRepository rentalRepository;
    private UserRepository userRepository;
    private DriverService driverService;

    private UserAccount aliceAccount;
    private UserAccount bobAccount;

    @BeforeEach
    void setUp() {
        driverRepository = Mockito.mock(DriverRepository.class);
        carRepository = Mockito.mock(CarRepository.class);
        rentalRepository = Mockito.mock(RentalRepository.class);
        userRepository = Mockito.mock(UserRepository.class);
        driverService = new DriverService(
                driverRepository, carRepository, rentalRepository, userRepository,
                new AccessGuard(), new DomainValidator(), new DtoMapper()
        );
        aliceAccount = new UserAccount("usr-alice", "alice", "hash", Role.USER);
        bobAccount = new UserAccount("usr-bob", "bob", "hash", Role.USER);

        when(driverRepository.save(any(Driver.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById("usr-alice")).thenReturn(Optional.of(aliceAccount));
        when(userRepository.findById("usr-bob")).thenReturn(Optional.of(bobAccount));
    }

    @Test
    void testRegularUserCannotSetDepositOnCreateOrUpdate() {
        assertThrows(ForbiddenException.class, () ->
                driverService.createDriver("d-1", "Alice", "alice@test.com", 25, 3, true, ALICE));

        Driver aliceDriver = new Driver("d-1", "Alice", "alice@test.com", 25, 3, false, aliceAccount);
        when(driverRepository.findByIdWithDetails("d-1")).thenReturn(Optional.of(aliceDriver));

        assertThrows(ForbiddenException.class, () ->
                driverService.updateDriver("d-1", null, null, null, null, true, ALICE));
        assertThrows(ForbiddenException.class, () ->
                driverService.updateDeposit("d-1", true, ALICE));

        assertFalse(aliceDriver.isHasDeposit());
        verify(driverRepository, never()).save(any());
    }

    @Test
    void testCreateDriverDefaultsDepositFalseForUserAndAllowsAdmin() {
        when(driverRepository.existsById(anyString())).thenReturn(false);
        when(driverRepository.existsByEmailIgnoreCase(anyString())).thenReturn(false);

        DriverResponse userDriver = driverService.createDriver("d-1", "Alice", "ALICE@test.com", 19, 3, null, ALICE);
        assertFalse(userDriver.hasDeposit());
        assertEquals("alice@test.com", userDriver.email());
        assertEquals("usr-alice", userDriver.ownerId());

        when(driverRepository.findByIdWithDetails("d-1"))
                .thenReturn(Optional.of(new Driver("d-1", "Alice", "alice@test.com", 19, 3, false, aliceAccount)));
        DriverResponse approved = driverService.updateDeposit("d-1", true, ADMIN);
        assertTrue(approved.hasDeposit());
    }

    @Test
    void testDriverOwnershipAndLegacyNullOwnerRestrictedToAdmin() {
        Driver legacy = new Driver("d-old", "Legacy", "old@test.com", 35, 10, true, null);
        Driver bobDriver = new Driver("d-bob", "Bob", "bob@test.com", 30, 7, true, bobAccount);
        when(driverRepository.findByIdWithDetails("d-old")).thenReturn(Optional.of(legacy));
        when(driverRepository.findByIdWithDetails("d-bob")).thenReturn(Optional.of(bobDriver));
        when(driverRepository.findByIdWithOwner("d-bob")).thenReturn(Optional.of(bobDriver));

        assertThrows(ForbiddenException.class, () -> driverService.getDriver("d-old", ALICE));
        assertThrows(ForbiddenException.class, () -> driverService.assignOwner("d-old", "usr-alice", ALICE));
        assertThrows(ForbiddenException.class, () -> driverService.getDriver("d-bob", ALICE));
        assertThrows(ForbiddenException.class, () -> driverService.updateDriver("d-bob", "Hacked", null, null, null, null, ALICE));
        assertThrows(ForbiddenException.class, () -> driverService.deleteDriver("d-bob", ALICE));

        DriverResponse assigned = driverService.assignOwner("d-old", "usr-alice", ADMIN);
        assertEquals("usr-alice", assigned.ownerId());
        assertThrows(ConflictException.class, () -> driverService.assignOwner("d-old", "usr-bob", ADMIN));
    }

    @Test
    void testValidationAndSqlOwnerFiltering() {
        assertThrows(ValidationException.class, () ->
                driverService.createDriver("d-1", "", "bob@test.com", 25, 2, false, ALICE));
        assertThrows(ValidationException.class, () ->
                driverService.createDriver("d-1", "Bob", "a@b", 25, 2, false, ALICE));
        assertThrows(ValidationException.class, () ->
                driverService.createDriver("d-1", "Bob", "bob@test.com", 17, 0, false, ALICE));
        assertThrows(ValidationException.class, () ->
                driverService.createDriver("d-1", "Bob", "bob@test.com", 19, 5, false, ALICE));

        Driver aliceDriver = new Driver("d-alice", "Alice", "alice@test.com", 25, 3, true, aliceAccount);
        when(driverRepository.findFilteredWithDetails(25, List.of(true), true, false, false, "usr-alice"))
                .thenReturn(List.of(aliceDriver));
        assertEquals(1, driverService.listDrivers(25, true, true, ALICE).size());
        verify(driverRepository).findFilteredWithDetails(25, List.of(true), true, false, false, "usr-alice");
    }

    @Test
    void testUpdateDriverAtomicityAndActiveRentalProtectionAndDelete() {
        Driver aliceDriver = new Driver("d-1", "Alice", "alice@test.com", 25, 3, false, aliceAccount);
        when(driverRepository.findByIdWithDetails("d-1")).thenReturn(Optional.of(aliceDriver));
        when(driverRepository.findByIdWithOwner("d-1")).thenReturn(Optional.of(aliceDriver));

        assertThrows(ValidationException.class, () ->
                driverService.updateDriver("d-1", "Renamed", null, 17, null, null, ALICE));
        assertThrows(ValidationException.class, () ->
                driverService.updateDriver("d-1", "Renamed", null, 20, 10, null, ALICE));
        assertEquals("Alice", aliceDriver.getName());
        verify(driverRepository, never()).save(any());

        when(rentalRepository.existsByDriverIdAndActiveTrue("d-1")).thenReturn(true);
        assertThrows(ConflictException.class, () ->
                driverService.updateDriver("d-1", null, null, 30, null, null, ADMIN));
        assertThrows(ConflictException.class, () ->
                driverService.updateDriver("d-1", null, null, null, 5, null, ADMIN));
        assertThrows(ConflictException.class, () ->
                driverService.updateDriver("d-1", null, null, null, null, true, ADMIN));
        assertThrows(ConflictException.class, () ->
                driverService.updateDeposit("d-1", true, ADMIN));
        assertEquals(25, aliceDriver.getAge());
        assertEquals(3, aliceDriver.getExperience());
        assertFalse(aliceDriver.isHasDeposit());

        DriverResponse renamed = driverService.updateDriver("d-1", "Alice Updated", null, null, null, null, ALICE);
        assertEquals("Alice Updated", renamed.name());

        when(rentalRepository.existsByDriverIdAndActiveTrue("d-1")).thenReturn(false);
        when(rentalRepository.existsByDriverId("d-1")).thenReturn(true);
        assertThrows(ConflictException.class, () -> driverService.deleteDriver("d-1", ALICE));
        verify(driverRepository, never()).delete(any());

        when(rentalRepository.existsByDriverId("d-1")).thenReturn(false);
        driverService.deleteDriver("d-1", ALICE);
        verify(driverRepository).delete(aliceDriver);
    }
}
