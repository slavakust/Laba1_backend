package app.web;

import app.security.UserPrincipal;
import app.service.RentalService;
import app.web.dto.CreateDriverRequest;
import app.web.dto.DriverResponse;
import app.web.dto.UpdateDriverRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
            @RequestParam(required = false) Boolean hasDeposit,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return rentalService.listDrivers(minAge, hasCar, hasDeposit, principal.toCurrentUser());
    }

    @GetMapping("/{id}")
    public DriverResponse get(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        return rentalService.getDriver(id, principal.toCurrentUser());
    }

    @PostMapping
    public ResponseEntity<DriverResponse> create(
            @Valid @RequestBody CreateDriverRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        DriverResponse driver = rentalService.createDriver(
                req.id(), req.name(), req.email(), req.age(),
                req.experience(), req.hasDeposit(), principal.toCurrentUser()
        );
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(driver.id())
                .toUri();
        return ResponseEntity.created(location).body(driver);
    }

    @PutMapping("/{id}")
    public DriverResponse update(
            @PathVariable String id,
            @Valid @RequestBody UpdateDriverRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return rentalService.updateDriver(
                id, req.name(), req.email(), req.age(),
                req.experience(), req.hasDeposit(), principal.toCurrentUser()
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        rentalService.deleteDriver(id, principal.toCurrentUser());
        return ResponseEntity.noContent().build();
    }
}
