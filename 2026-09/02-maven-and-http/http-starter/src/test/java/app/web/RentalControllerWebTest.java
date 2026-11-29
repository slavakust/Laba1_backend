package app.web;

import app.exception.ConflictException;
import app.exception.NotFoundException;
import app.model.CarStatus;
import app.model.CarType;
import app.service.RentalService;
import app.web.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
        controllers = {CarController.class, DriverController.class, RentalController.class, PingController.class, ApiErrors.class},
        properties = "app.seed=false"
)
public class RentalControllerWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RentalService rentalService;

    @Test
    void testCreateCarWithSpaceInIdRejectedBeforeServiceCall() throws Exception {
        mockMvc.perform(post("/cars")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"car 123\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"A111AA\",\"productionYear\":2021,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(rentalService);
    }

    @Test
    void testCreateDriverWithSpaceInIdRejectedBeforeServiceCall() throws Exception {
        mockMvc.perform(post("/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"drv 123\",\"name\":\"Bob\",\"email\":\"bob@test.com\",\"age\":25,\"experience\":2,\"hasDeposit\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(rentalService);
    }

    @Test
    void testCreateCarReturns201AndLocationHeader() throws Exception {
        CarResponse response = new CarResponse(
                "c-1", "Kia", "Rio", "A111AA", 2021, 100.0,
                CarStatus.AVAILABLE, CarType.ECONOMY, 18, 0, false, 15.0, 20.0, 5.0, null, null
        );
        when(rentalService.createCar("c-1", "Kia", "Rio", "A111AA", 2021, 100.0, CarType.ECONOMY))
                .thenReturn(response);

        mockMvc.perform(post("/cars")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"c-1\",\"brand\":\"Kia\",\"model\":\"Rio\",\"plateNumber\":\"A111AA\",\"productionYear\":2021,\"mileage\":100.0,\"type\":\"ECONOMY\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/cars/c-1"))
                .andExpect(jsonPath("$.id").value("c-1"));
    }

    @Test
    void testCreateRentalReturns201AndLocationHeader() throws Exception {
        RentalResponse response = new RentalResponse(
                "r-1", true, null, null, null, Instant.now(), null,
                new CarSummary("c-1", "Kia", "Rio", "A111AA", CarType.ECONOMY, CarStatus.RENTED),
                new DriverSummary("d-1", "Alice", "alice@test.com", 22, 2, false)
        );
        when(rentalService.createRental("r-1", "c-1", "d-1")).thenReturn(response);

        mockMvc.perform(post("/rentals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"r-1\",\"carId\":\"c-1\",\"driverId\":\"d-1\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/rentals/r-1"))
                .andExpect(jsonPath("$.id").value("r-1"));
    }

    @Test
    void testInvalidBooleanAndEnumQueryParamsReturn400() throws Exception {
        mockMvc.perform(get("/drivers?hasDeposit=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/cars?type=COMFORT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/rentals?active=maybe"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(rentalService);
    }

    @Test
    void testNotFoundAndConflictAndOptimisticLockErrorMappings() throws Exception {
        when(rentalService.getCar("missing")).thenThrow(new NotFoundException("Car missing not found"));
        mockMvc.perform(get("/cars/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        doThrow(new ConflictException("Cannot delete car with rental history"))
                .when(rentalService).deleteCar("c-1");
        mockMvc.perform(delete("/cars/c-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        doThrow(new OptimisticLockingFailureException("stale version"))
                .when(rentalService).deleteCar("c-stale");
        mockMvc.perform(delete("/cars/c-stale"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        when(rentalService.listCars(any(), any(), any(), any())).thenReturn(List.of());
        mockMvc.perform(get("/cars"))
                .andExpect(status().isOk());
    }
}
