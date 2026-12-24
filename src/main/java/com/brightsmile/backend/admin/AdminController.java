package com.brightsmile.backend.admin;

import java.util.UUID;

import com.brightsmile.backend.admin.AdminDtos.AddClinicLocationResponse;
import com.brightsmile.backend.admin.AdminDtos.ClinicLocationInput;
import com.brightsmile.backend.admin.AdminDtos.DeactivateDoctorResponse;
import com.brightsmile.backend.admin.AdminDtos.OnboardClinicRequest;
import com.brightsmile.backend.admin.AdminDtos.OnboardClinicResponse;
import com.brightsmile.backend.admin.AdminDtos.OnboardDoctorRequest;
import com.brightsmile.backend.admin.AdminDtos.OnboardDoctorResponse;
import com.brightsmile.backend.common.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin")
@SecurityRequirement(name = OpenApiConfig.ADMIN_KEY)
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @PostMapping("/clinics")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Onboard a new clinic (organization, location, hours, chairs, services, and optional owner doctor)")
    public OnboardClinicResponse onboardClinic(@Valid @RequestBody OnboardClinicRequest request) {
        return adminService.onboardClinic(request);
    }

    @PostMapping("/organizations/{organizationId}/locations")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add an additional clinic branch location to an existing organization (requires multi_branch feature)")
    public AddClinicLocationResponse addClinicLocation(
            @PathVariable UUID organizationId,
            @Valid @RequestBody ClinicLocationInput request) {
        return adminService.addClinicLocation(organizationId, request);
    }

    @PostMapping("/doctors")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Onboard a doctor into an existing clinic organization")
    public OnboardDoctorResponse onboardDoctor(@Valid @RequestBody OnboardDoctorRequest request) {
        return adminService.onboardDoctor(request);
    }

    @PostMapping("/doctors/{doctorId}/deactivate")
    @Operation(summary = "Deactivate a doctor, close open availability, and revoke DoctorsApp membership")
    public DeactivateDoctorResponse deactivateDoctor(
            @PathVariable UUID doctorId,
            @RequestParam UUID organizationId) {
        return adminService.deactivateDoctor(organizationId, doctorId);
    }

    @DeleteMapping("/doctors/{doctorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Hard-delete a doctor with no clinical history or supervised doctors")
    public void deleteDoctor(
            @PathVariable UUID doctorId,
            @RequestParam UUID organizationId) {
        adminService.deleteDoctor(organizationId, doctorId);
    }
}
