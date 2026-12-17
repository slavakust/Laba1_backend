package app;

import app.repository.CarRepository;
import app.repository.DriverRepository;
import app.repository.RentalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
@SpringBootTest(properties = "app.seed=false")
@AutoConfigureMockMvc
public class SecurityHttpIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CarRepository carRepository;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private RentalRepository rentalRepository;

    @BeforeEach
    void cleanTestSchemaTables() {
        String currentSchema = jdbcTemplate.queryForObject("select current_schema()", String.class);
        assertEquals("rental_test", currentSchema);
        jdbcTemplate.execute("truncate table rental_test.rentals, rental_test.cars, rental_test.drivers cascade");
        jdbcTemplate.execute("delete from rental_test.users where id not in ('usr-admin', 'usr-legacy')");
    }

    @Test
    void testRealHttpBasicAuthRegistrationAndRoleIsolationAgainstPostgres() throws Exception {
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

        mockMvc.perform(get("/auth/users").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));

        mockMvc.perform(post("/cars").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-forbid\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"F111FF\",\"productionYear\":2022,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertFalse(carRepository.existsById("c-forbid"));

        mockMvc.perform(post("/cars").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-http-1\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"H111HH\",\"productionYear\":2022,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/drivers").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"d-http-alice\",\"name\":\"Alice\",\"email\":\"httpalice@test.com\",\"age\":25,\"experience\":3,\"hasDeposit\":true}"))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/drivers/d-http-alice").with(httpBasic("httpbob", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hacked\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertEquals("Alice", driverRepository.findById("d-http-alice").orElseThrow().getName());

        mockMvc.perform(post("/cars/c-http-1/rent").with(httpBasic("httpbob", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"driverId\":\"d-http-alice\"}"))
                .andExpect(status().isForbidden());
        assertEquals(0, rentalRepository.count());

        mockMvc.perform(post("/cars/c-http-1/rent").with(httpBasic("httpalice", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"driverId\":\"d-http-alice\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/cars/c-http-1/return").with(httpBasic("httpbob", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hours\":1,\"distance\":10.0}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/cars?minYear=1800").with(httpBasic("httpalice", "secret123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }
}
