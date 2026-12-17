package com.brightsmile.backend.staff;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.brightsmile.backend.common.config.OpenApiConfig;
import com.brightsmile.backend.common.security.StaffPrincipal;
import com.brightsmile.backend.staff.StaffDtos.StaffAppointmentDetailView;
import com.brightsmile.backend.staff.StaffDtos.StaffAppointmentView;
import com.brightsmile.backend.staff.StaffDtos.StaffMeResponse;
import com.brightsmile.backend.staff.StaffDtos.StatusUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clinics/{slug}/staff")
@SecurityRequirement(name = OpenApiConfig.BEARER)
@Tag(name = "6. Staff practice")
public class StaffController {

    private final StaffService staffService;

    public StaffController(StaffService staffService) {
        this.staffService = staffService;
    }

    @GetMapping("/me")
    @Operation(summary = "Signed-in staff profile, role, linked doctor and clinic metadata")
    public StaffMeResponse me(@PathVariable String slug, @AuthenticationPrincipal StaffPrincipal principal) {
        return staffService.me(principal);
    }

    @GetMapping("/appointments")
    @Operation(summary = "List clinic appointments in a date range (max 62 days, sorted by startsAt)")
    public List<StaffAppointmentView> listAppointments(
            @PathVariable String slug,
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID doctorId) {
        return staffService.listAppointments(principal, from, to, doctorId);
    }

    @GetMapping("/appointments/{id}")
    @Operation(summary = "Appointment detail with the patient's last 3 visits at this clinic")
    public StaffAppointmentDetailView getAppointment(
            @PathVariable String slug,
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable UUID id) {
        return staffService.getAppointment(principal, id);
    }

    @PostMapping("/appointments/{id}/status")
    @Operation(summary = "Transition an appointment's status and record an audit event")
    public StaffAppointmentView updateStatus(
            @PathVariable String slug,
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody StatusUpdateRequest body) {
        return staffService.updateStatus(principal, id, body.status(), body.reason());
    }
}
