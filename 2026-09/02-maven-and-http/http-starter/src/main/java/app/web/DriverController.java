package app.web;

import app.security.UserPrincipal;
import app.service.DriverService;
import app.web.dto.AssignOwnerRequest;
import app.web.dto.CreateDriverRequest;
import app.web.dto.DriverResponse;
import app.web.dto.UpdateDepositRequest;
import app.web.dto.UpdateDriverRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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
    private final DriverService driverService;

    public DriverController(DriverService driverService) {
        this.driverService = driverService;
    }

    @GetMapping
    public List<DriverResponse> list(
            @RequestParam(required = false) @Min(18) Integer minAge,
            @RequestParam(required = false) Boolean hasCar,
            @RequestParam(required = false) Boolean hasDeposit,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return driverService.listDrivers(minAge, hasCar, hasDeposit, principal.toCurrentUser());
    }

    @GetMapping("/{id}")
    public DriverResponse get(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        return driverService.getDriver(id, principal.toCurrentUser());
    }

    @PostMapping
    public ResponseEntity<DriverResponse> create(
            @Valid @RequestBody CreateDriverRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        DriverResponse driver = driverService.createDriver(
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
        return driverService.updateDriver(
                id, req.name(), req.email(), req.age(),
                req.experience(), req.hasDeposit(), principal.toCurrentUser()
        );
    }

    @PutMapping("/{id}/deposit")
    @PreAuthorize("hasRole('ADMIN')")
    public DriverResponse updateDeposit(
            @PathVariable String id,
            @Valid @RequestBody UpdateDepositRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return driverService.updateDeposit(id, req.hasDeposit(), principal.toCurrentUser());
    }

    @PutMapping("/{id}/owner")
    @PreAuthorize("hasRole('ADMIN')")
    public DriverResponse assignOwner(
            @PathVariable String id,
            @Valid @RequestBody AssignOwnerRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return driverService.assignOwner(id, req.userId(), principal.toCurrentUser());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        driverService.deleteDriver(id, principal.toCurrentUser());
        return ResponseEntity.noContent().build();
    }
}
