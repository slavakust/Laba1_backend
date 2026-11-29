package app;

import app.exception.ConflictException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.Car;
import app.model.CarStatus;
import app.model.CarType;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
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

    @Autowired
    private RentalService service;

    @Autowired
    private CarRepository carRepository;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private RentalRepository rentalRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void cleanTestSchemaTables() {
        jdbcTemplate.execute("truncate table rental_test.rentals, rental_test.cars, rental_test.drivers cascade");
    }

    @Test
    void testFlywayAppliedAllSchemaVersions() {
        Integer versions = jdbcTemplate.queryForObject(
                "select count(*) from rental_test.flyway_schema_history where success = true", Integer.class);
        assertNotNull(versions);
        assertTrue(versions >= 4);
    }

    @Test
    void testPersistLinkedEntitiesAndPreserveRentalHistoryOnDeleteAttempts() {
        service.createCar("c-db-1", "Porsche", "Panamera", "P111PP", 2024, 5000.0, CarType.PREMIUM);
        service.createDriver("d-db-1", "Alice", "alice@db.com", 28, 5, true);

        RentalResponse createdRental = service.createRental("r-db-1", "c-db-1", "d-db-1");
        assertTrue(createdRental.active());

        ReturnResponse ret = service.returnRentalById("r-db-1", 2L, 80.0);
        assertEquals(400.0, ret.totalCost());
        assertEquals(5080.0, ret.mileage());

        assertThrows(ConflictException.class, () -> service.deleteCar("c-db-1"));
        assertThrows(ConflictException.class, () -> service.deleteDriver("d-db-1"));

        DriverResponse driverAfter = service.getDriver("d-db-1");
        assertEquals(1, driverAfter.rentalCount());
        assertEquals(1, driverAfter.rentals().size());

        service.createCar("c-unused", "Kia", "Rio", "K000KK", 2022, 100.0, CarType.ECONOMY);
        service.createDriver("d-unused", "Bob", "bob@db.com", 25, 2, false);
        service.deleteCar("c-unused");
        service.deleteDriver("d-unused");
        assertFalse(carRepository.existsById("c-unused"));
        assertFalse(driverRepository.existsById("d-unused"));
    }

    @Test
    void testSqlFilteringExecutesInDatabaseAndMatchesCorrectEntities() {
        service.createCar("c-f1", "Kia", "Rio", "F111FF", 2020, 100.0, CarType.ECONOMY);
        service.createCar("c-f2", "Porsche", "Panamera", "F222FF", 2024, 200.0, CarType.PREMIUM);
        service.createDriver("d-f1", "Young", "young@f.com", 20, 1, false);
        service.createDriver("d-f2", "Senior", "senior@f.com", 35, 10, true);
        service.createRental("r-f1", "c-f2", "d-f2");

        List<CarResponse> filteredCars = service.listCars(CarType.PREMIUM, CarStatus.RENTED, 2023, "panamera");
        assertEquals(1, filteredCars.size());
        assertEquals("c-f2", filteredCars.get(0).id());
        assertNotNull(filteredCars.get(0).driver());
        assertEquals("Senior", filteredCars.get(0).driver().name());

        List<DriverResponse> filteredDrivers = service.listDrivers(30, true, true);
        assertEquals(1, filteredDrivers.size());
        assertEquals("d-f2", filteredDrivers.get(0).id());

        List<DriverResponse> freeDrivers = service.listDrivers(null, false, false);
        assertEquals(1, freeDrivers.size());
        assertEquals("d-f1", freeDrivers.get(0).id());

        assertEquals(1, service.listRentals(true).size());
        assertEquals(0, service.listRentals(false).size());
    }

    @Test
    void testTransactionRollsBackCompletelyWhenMultiEntityOperationFails() {
        service.createCar("c-tx-1", "Porsche", "Panamera", "P222PP", 2024, 5000.0, CarType.PREMIUM);
        service.createDriver("d-tx-no-dep", "Young", "young@db.com", 20, 1, false);

        assertThrows(ValidationException.class, () ->
                service.createRental("r-fail", "c-tx-1", "d-tx-no-dep"));

        assertEquals(CarStatus.AVAILABLE, service.getCar("c-tx-1").status());
        assertEquals(0, service.getDriver("d-tx-no-dep").rentalCount());
        assertEquals(0, rentalRepository.count());

        service.createDriver("d-tx-ok", "Bob", "bob@db.com", 30, 7, true);
        service.createRental("r-tx-ok", "c-tx-1", "d-tx-ok");

        jdbcTemplate.update("delete from rental_test.rentals where id = ?", "r-tx-ok");

        assertThrows(ConflictException.class, () ->
                service.returnCar("c-tx-1", 3L, 120.0));

        Car persistedCar = carRepository.findByIdWithDriver("c-tx-1").orElseThrow();
        assertEquals(CarStatus.RENTED, persistedCar.getStatus());
        assertEquals(5000.0, persistedCar.getMileage());
        assertEquals("d-tx-ok", persistedCar.getDriverId());
    }

    @Test
    void testNoNPlusOneQueriesWhenListingDozensOfLinkedEntities() {
        int total = 40;
        for (int i = 0; i < total; i++) {
            service.createCar("c-n1-" + i, "Brand" + i, "Model" + i, "PL" + (1000 + i), 2022, 1000.0, CarType.ECONOMY);
            service.createDriver("d-n1-" + i, "Driver" + i, "drv" + i + "@n1.com", 25, 3, true);
            service.createRental("r-n1-" + i, "c-n1-" + i, "d-n1-" + i);
            if (i % 2 == 0) {
                service.returnRentalById("r-n1-" + i, 2L, 30.0);
            }
        }

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        stats.clear();
        List<CarResponse> cars = service.listCars(null, null, null, null);
        long carQueries = stats.getPrepareStatementCount();
        assertEquals(total, cars.size());
        assertEquals(1, carQueries);

        stats.clear();
        List<DriverResponse> drivers = service.listDrivers(null, null, null);
        long driverQueries = stats.getPrepareStatementCount();
        assertEquals(total, drivers.size());
        assertEquals(1, driverQueries);

        stats.clear();
        List<RentalResponse> rentals = service.listRentals(null);
        long rentalQueries = stats.getPrepareStatementCount();
        assertEquals(total, rentals.size());
        assertEquals(1, rentalQueries);
    }

    @Test
    void testFlywayUpgradeFromV1ToV4PreservesDataAndAddsConstraints() throws Exception {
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

            String driverName = jdbcTemplate.queryForObject(
                    "select name from " + schema + ".drivers where id = 'd-old'", String.class);
            Integer rentalCount = jdbcTemplate.queryForObject(
                    "select rental_count from " + schema + ".drivers where id = 'd-old'", Integer.class);
            Long driverVersion = jdbcTemplate.queryForObject(
                    "select version from " + schema + ".drivers where id = 'd-old'", Long.class);
            Long carVersion = jdbcTemplate.queryForObject(
                    "select version from " + schema + ".cars where id = 'c-old'", Long.class);
            Long rentalVersion = jdbcTemplate.queryForObject(
                    "select version from " + schema + ".rentals where car_id = 'c-old'", Long.class);

            assertEquals("Old Driver", driverName);
            assertEquals(1, rentalCount);
            assertEquals(0L, driverVersion);
            assertEquals(0L, carVersion);
            assertEquals(0L, rentalVersion);

            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                assertThrows(SQLException.class, () ->
                        st.execute("insert into " + schema + ".rentals (id, car_id, driver_id, active) " +
                                "values ('r-dup', 'c-old', 'd-old', true)"));
                assertThrows(SQLException.class, () ->
                        st.execute("delete from " + schema + ".cars where id = 'c-old'"));
            }
        } finally {
            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                st.execute("drop schema if exists " + schema + " cascade");
            }
        }
    }

    @Test
    void testConcurrentRentSameCarOnlyOneSucceedsWithStrictExceptions() throws Exception {
        service.createCar("c-race", "Kia", "Rio", "R777RR", 2022, 100.0, CarType.ECONOMY);
        int threads = 8;
        for (int i = 0; i < threads; i++) {
            service.createDriver("d-race-" + i, "Driver " + i, "race" + i + "@db.com", 25, 3, true);
        }

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            String driverId = "d-race-" + i;
            futures.add(executor.submit(() -> {
                try {
                    barrier.await();
                    service.rentCar("c-race", driverId);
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
    void testConcurrentDeleteAndRentSameCarMaintainsConsistency() throws Exception {
        int iterations = 5;
        for (int round = 0; round < iterations; round++) {
            String carId = "c-delrace-" + round;
            String driverId = "d-delrace-" + round;
            service.createCar(carId, "Kia", "Rio", "D" + round + "11DD", 2022, 100.0, CarType.ECONOMY);
            service.createDriver(driverId, "Driver " + round, "del" + round + "@db.com", 25, 3, true);

            ExecutorService executor = Executors.newFixedThreadPool(2);
            CyclicBarrier barrier = new CyclicBarrier(2);
            AtomicInteger rentSuccess = new AtomicInteger(0);
            AtomicInteger deleteSuccess = new AtomicInteger(0);

            Future<?> rentFuture = executor.submit(() -> {
                try {
                    barrier.await();
                    service.rentCar(carId, driverId);
                    rentSuccess.incrementAndGet();
                } catch (ConflictException | NotFoundException | OptimisticLockingFailureException | DataIntegrityViolationException ignored) {
                } catch (Exception e) {
                    fail("Unexpected rent exception: " + e.getClass().getName() + ": " + e.getMessage());
                }
            });

            Future<?> deleteFuture = executor.submit(() -> {
                try {
                    barrier.await();
                    service.deleteCar(carId);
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
                assertEquals(CarStatus.RENTED, service.getCar(carId).status());
            }
        }
    }

    @Test
    void testConcurrentSameDriverRentingTwoCarsOnlyOneSucceeds() throws Exception {
        service.createCar("c-drv-1", "Kia", "Rio", "X111XX", 2022, 100.0, CarType.ECONOMY);
        service.createCar("c-drv-2", "Hyundai", "Solaris", "X222XX", 2022, 100.0, CarType.ECONOMY);
        service.createDriver("d-single", "Solo", "solo@db.com", 28, 5, true);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (String carId : List.of("c-drv-1", "c-drv-2")) {
            futures.add(executor.submit(() -> {
                try {
                    barrier.await();
                    service.rentCar(carId, "d-single");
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
        assertEquals(1, rejected.get());
        Integer activeDriverRentals = jdbcTemplate.queryForObject(
                "select count(*) from rental_test.rentals where driver_id = 'd-single' and active = true", Integer.class);
        assertEquals(1, activeDriverRentals);
    }
}
