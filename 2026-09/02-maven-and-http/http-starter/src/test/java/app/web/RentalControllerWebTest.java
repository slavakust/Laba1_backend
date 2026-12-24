package app.web;

import app.exception.ConflictException;
import app.exception.ForbiddenException;
import app.exception.NotFoundException;
import app.exception.ValidationException;
import app.model.CarStatus;
import app.model.CarType;
import app.model.Role;
import app.model.UserAccount;
import app.security.DatabaseUserDetailsService;
import app.security.SecurityConfig;
import app.security.UserPrincipal;
import app.service.AuthService;
import app.service.CarService;
import app.service.DriverService;
import app.service.RentalService;
import app.web.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
        controllers = {AuthController.class, CarController.class, DriverController.class, RentalController.class, PingController.class, ApiErrors.class}
)
@Import(SecurityConfig.class)
public class RentalControllerWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CarService carService;

    @MockitoBean
    private DriverService driverService;

    @MockitoBean
    private RentalService rentalService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private DatabaseUserDetailsService userDetailsService;

    private static UserPrincipal alicePrincipal() {
        return new UserPrincipal(new UserAccount("usr-alice", "alice", "hash", Role.USER));
    }

    private static UserPrincipal adminPrincipal() {
        return new UserPrincipal(new UserAccount("usr-admin", "admin", "hash", Role.ADMIN));
    }

    @Test
    void testPublicEndpointsAndUnauthenticated401() throws Exception {
        mockMvc.perform(get("/ping"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/cars"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Rental API\""))
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(carService, driverService, rentalService);
    }

    @Test
    void testRegisterUserPublicAndMeAndAdminUsersEndpoint() throws Exception {
        when(authService.register("usr-1", "charlie", "secret123"))
                .thenReturn(new UserResponse("usr-1", "charlie", Role.USER));

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"usr-1\",\"username\":\"charlie\",\"password\":\"secret123\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/auth/users/usr-1"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/auth/me").with(user(alicePrincipal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/auth/users").with(user(alicePrincipal())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        when(authService.listUsers()).thenReturn(List.of(new UserResponse("usr-alice", "alice", Role.USER)));
        mockMvc.perform(get("/auth/users").with(user(adminPrincipal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("alice"));
    }

    @Test
    void testCarManagementAndDriverAdminEndpointsRestrictedToAdmin() throws Exception {
        mockMvc.perform(post("/cars").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-1\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"A111AA\",\"productionYear\":2021,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/cars/c-1").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"model\":\"Rio X\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(delete("/cars/c-1").with(user(alicePrincipal())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/drivers/d-1/deposit").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasDeposit\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/drivers/d-1/owner").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"usr-alice\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(carService, driverService, rentalService);
    }

    @Test
    void testAdminDepositAndOwnerEndpointsAndSwapCar() throws Exception {
        DriverResponse updated = new DriverResponse("d-1", "Alice", "alice@test.com", 25, 3, true, 0, "usr-alice", "alice", null, null, List.of());
        when(driverService.updateDeposit(eq("d-1"), eq(true), any())).thenReturn(updated);

        mockMvc.perform(put("/drivers/d-1/deposit").with(user(adminPrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasDeposit\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasDeposit").value(true));

        when(driverService.assignOwner(eq("d-old"), eq("usr-alice"), any())).thenReturn(updated);
        mockMvc.perform(put("/drivers/d-old/owner").with(user(adminPrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"usr-alice\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value("usr-alice"));

        RentalResponse swapped = new RentalResponse(
                "r-1", true, null, null, null, Instant.now(), null,
                new CarSummary("c-2", "Toyota", "Camry", "B222BB", CarType.ECONOMY, CarStatus.RENTED),
                new DriverSummary("d-1", "Alice", "alice@test.com", 25, 3, true)
        );
        when(rentalService.swapCar(eq("r-1"), eq("c-2"), any())).thenReturn(swapped);

        mockMvc.perform(post("/rentals/r-1/swap-car").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newCarId\":\"c-2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.car.id").value("c-2"));
    }

    @Test
    void testCreateCarWithSpaceInIdRejectedBeforeServiceCall() throws Exception {
        mockMvc.perform(post("/cars").with(user(adminPrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"car 123\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"A111AA\",\"productionYear\":2021,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(carService, driverService, rentalService);
    }

    @Test
    void testCreateCarAndRentalReturn201AndLocationHeader() throws Exception {
        CarResponse response = new CarResponse(
                "c-1", "Kia", "Rio", "A111AA", 2021, 100.0,
                CarStatus.AVAILABLE, CarType.ECONOMY, 18, 0, false, 15.0, 20.0, 5.0, null, null
        );
        when(carService.createCar(eq("c-1"), eq("Kia"), eq("Rio"), eq("A111AA"), eq(2021), eq(100.0), eq(CarType.ECONOMY), any()))
                .thenReturn(response);

        mockMvc.perform(post("/cars").with(user(adminPrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-1\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"A111AA\",\"productionYear\":2021,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/cars/c-1"))
                .andExpect(jsonPath("$.id").value("c-1"));

        RentalResponse rentalResponse = new RentalResponse(
                "r-1", true, null, null, null, Instant.now(), null,
                new CarSummary("c-1", "Kia", "Rio", "A111AA", CarType.ECONOMY, CarStatus.RENTED),
                new DriverSummary("d-1", "Alice", "alice@test.com", 22, 2, false)
        );
        when(rentalService.createRental(eq("r-1"), eq("c-1"), eq("d-1"), any())).thenReturn(rentalResponse);

        mockMvc.perform(post("/rentals").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"r-1\",\"carId\":\"c-1\",\"driverId\":\"d-1\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/rentals/r-1"))
                .andExpect(jsonPath("$.id").value("r-1"));
    }

    @Test
    void testInvalidQueryParamsAndExceptionMappings() throws Exception {
        mockMvc.perform(get("/drivers?hasDeposit=abc").with(user(alicePrincipal())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(put("/drivers/d-1/deposit").with(user(adminPrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasDeposit\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/cars?type=COMFORT").with(user(alicePrincipal())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/cars?minYear=1800").with(user(alicePrincipal())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"));

        when(driverService.getDriver(eq("d-bob"), any()))
                .thenThrow(new ForbiddenException("Access denied to another user's resource"));
        mockMvc.perform(get("/drivers/d-bob").with(user(alicePrincipal())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        when(carService.getCar(eq("missing"), any()))
                .thenThrow(new NotFoundException("Car missing not found"));
        mockMvc.perform(get("/cars/missing").with(user(alicePrincipal())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        when(rentalService.swapCar(eq("r-1"), eq("c-prem"), any()))
                .thenThrow(new ValidationException("Deposit required"));
        mockMvc.perform(post("/rentals/r-1/swap-car").with(user(alicePrincipal()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newCarId\":\"c-prem\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));

        doThrow(new ConflictException("Cannot delete car with rental history"))
                .when(carService).deleteCar(eq("c-1"), any());
        mockMvc.perform(delete("/cars/c-1").with(user(adminPrincipal())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        doThrow(new OptimisticLockingFailureException("stale version"))
                .when(carService).deleteCar(eq("c-stale"), any());
        mockMvc.perform(delete("/cars/c-stale").with(user(adminPrincipal())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }
}
