package app.web;

import app.security.UserPrincipal;
import app.service.RentalService;
import app.web.dto.CreateRentalRequest;
import app.web.dto.RentalResponse;
import app.web.dto.ReturnRequest;
import app.web.dto.ReturnResponse;
import app.web.dto.SwapCarRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/rentals")
public class RentalController {
    private final RentalService rentalService;

    public RentalController(RentalService rentalService) {
        this.rentalService = rentalService;
    }

    @GetMapping
    public List<RentalResponse> list(
            @RequestParam(required = false) Boolean active,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return rentalService.listRentals(active, principal.toCurrentUser());
    }

    @GetMapping("/{id}")
    public RentalResponse get(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        return rentalService.getRental(id, principal.toCurrentUser());
    }

    @PostMapping
    public ResponseEntity<RentalResponse> create(
            @Valid @RequestBody CreateRentalRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        RentalResponse rental = rentalService.createRental(req.id(), req.carId(), req.driverId(), principal.toCurrentUser());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(rental.id())
                .toUri();
        return ResponseEntity.created(location).body(rental);
    }

    @PostMapping("/{id}/swap-car")
    public RentalResponse swapCar(
            @PathVariable String id,
            @Valid @RequestBody SwapCarRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return rentalService.swapCar(id, req.newCarId(), principal.toCurrentUser());
    }

    @PostMapping("/{id}/return")
    public ReturnResponse returnRental(
            @PathVariable String id,
            @Valid @RequestBody(required = false) ReturnRequest req,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        Long hours = req != null ? req.hours() : null;
        Double distance = req != null ? req.distance() : null;
        return rentalService.returnRentalById(id, hours, distance, principal.toCurrentUser());
    }
}
