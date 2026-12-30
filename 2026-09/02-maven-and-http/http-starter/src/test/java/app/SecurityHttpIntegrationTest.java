package app;

import app.model.Role;
import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import app.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
public class SecurityHttpIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthService authService;

    @Autowired
    private CarRepository carRepository;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private RentalRepository rentalRepository;

    @BeforeEach
    void setupIsolatedSchema() {
        cleanEphemeralSchemaTables();
        authService.createUser("usr-admin", "admin", "AdminPass123!", Role.ADMIN);
    }

    @Test
    void testRealHttpBasicAuthDepositProtectionOwnerAssignmentAndSwapCar() throws Exception {
        mockMvc.perform(get("/cars"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("Basic")))
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/cars").with(httpBasic("admin", "wrongpass")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("Basic")))
                .andExpect(jsonPath("$.status").value(401));

        MvcResult regAlice = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"u-http-alice\",\"username\":\"httpalice\",\"password\":\"secret123\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"))
                .andReturn();
        String aliceLocation = regAlice.getResponse().getHeader("Location");

        mockMvc.perform(get(aliceLocation).with(httpBasic("httpalice", "secret123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("httpalice"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"u-http-bob\",\"username\":\"httpbob\",\"password\":\"secret123\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get(aliceLocation).with(httpBasic("httpbob", "secret123")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/auth/users").with(httpBasic("httpalice", "secret123")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/auth/users").with(httpBasic("admin", "AdminPass123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        mockMvc.perform(post("/cars").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-forbid\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"F111FF\",\"productionYear\":2022,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertFalse(carRepository.existsById("c-forbid"));

        mockMvc.perform(post("/cars").with(httpBasic("admin", "AdminPass123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-http-eco\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"H111HH\",\"productionYear\":2022,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/cars").with(httpBasic("admin", "AdminPass123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-http-prem\",\"brand\":\"Porsche\",\"model\":\"Panamera\",\"plateNumber\":\"P999PP\",\"productionYear\":2024,\"mileage\":1000.0,\"type\":\"PREMIUM\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/drivers").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"d-http-esc\",\"name\":\"Alice\",\"email\":\"esc@test.com\",\"age\":25,\"experience\":3,\"hasDeposit\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertFalse(driverRepository.existsById("d-http-esc"));

        mockMvc.perform(post("/drivers").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"d-http-alice\",\"name\":\"Alice\",\"email\":\"httpalice@test.com\",\"age\":25,\"experience\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasDeposit").value(false));

        mockMvc.perform(put("/drivers/d-http-alice").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasDeposit\":true}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/drivers/d-http-alice/deposit").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasDeposit\":true}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/drivers/d-http-alice").with(httpBasic("httpbob", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hacked\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertEquals("Alice", driverRepository.findById("d-http-alice").orElseThrow().getName());

        mockMvc.perform(post("/rentals").with(httpBasic("httpbob", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"r-forbid\",\"carId\":\"c-http-eco\",\"driverId\":\"d-http-alice\"}"))
                .andExpect(status().isForbidden());
        assertEquals(0, rentalRepository.count());

        mockMvc.perform(post("/rentals").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"r-http-1\",\"carId\":\"c-http-eco\",\"driverId\":\"d-http-alice\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/rentals/r-http-1/swap-car").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newCarId\":\"c-http-prem\"}"))
                .andExpect(status().isUnprocessableEntity());

        assertEquals("RENTED", jdbcTemplate.queryForObject(
                "select status from " + TEST_SCHEMA + ".cars where id = 'c-http-eco'", String.class));
        assertEquals("AVAILABLE", jdbcTemplate.queryForObject(
                "select status from " + TEST_SCHEMA + ".cars where id = 'c-http-prem'", String.class));

        mockMvc.perform(post("/rentals/r-http-1/return").with(httpBasic("httpbob", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hours\":1,\"distance\":10.0}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/rentals/r-http-1/return").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hours\":1,\"distance\":10.0}"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/drivers/d-http-alice/deposit").with(httpBasic("admin", "AdminPass123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasDeposit\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasDeposit").value(true));

        mockMvc.perform(post("/rentals").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"r-http-2\",\"carId\":\"c-http-eco\",\"driverId\":\"d-http-alice\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/rentals/r-http-2/swap-car").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newCarId\":\"c-http-prem\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.car.id").value("c-http-prem"));

        jdbcTemplate.execute(
                "insert into " + TEST_SCHEMA + ".drivers (id, name, email, age, experience, has_deposit, rental_count, owner_id) " +
                        "values ('d-http-leg', 'Legacy', 'http-leg@test.com', 30, 5, false, 0, null)");

        mockMvc.perform(put("/drivers/d-http-leg/owner").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"u-http-alice\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/drivers/d-http-leg/owner").with(httpBasic("admin", "AdminPass123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"u-http-alice\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value("u-http-alice"));

        mockMvc.perform(get("/cars?minYear=1800").with(httpBasic("httpalice", "secret123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }
}
