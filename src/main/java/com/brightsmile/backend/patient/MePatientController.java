package com.brightsmile.backend.patient;

import java.util.List;
import java.util.UUID;

import com.brightsmile.backend.common.config.OpenApiConfig;
import com.brightsmile.backend.patient.PatientDtos.CreatePatientRequest;
import com.brightsmile.backend.patient.PatientDtos.PatientView;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clinics/{slug}/me/patients")
@Tag(name = "3. My patient profiles")
@SecurityRequirement(name = OpenApiConfig.BEARER)
public class MePatientController {

    private final PatientService patientService;

    public MePatientController(PatientService patientService) {
        this.patientService = patientService;
    }

    @GetMapping
    @Operation(summary = "Patient profiles on this account at this clinic (self and family)")
    public List<PatientView> list(@PathVariable String slug, @AuthenticationPrincipal UUID accountId) {
        return patientService.list(accountId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a patient profile at this clinic")
    public PatientView create(@PathVariable String slug, @AuthenticationPrincipal UUID accountId,
            @Valid @RequestBody CreatePatientRequest body) {
        return patientService.create(accountId, body);
    }
}
