package com.brightsmile.backend.appointment;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.brightsmile.backend.appointment.AppointmentDtos.AppointmentView;
import com.brightsmile.backend.appointment.AppointmentDtos.BookRequest;
import com.brightsmile.backend.appointment.AppointmentDtos.CancelRequest;
import com.brightsmile.backend.appointment.AppointmentDtos.RescheduleRequest;
import com.brightsmile.backend.common.config.OpenApiConfig;
import com.brightsmile.backend.common.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clinics/{slug}/me/appointments")
@Tag(name = "4. My appointments")
@SecurityRequirement(name = OpenApiConfig.BEARER)
public class MeAppointmentController {

    private final AppointmentService appointmentService;

    public MeAppointmentController(AppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Book an appointment (409 if the slot was just taken)")
    public AppointmentView book(@PathVariable String slug, @AuthenticationPrincipal UUID accountId,
            @Valid @RequestBody BookRequest body) {
        return appointmentService.book(accountId, body);
    }

    @GetMapping
    @Operation(summary = "My bookings: scope=upcoming (soonest first) or past (most recent first)")
    public List<AppointmentView> list(@PathVariable String slug, @AuthenticationPrincipal UUID accountId,
            @RequestParam(defaultValue = "upcoming") String scope) {
        AppointmentService.Scope parsed;
        try {
            parsed = AppointmentService.Scope.valueOf(scope.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("scope must be upcoming or past");
        }
        return appointmentService.list(accountId, parsed);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Booking detail, including the clinic address")
    public AppointmentView get(@PathVariable String slug, @AuthenticationPrincipal UUID accountId,
            @PathVariable UUID id) {
        return appointmentService.get(accountId, id);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel an upcoming booking; the slot becomes free again")
    public AppointmentView cancel(@PathVariable String slug, @AuthenticationPrincipal UUID accountId,
            @PathVariable UUID id, @Valid @RequestBody(required = false) CancelRequest body) {
        return appointmentService.cancel(accountId, id, body == null ? null : body.reason());
    }

    @PostMapping("/{id}/reschedule")
    @Operation(summary = "Move a booking to a new time; 409 and no change if the new time is taken")
    public AppointmentView reschedule(@PathVariable String slug, @AuthenticationPrincipal UUID accountId,
            @PathVariable UUID id, @Valid @RequestBody RescheduleRequest body) {
        return appointmentService.reschedule(accountId, id, body.startsAt(), body.doctorId(), body.clinicId());
    }
}
