package app;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.CarStatus;
import app.model.CarType;
import app.model.Role;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.service.AuthService;
import app.service.CarService;
import app.service.DriverService;
import app.service.RentalService;
import app.web.dto.*;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("test")
@SpringBootTest
public class RentalPersistenceIntegrationTest extends AbstractPostgresIntegrationTest {

    private CurrentUser adminUser;

    @Autowired
    private CarService carService;

    @Autowired
    private DriverService driverService;

    @Autowired
    private RentalService rentalService;

    @Autowired
    private AuthService authService;

    @Autowired
    private CarRepository carRepository;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private RentalRepository rentalRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void setupIsolatedSchema() {
        cleanEphemeralSchemaTables();
        UserResponse admin = authService.createUser("usr-admin", "admin", "AdminPass123!", Role.ADMIN);
        adminUser = new CurrentUser(admin.id(), admin.username(), admin.role());
    }

    private CurrentUser registerUser(String id, String username) {
        UserResponse u = authService.register(id, username, "pass12345");
        return new CurrentUser(u.id(), u.username(), u.role());
    }

    @Test
    void testFlywayAppliedAllFiveSchemaVersionsWithoutHardcodedUsers() {
        Integer versions = jdbcTemplate.queryForObject(
                "select count(*) from " + TEST_SCHEMA + ".flyway_schema_history where success = true", Integer.class);
        assertNotNull(versions);
        assertTrue(versions >= 5);
        assertEquals(1, userRepository.count());
        assertFalse(userRepository.existsById("usr-legacy"));
    }

    @Test
    void testUserOwnershipIsolationAndAdminPrivilegesInPostgres() {
        CurrentUser alice = registerUser("u-alice", "alice");
        CurrentUser bob = registerUser("u-bob", "bob");

        assertThrows(ForbiddenException.class, () ->
                carService.createCar("c-forbid", "Kia", "Rio", "F000FF", 2022, 100.0, CarType.ECONOMY, alice));
        assertFalse(carRepository.existsById("c-forbid"));

        carService.createCar("c-db-1", "Porsche", "Panamera", "P111PP", 2024, 5000.0, CarType.PREMIUM, adminUser);
        assertThrows(ForbiddenException.class, () ->
                driverService.createDriver("d-esc", "Esc", "esc@db.com", 28, 5, true, alice));
        assertFalse(driverRepository.existsById("d-esc"));

        driverService.createDriver("d-alice", "Alice", "alice@db.com", 28, 5, false, alice);
        driverService.createDriver("d-bob", "Bob", "bob@db.com", 30, 6, false, bob);
        driverService.updateDeposit("d-alice", true, adminUser);
        driverService.updateDeposit("d-bob", true, adminUser);

        assertEquals(1, driverService.listDrivers(null, null, null, alice).size());
        assertEquals(1, driverService.listDrivers(null, null, null, bob).size());
        assertEquals(2, driverService.listDrivers(null, null, null, adminUser).size());

        assertThrows(ForbiddenException.class, () -> driverService.getDriver("d-bob", alice));
        assertThrows(ForbiddenException.class, () -> driverService.updateDriver("d-bob", "Hacked", null, null, null, null, alice));
        assertThrows(ForbiddenException.class, () -> driverService.updateDriver("d-alice", null, null, null, null, false, alice));
        assertThrows(ForbiddenException.class, () -> driverService.deleteDriver("d-bob", alice));
        assertThrows(ForbiddenException.class, () -> rentalService.createRental("r-forbid", "c-db-1", "d-bob", alice));
        assertEquals("Bob", driverService.getDriver("d-bob", bob).name());
        assertEquals(CarStatus.AVAILABLE, carService.getCar("c-db-1", alice).status());

        RentalResponse rental = rentalService.createRental("r-alice-1", "c-db-1", "d-alice", alice);
        assertTrue(rental.active());
        assertNull(carService.getCar("c-db-1", bob).driver());
        assertNotNull(carService.getCar("c-db-1", alice).driver());
        assertNotNull(carService.getCar("c-db-1", adminUser).driver());

        assertThrows(ForbiddenException.class, () -> rentalService.returnCar("c-db-1", 2L, 80.0, bob));
        assertThrows(ForbiddenException.class, () -> rentalService.returnRentalById("r-alice-1", 2L, 80.0, bob));
        assertThrows(ForbiddenException.class, () -> rentalService.getRental("r-alice-1", bob));
        assertEquals(0, rentalService.listRentals(null, bob).size());
        assertEquals(1, rentalService.listRentals(null, alice).size());
        assertEquals(1, rentalService.listRentals(null, adminUser).size());

        ReturnResponse ret = rentalService.returnRentalById("r-alice-1", 2L, 80.0, alice);
        assertEquals(400.0, ret.totalCost());
        assertEquals(5080.0, ret.mileage());

        assertThrows(ConflictException.class, () -> carService.deleteCar("c-db-1", adminUser));
        assertThrows(ConflictException.class, () -> driverService.deleteDriver("d-alice", alice));
    }

    @Test
    void testLegacyUnassignedDriverHiddenFromRegularUsersUntilAdminAssignsOwner() {
        CurrentUser alice = registerUser("u-leg-alice", "legalice");
        jdbcTemplate.execute(
                "insert into " + TEST_SCHEMA + ".drivers (id, name, email, age, experience, has_deposit, rental_count, owner_id) " +
                        "values ('d-legacy-1', 'Legacy Driver', 'legacy@test.com', 35, 10, true, 1, null)");
        carService.createCar("c-legacy-1", "Kia", "Rio", "G111GG", 2020, 1000.0, CarType.ECONOMY, adminUser);
        jdbcTemplate.execute(
                "update " + TEST_SCHEMA + ".cars set status = 'RENTED', driver_id = 'd-legacy-1' where id = 'c-legacy-1'");
        jdbcTemplate.execute(
                "insert into " + TEST_SCHEMA + ".rentals (id, car_id, driver_id, active) " +
                        "values ('r-legacy-1', 'c-legacy-1', 'd-legacy-1', true)");

        assertEquals(0, driverService.listDrivers(null, null, null, alice).size());
        assertEquals(0, rentalService.listRentals(null, alice).size());
        assertThrows(ForbiddenException.class, () -> driverService.getDriver("d-legacy-1", alice));
        assertThrows(ForbiddenException.class, () -> rentalService.returnRentalById("r-legacy-1", 1L, 10.0, alice));
        assertNull(carService.getCar("c-legacy-1", alice).driver());

        assertEquals(1, driverService.listDrivers(null, null, null, adminUser).size());
        assertEquals(1, rentalService.listRentals(null, adminUser).size());
        assertNotNull(carService.getCar("c-legacy-1", adminUser).driver());

        driverService.assignOwner("d-legacy-1", alice.id(), adminUser);
        assertEquals(1, driverService.listDrivers(null, null, null, alice).size());
        assertEquals(1, rentalService.listRentals(null, alice).size());
        assertEquals(alice.id(), driverService.getDriver("d-legacy-1", alice).ownerId());
    }

    @Test
    void testTransactionRollsBackCompletelyAfterFlushedMutationWhenSwapCarFails() {
        CurrentUser alice = registerUser("u-tx", "txuser");
        carService.createCar("c-tx-old", "Kia", "Rio", "T111TT", 2022, 1000.0, CarType.ECONOMY, adminUser);
        carService.createCar("c-tx-new", "Porsche", "Panamera", "P222PP", 2024, 5000.0, CarType.PREMIUM, adminUser);
        driverService.createDriver("d-tx-no-dep", "Young", "young@db.com", 20, 1, false, alice);
        rentalService.createRental("r-tx-1", "c-tx-old", "d-tx-no-dep", alice);

        assertThrows(ValidationException.class, () ->
                rentalService.swapCar("r-tx-1", "c-tx-new", alice));

        String oldStatus = jdbcTemplate.queryForObject(
                "select status from " + TEST_SCHEMA + ".cars where id = 'c-tx-old'", String.class);
        String oldDriver = jdbcTemplate.queryForObject(
                "select driver_id from " + TEST_SCHEMA + ".cars where id = 'c-tx-old'", String.class);
        String newStatus = jdbcTemplate.queryForObject(
                "select status from " + TEST_SCHEMA + ".cars where id = 'c-tx-new'", String.class);
        String rentalCarId = jdbcTemplate.queryForObject(
                "select car_id from " + TEST_SCHEMA + ".rentals where id = 'r-tx-1'", String.class);

        assertEquals("RENTED", oldStatus);
        assertEquals("d-tx-no-dep", oldDriver);
        assertEquals("AVAILABLE", newStatus);
        assertEquals("c-tx-old", rentalCarId);
    }

    @Test
    void testNoNPlusOneQueriesWhenListingDozensOfLinkedEntities() {
        CurrentUser alice = registerUser("u-n1-a", "n1alice");
        CurrentUser bob = registerUser("u-n1-b", "n1bob");
        int total = 40;
        for (int i = 0; i < total; i++) {
            CurrentUser owner = (i % 2 == 0) ? alice : bob;
            carService.createCar("c-n1-" + i, "Brand" + i, "Model" + i, "PL" + (1000 + i), 2022, 1000.0, CarType.ECONOMY, adminUser);
            driverService.createDriver("d-n1-" + i, "Driver" + i, "drv" + i + "@n1.com", 25, 3, false, owner);
            rentalService.createRental("r-n1-" + i, "c-n1-" + i, "d-n1-" + i, owner);
            if (i % 2 == 0) {
                rentalService.returnRentalById("r-n1-" + i, 2L, 30.0, owner);
            }
        }

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        stats.clear();
        List<CarResponse> cars = carService.listCars(null, null, null, null, alice);
        assertEquals(total, cars.size());
        assertEquals(1, stats.getPrepareStatementCount());

        stats.clear();
        List<DriverResponse> aliceDrivers = driverService.listDrivers(null, null, null, alice);
        assertEquals(total / 2, aliceDrivers.size());
        assertEquals(1, stats.getPrepareStatementCount());

        stats.clear();
        List<DriverResponse> allDrivers = driverService.listDrivers(null, null, null, adminUser);
        assertEquals(total, allDrivers.size());
        assertEquals(1, stats.getPrepareStatementCount());

        stats.clear();
        List<RentalResponse> allRentals = rentalService.listRentals(null, adminUser);
        assertEquals(total, allRentals.size());
        assertEquals(1, stats.getPrepareStatementCount());
    }

    @Test
    void testFlywayUpgradeFromV1ToV5PreservesDataWithNullOwnerAndNoDefaultUsers() throws Exception {
        String schema = "mig_" + UUID.randomUUID().toString().replace("-", "");
        boolean created = false;
        try {
            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                st.execute("create schema " + schema);
                created = true;
            }

            Flyway v1 = Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .locations("classpath:db/migration")
                    .target("1")
                    .load();
            v1.migrate();

            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                st.execute("insert into " + schema + ".drivers (id, name, email, age, experience, has_deposit) " +
                        "values ('d-old', 'Old Driver', 'old@v1.com', 35, 10, true)");
                st.execute("insert into " + schema + ".cars (id, car_type, brand, model, plate_number, production_year, mileage, status, driver_id) " +
                        "values ('c-old', 'ECONOMY', 'Kia', 'Rio', 'V100VV', 2020, 12345.0, 'RENTED', 'd-old')");
            }

            Flyway latest = Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .locations("classpath:db/migration")
                    .load();
            latest.migrate();

            String ownerId = jdbcTemplate.queryForObject(
                    "select owner_id from " + schema + ".drivers where id = 'd-old'", String.class);
            Integer rentalCount = jdbcTemplate.queryForObject(
                    "select rental_count from " + schema + ".drivers where id = 'd-old'", Integer.class);
            Integer usersCount = jdbcTemplate.queryForObject(
                    "select count(*) from " + schema + ".users", Integer.class);
            Integer activeRentals = jdbcTemplate.queryForObject(
                    "select count(*) from " + schema + ".rentals where car_id = 'c-old' and driver_id = 'd-old' and active = true",
                    Integer.class);

            assertNull(ownerId);
            assertEquals(1, rentalCount);
            assertEquals(0, usersCount);
            assertEquals(1, activeRentals);

            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                assertThrows(SQLException.class, () ->
                        st.execute("insert into " + schema + ".rentals (id, car_id, driver_id, active) " +
                                "values ('r-dup', 'c-old', 'd-old', true)"));
            }
        } finally {
            if (created) {
                try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                    st.execute("drop schema if exists " + schema + " cascade");
                }
            }
        }
    }

    @Test
    void testConcurrentMultiUserRentSameCarOnlyOneSucceedsAndLosersStayClean() throws Exception {
        carService.createCar("c-race", "Kia", "Rio", "R777RR", 2022, 100.0, CarType.ECONOMY, adminUser);
        int threads = 8;
        List<CurrentUser> users = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            CurrentUser u = registerUser("u-race-" + i, "racer" + i);
            driverService.createDriver("d-race-" + i, "Driver " + i, "race" + i + "@db.com", 25, 3, false, u);
            users.add(u);
        }

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(executor.submit(() -> {
                try {
                    barrier.await();
                    rentalService.rentCar("c-race", "d-race-" + idx, users.get(idx));
                    succeeded.incrementAndGet();
                } catch (ConflictException | OptimisticLockingFailureException | DataIntegrityViolationException e) {
                    rejected.incrementAndGet();
                } catch (Exception e) {
                    fail("Unexpected exception: " + e.getClass().getName() + ": " + e.getMessage());
                }
            }));
        }

        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertEquals(1, succeeded.get());
        assertEquals(threads - 1, rejected.get());

        Integer activeRentals = jdbcTemplate.queryForObject(
                "select count(*) from " + TEST_SCHEMA + ".rentals where car_id = 'c-race' and active = true", Integer.class);
        assertEquals(1, activeRentals);

        String rentalDriverId = jdbcTemplate.queryForObject(
                "select driver_id from " + TEST_SCHEMA + ".rentals where car_id = 'c-race' and active = true", String.class);
        String carDriverId = jdbcTemplate.queryForObject(
                "select driver_id from " + TEST_SCHEMA + ".cars where id = 'c-race'", String.class);
        assertEquals(rentalDriverId, carDriverId);

        int winners = 0;
        int losers = 0;
        for (int i = 0; i < threads; i++) {
            String driverId = "d-race-" + i;
            DriverResponse driver = driverService.getDriver(driverId, adminUser);
            if (driverId.equals(rentalDriverId)) {
                assertEquals(1, driver.rentalCount());
                assertEquals("c-race", driver.carId());
                winners++;
            } else {
                assertEquals(0, driver.rentalCount());
                assertNull(driver.carId());
                losers++;
            }
        }
        assertEquals(1, winners);
        assertEquals(threads - 1, losers);
    }

    @Test
    void testConcurrentAdminDeleteAndUserRentSameCarMaintainsConsistency() throws Exception {
        CurrentUser user = registerUser("u-delrace", "delracer");
        for (int round = 0; round < 5; round++) {
            String carId = "c-delrace-" + round;
            String driverId = "d-delrace-" + round;
            carService.createCar(carId, "Kia", "Rio", "D" + round + "11DD", 2022, 100.0, CarType.ECONOMY, adminUser);
            driverService.createDriver(driverId, "Driver " + round, "del" + round + "@db.com", 25, 3, false, user);

            ExecutorService executor = Executors.newFixedThreadPool(2);
            CyclicBarrier barrier = new CyclicBarrier(2);
            AtomicInteger rentSuccess = new AtomicInteger(0);
            AtomicInteger deleteSuccess = new AtomicInteger(0);

            Future<?> rentFuture = executor.submit(() -> {
                try {
                    barrier.await();
                    rentalService.rentCar(carId, driverId, user);
                    rentSuccess.incrementAndGet();
                } catch (ConflictException | NotFoundException | OptimisticLockingFailureException | DataIntegrityViolationException ignored) {
                } catch (Exception e) {
                    fail("Unexpected rent exception: " + e.getClass().getName() + ": " + e.getMessage());
                }
            });

            Future<?> deleteFuture = executor.submit(() -> {
                try {
                    barrier.await();
                    carService.deleteCar(carId, adminUser);
                    deleteSuccess.incrementAndGet();
                } catch (ConflictException | NotFoundException | OptimisticLockingFailureException | DataIntegrityViolationException ignored) {
                } catch (Exception e) {
                    fail("Unexpected delete exception: " + e.getClass().getName() + ": " + e.getMessage());
                }
            });

            rentFuture.get();
            deleteFuture.get();
            executor.shutdown();

            assertEquals(1, rentSuccess.get() + deleteSuccess.get());
            boolean carExists = carRepository.existsById(carId);
            Integer activeRentals = jdbcTemplate.queryForObject(
                    "select count(*) from " + TEST_SCHEMA + ".rentals where car_id = ? and active = true", Integer.class, carId);

            if (deleteSuccess.get() == 1) {
                assertFalse(carExists);
                assertEquals(0, activeRentals);
            } else {
                assertTrue(carExists);
                assertEquals(1, activeRentals);
            }
        }
    }

    @Test
    void testConcurrentRegisterSameUsernameCaseInsensitiveOnlyOneSucceeds() throws Exception {
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            String candidate = (i % 2 == 0) ? "raceuser" : "RACEUSER";
            futures.add(executor.submit(() -> {
                try {
                    barrier.await();
                    authService.register(null, candidate, "secret123");
                    succeeded.incrementAndGet();
                } catch (ConflictException | DataIntegrityViolationException e) {
                    rejected.incrementAndGet();
                } catch (Exception e) {
                    fail("Unexpected register exception: " + e.getClass().getName() + ": " + e.getMessage());
                }
            }));
        }

        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertEquals(1, succeeded.get());
        assertEquals(threads - 1, rejected.get());
        Integer userCount = jdbcTemplate.queryForObject(
                "select count(*) from " + TEST_SCHEMA + ".users where lower(username) = 'raceuser'", Integer.class);
        assertEquals(1, userCount);
    }

    @Test
    void testLikeWildcardsAreEscapedInModelSearch() {
        carService.createCar("c-like-1", "Kia", "Rio", "L111LL", 2022, 100.0, CarType.ECONOMY, adminUser);
        carService.createCar("c-like-2", "Porsche", "Panamera", "L222LL", 2024, 100.0, CarType.PREMIUM, adminUser);

        assertEquals(0, carService.listCars(null, null, null, "%", adminUser).size());
        assertEquals(0, carService.listCars(null, null, null, "_", adminUser).size());
        assertEquals(1, carService.listCars(null, null, null, "Panamera", adminUser).size());
    }
}
