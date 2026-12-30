package app.web;

import app.model.CarStatus;
import app.model.CarType;
import app.security.UserPrincipal;
import app.service.CarService;
import app.service.RentalService;
import app.web.dto.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@Validated
@RestController
@RequestMapping("/cars")
public class CarController {
    private final CarService carService;
    private final RentalService rentalService;

    public CarController(CarService carService, RentalService rentalService) {
        this.carService = carService;
        this.rentalService = rentalService;
    }

    @GetMapping
    public List<CarResponse> list(
            @RequestParam(required = false) CarType type,
            @RequestParam(required = false) CarStatus status,
            @RequestParam(required = false) @Min(1900) Integer minYear,
            @RequestParam(required = false) @Size(max = 100) String model,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return carService.listCars(type, status, minYear, model, principal.toCurrentUser());
    }

    @GetMapping("/{id}")
    public CarResponse get(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        return carService.getCar(id, principal.toCurrentUser());
    }

    @PostMapping
    public ResponseEntity<CarResponse> create(
            @Valid @RequestBody CreateCarRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        CarResponse car = carService.createCar(
                req.id(), req.brand(), req.model(), req.plateNumber(),
                req.productionYear(), req.mileage(), req.type(), principal.toCurrentUser()
        );
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(car.id())
                .toUri();
        return ResponseEntity.created(location).body(car);
    }

    @PutMapping("/{id}")
    public CarResponse update(
            @PathVariable String id,
            @Valid @RequestBody UpdateCarRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return carService.updateCar(
                id, req.brand(), req.model(), req.plateNumber(),
                req.productionYear(), req.mileage(), principal.toCurrentUser()
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        carService.deleteCar(id, principal.toCurrentUser());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/rent")
    public RentResponse rent(
            @PathVariable String id,
            @Valid @RequestBody RentRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return rentalService.rentCar(id, req.driverId(), principal.toCurrentUser());
    }

    @PostMapping("/{id}/return")
    public ReturnResponse returnCar(
            @PathVariable String id,
            @Valid @RequestBody(required = false) ReturnRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        Long hours = req != null ? req.hours() : null;
        Double distance = req != null ? req.distance() : null;
        return rentalService.returnCar(id, hours, distance, principal.toCurrentUser());
    }
}
