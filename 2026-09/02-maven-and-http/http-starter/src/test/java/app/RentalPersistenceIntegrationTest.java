package app;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.Car;
import app.model.CarStatus;
import app.model.CarType;
import app.model.Role;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.repository.UserRepository;
import app.security.CurrentUser;
import app.security.DatabaseUserDetailsService;
import app.service.AuthService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("test")
@SpringBootTest(properties = "app.seed=false")
public class RentalPersistenceIntegrationTest {

    private static final CurrentUser ADMIN = new CurrentUser("usr-admin", "admin", Role.ADMIN);

    @Autowired
    private RentalService service;

    @Autowired
    private AuthService authService;

    @Autowired
    private DatabaseUserDetailsService userDetailsService;

    @Autowired
    private PasswordEncoder passwordEncoder;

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

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void cleanTestSchemaTables() {
        String currentSchema = jdbcTemplate.queryForObject("select current_schema()", String.class);
        assertEquals("rental_test", currentSchema);
        jdbcTemplate.execute("truncate table rental_test.rentals, rental_test.cars, rental_test.drivers cascade");
        jdbcTemplate.execute("delete from rental_test.users where id not in ('usr-admin', 'usr-legacy')");
    }

    private CurrentUser registerUser(String id, String username) {
        UserResponse u = authService.register(id, username, "pass12345");
        return new CurrentUser(u.id(), u.username(), u.role());
    }

    @Test
    void testFlywayAppliedAllFiveSchemaVersions() {
        Integer versions = jdbcTemplate.queryForObject(
                "select count(*) from rental_test.flyway_schema_history where success = true", Integer.class);
        assertNotNull(versions);
        assertTrue(versions >= 5);
        assertTrue(userRepository.existsById("usr-admin"));
        assertTrue(userRepository.existsById("usr-legacy"));
        assertTrue(passwordEncoder.matches("admin123", userDetailsService.loadUserByUsername("admin").getPassword()));
        assertTrue(passwordEncoder.matches("legacy123", userDetailsService.loadUserByUsername("legacy").getPassword()));
    }

    @Test
    void testUserOwnershipIsolationAndAdminPrivilegesInPostgres() {
        CurrentUser alice = registerUser("u-alice", "alice");
        CurrentUser bob = registerUser("u-bob", "bob");

        assertThrows(ForbiddenException.class, () ->
                service.createCar("c-forbid", "Kia", "Rio", "F000FF", 2022, 100.0, CarType.ECONOMY, alice));
        assertFalse(carRepository.existsById("c-forbid"));

        service.createCar("c-db-1", "Porsche", "Panamera", "P111PP", 2024, 5000.0, CarType.PREMIUM, ADMIN);
        service.createDriver("d-alice", "Alice", "alice@db.com", 28, 5, true, alice);
        service.createDriver("d-bob", "Bob", "bob@db.com", 30, 6, true, bob);

        assertEquals(1, service.listDrivers(null, null, null, alice).size());
        assertEquals(1, service.listDrivers(null, null, null, bob).size());
        assertEquals(2, service.listDrivers(null, null, null, ADMIN).size());

        assertThrows(ForbiddenException.class, () -> service.getDriver("d-bob", alice));
        assertThrows(ForbiddenException.class, () -> service.updateDriver("d-bob", "Hacked", null, null, null, null, alice));
        assertThrows(ForbiddenException.class, () -> service.deleteDriver("d-bob", alice));
        assertThrows(ForbiddenException.class, () -> service.createRental("r-forbid", "c-db-1", "d-bob", alice));
        assertEquals("Bob", service.getDriver("d-bob", bob).name());
        assertEquals(CarStatus.AVAILABLE, service.getCar("c-db-1", alice).status());

        RentalResponse rental = service.createRental("r-alice-1", "c-db-1", "d-alice", alice);
        assertTrue(rental.active());
        assertNull(service.getCar("c-db-1", bob).driver());
        assertNotNull(service.getCar("c-db-1", alice).driver());
        assertNotNull(service.getCar("c-db-1", ADMIN).driver());

        assertThrows(ForbiddenException.class, () -> service.returnCar("c-db-1", 2L, 80.0, bob));
        assertThrows(ForbiddenException.class, () -> service.returnRentalById("r-alice-1", 2L, 80.0, bob));
        assertThrows(ForbiddenException.class, () -> service.getRental("r-alice-1", bob));
        assertEquals(0, service.listRentals(null, bob).size());
        assertEquals(1, service.listRentals(null, alice).size());
        assertEquals(1, service.listRentals(null, ADMIN).size());

        ReturnResponse ret = service.returnRentalById("r-alice-1", 2L, 80.0, alice);
        assertEquals(400.0, ret.totalCost());
        assertEquals(5080.0, ret.mileage());

        assertThrows(ConflictException.class, () -> service.deleteCar("c-db-1", ADMIN));
        assertThrows(ConflictException.class, () -> service.deleteDriver("d-alice", alice));
    }

    @Test
    void testTransactionRollsBackCompletelyWhenMultiEntityOperationFails() {
        CurrentUser alice = registerUser("u-tx", "txuser");
        service.createCar("c-tx-1", "Porsche", "Panamera", "P222PP", 2024, 5000.0, CarType.PREMIUM, ADMIN);
        service.createDriver("d-tx-no-dep", "Young", "young@db.com", 20, 1, false, alice);

        assertThrows(ValidationException.class, () ->
                service.createRental("r-fail", "c-tx-1", "d-tx-no-dep", alice));

        assertEquals(CarStatus.AVAILABLE, service.getCar("c-tx-1", alice).status());
        assertEquals(0, service.getDriver("d-tx-no-dep", alice).rentalCount());
        assertEquals(0, rentalRepository.count());
    }

    @Test
    void testNoNPlusOneQueriesWhenListingDozensOfLinkedEntities() {
        CurrentUser alice = registerUser("u-n1-a", "n1alice");
        CurrentUser bob = registerUser("u-n1-b", "n1bob");
        int total = 40;
        for (int i = 0; i < total; i++) {
            CurrentUser owner = (i % 2 == 0) ? alice : bob;
            service.createCar("c-n1-" + i, "Brand" + i, "Model" + i, "PL" + (1000 + i), 2022, 1000.0, CarType.ECONOMY, ADMIN);
            service.createDriver("d-n1-" + i, "Driver" + i, "drv" + i + "@n1.com", 25, 3, true, owner);
            service.createRental("r-n1-" + i, "c-n1-" + i, "d-n1-" + i, owner);
            if (i % 2 == 0) {
                service.returnRentalById("r-n1-" + i, 2L, 30.0, owner);
            }
        }

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        stats.clear();
        List<CarResponse> cars = service.listCars(null, null, null, null, alice);
        assertEquals(total, cars.size());
        assertEquals(1, stats.getPrepareStatementCount());

        stats.clear();
        List<DriverResponse> aliceDrivers = service.listDrivers(null, null, null, alice);
        assertEquals(total / 2, aliceDrivers.size());
        assertEquals(1, stats.getPrepareStatementCount());

        stats.clear();
        List<DriverResponse> allDrivers = service.listDrivers(null, null, null, ADMIN);
        assertEquals(total, allDrivers.size());
        assertEquals(1, stats.getPrepareStatementCount());

        stats.clear();
        List<RentalResponse> allRentals = service.listRentals(null, ADMIN);
        assertEquals(total, allRentals.size());
        assertEquals(1, stats.getPrepareStatementCount());
    }

    @Test
    void testFlywayUpgradeFromV1ToV5PreservesExistingDataAndAssignsLegacyOwner() throws Exception {
        String schema = "migration_upgrade_check";
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("drop schema if exists " + schema + " cascade");
            st.execute("create schema " + schema);
        }

        try {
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
            String adminRole = jdbcTemplate.queryForObject(
                    "select role from " + schema + ".users where username = 'admin'", String.class);

            assertEquals("usr-legacy", ownerId);
            assertEquals(1, rentalCount);
            assertEquals("ADMIN", adminRole);

            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                assertThrows(SQLException.class, () ->
                        st.execute("insert into " + schema + ".rentals (id, car_id, driver_id, active) " +
                                "values ('r-dup', 'c-old', 'd-old', true)"));
            }
        } finally {
            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                st.execute("drop schema if exists " + schema + " cascade");
            }
        }
    }

    @Test
    void testConcurrentMultiUserRentSameCarOnlyOneSucceeds() throws Exception {
        service.createCar("c-race", "Kia", "Rio", "R777RR", 2022, 100.0, CarType.ECONOMY, ADMIN);
        int threads = 8;
        List<CurrentUser> users = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            CurrentUser u = registerUser("u-race-" + i, "racer" + i);
            service.createDriver("d-race-" + i, "Driver " + i, "race" + i + "@db.com", 25, 3, true, u);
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
                    service.rentCar("c-race", "d-race-" + idx, users.get(idx));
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
                "select count(*) from rental_test.rentals where car_id = 'c-race' and active = true", Integer.class);
        assertEquals(1, activeRentals);
    }

    @Test
    void testConcurrentAdminDeleteAndUserRentSameCarMaintainsConsistency() throws Exception {
        CurrentUser user = registerUser("u-delrace", "delracer");
        for (int round = 0; round < 5; round++) {
            String carId = "c-delrace-" + round;
            String driverId = "d-delrace-" + round;
            service.createCar(carId, "Kia", "Rio", "D" + round + "11DD", 2022, 100.0, CarType.ECONOMY, ADMIN);
            service.createDriver(driverId, "Driver " + round, "del" + round + "@db.com", 25, 3, true, user);

            ExecutorService executor = Executors.newFixedThreadPool(2);
            CyclicBarrier barrier = new CyclicBarrier(2);
            AtomicInteger rentSuccess = new AtomicInteger(0);
            AtomicInteger deleteSuccess = new AtomicInteger(0);

            Future<?> rentFuture = executor.submit(() -> {
                try {
                    barrier.await();
                    service.rentCar(carId, driverId, user);
                    rentSuccess.incrementAndGet();
                } catch (ConflictException | NotFoundException | OptimisticLockingFailureException | DataIntegrityViolationException ignored) {
                } catch (Exception e) {
                    fail("Unexpected rent exception: " + e.getClass().getName() + ": " + e.getMessage());
                }
            });

            Future<?> deleteFuture = executor.submit(() -> {
                try {
                    barrier.await();
                    service.deleteCar(carId, ADMIN);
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
                    "select count(*) from rental_test.rentals where car_id = ? and active = true", Integer.class, carId);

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
                "select count(*) from rental_test.users where lower(username) = 'raceuser'", Integer.class);
        assertEquals(1, userCount);
    }

    @Test
    void testLikeWildcardsAreEscapedInModelSearch() {
        service.createCar("c-like-1", "Kia", "Rio", "L111LL", 2022, 100.0, CarType.ECONOMY, ADMIN);
        service.createCar("c-like-2", "Porsche", "Panamera", "L222LL", 2024, 100.0, CarType.PREMIUM, ADMIN);

        assertEquals(0, service.listCars(null, null, null, "%", ADMIN).size());
        assertEquals(0, service.listCars(null, null, null, "_", ADMIN).size());
        assertEquals(1, service.listCars(null, null, null, "Panamera", ADMIN).size());
    }
}
