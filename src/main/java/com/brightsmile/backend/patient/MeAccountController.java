package com.brightsmile.backend.patient;

import java.util.UUID;

import com.brightsmile.backend.common.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clinics/{slug}/me/account")
@Tag(name = "3. My patient profiles")
@SecurityRequirement(name = OpenApiConfig.BEARER)
public class MeAccountController {

    private final PatientService patientService;

    public MeAccountController(PatientService patientService) {
        this.patientService = patientService;
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete the signed-in patient's account and anonymize clinic profile data")
    public void deleteAccount(@PathVariable String slug, @AuthenticationPrincipal UUID accountId) {
        patientService.deleteAccount(accountId);
    }
}
