package com.brightsmile.backend.patient;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class PatientDtos {

    private PatientDtos() {
    }

    public record CreatePatientRequest(
            @NotBlank(message = "Full name is required") @Size(max = 120, message = "Full name is too long") String fullName,
            @Past(message = "Date of birth must be in the past") LocalDate dateOfBirth,
            @Pattern(regexp = "(?i)female|male|other|undisclosed", message = "Gender must be female, male, other or undisclosed") String gender,
            @Email(message = "Enter a valid email address") @Size(max = 200) String email) {
    }

    public record PatientView(UUID id, String patientCode, String fullName, String phone, String email,
            LocalDate dateOfBirth, String gender, OffsetDateTime patientSince) {
    }
}
