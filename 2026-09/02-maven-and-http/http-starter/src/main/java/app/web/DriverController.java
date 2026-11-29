package app.web;

import app.service.RentalService;
import app.web.dto.CreateDriverRequest;
import app.web.dto.DriverResponse;
import app.web.dto.UpdateDriverRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@Validated
@RestController
@RequestMapping("/drivers")
public class DriverController {
    private final RentalService rentalService;

    public DriverController(RentalService rentalService) {
        this.rentalService = rentalService;
    }

    @GetMapping
    public List<DriverResponse> list(
            @RequestParam(required = false) @Min(18) Integer minAge,
            @RequestParam(required = false) Boolean hasCar,
            @RequestParam(required = false) Boolean hasDeposit
    ) {
        return rentalService.listDrivers(minAge, hasCar, hasDeposit);
    }

    @GetMapping("/{id}")
    public DriverResponse get(@PathVariable String id) {
        return rentalService.getDriver(id);
    }

    @PostMapping
    public ResponseEntity<DriverResponse> create(@Valid @RequestBody CreateDriverRequest req) {
        DriverResponse driver = rentalService.createDriver(
                req.id(), req.name(), req.email(), req.age(),
                req.experience(), req.hasDeposit()
        );
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(driver.id())
                .toUri();
        return ResponseEntity.created(location).body(driver);
    }

    @PutMapping("/{id}")
    public DriverResponse update(@PathVariable String id, @Valid @RequestBody UpdateDriverRequest req) {
        return rentalService.updateDriver(
                id, req.name(), req.email(), req.age(),
                req.experience(), req.hasDeposit()
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        rentalService.deleteDriver(id);
        return ResponseEntity.noContent().build();
    }
}
