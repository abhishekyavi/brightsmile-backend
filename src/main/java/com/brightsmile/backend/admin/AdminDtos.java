package com.brightsmile.backend.admin;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public final class AdminDtos {

    private AdminDtos() {
    }

    public record OnboardClinicRequest(
            @NotBlank @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,62}$",
                    message = "slug must be 2-63 lowercase letters, digits, or hyphens") String slug,
            @NotBlank String name,
            String appName,
            String bookingPrefix,
            String patientPrefix,
            String primaryColor,
            String timezone,
            String currency,
            @NotNull @Valid ClinicLocationInput clinic,
            @Valid List<ServiceInput> services,
            @Valid ClinicOwnerDoctorInput ownerDoctor) {
    }

    public record ClinicLocationInput(
            @NotBlank String name,
            @NotBlank String addressLine,
            @NotBlank String city,
            String pincode,
            String phone,
            BigDecimal latitude,
            BigDecimal longitude,
            @Valid List<ClinicHoursInput> hours,
            List<@NotBlank String> chairs) {
    }

    public record ClinicHoursInput(
            @Min(1) @Max(7) int weekday,
            @NotNull LocalTime opensAt,
            @NotNull LocalTime closesAt) {
    }

    public record ServiceInput(
            @NotBlank String code,
            @NotBlank String name,
            String category,
            String description,
            @Positive int durationMinutes,
            @PositiveOrZero long pricePaise,
            @Positive Integer defaultSittings,
            Integer sortOrder) {
    }

    public record ClinicOwnerDoctorInput(
            @NotBlank String displayName,
            String phone,
            String email,
            String calendarColor,
            String qualifications,
            String specialty,
            String registrationNumber,
            @PositiveOrZero Integer experienceYears,
            String bio,
            String photoUrl,
            @Valid List<AvailabilityInput> availability) {
    }

    public record OnboardDoctorRequest(
            @NotNull UUID organizationId,
            @NotBlank String displayName,
            String doctorType,
            UUID supervisorDoctorId,
            String phone,
            String email,
            String staffRole,
            String calendarColor,
            String qualifications,
            String specialty,
            String registrationNumber,
            @PositiveOrZero Integer experienceYears,
            String bio,
            String photoUrl,
            @Valid List<AvailabilityInput> availability,
            @Valid List<DoctorServiceInput> services) {
    }

    public record AvailabilityInput(
            UUID clinicId,
            UUID chairId,
            @Min(1) @Max(7) int weekday,
            @NotNull LocalTime startsAt,
            @NotNull LocalTime endsAt,
            @Positive Integer slotMinutes,
            LocalDate validFrom) {
    }

    public record DoctorServiceInput(
            @NotNull UUID serviceId,
            @PositiveOrZero Long pricePaise,
            @Positive Integer durationMinutes) {
    }

    public record ChairRef(UUID id, String name) {
    }

    public record ServiceRef(UUID id, String code, String name) {
    }

    public record OnboardClinicResponse(
            UUID organizationId,
            String slug,
            String name,
            UUID clinicId,
            List<ChairRef> chairs,
            List<ServiceRef> services,
            OnboardDoctorResponse doctor) {
    }

    public record AddClinicLocationResponse(
            UUID organizationId,
            UUID clinicId,
            String name,
            List<ChairRef> chairs) {
    }

    public record OnboardDoctorResponse(
            UUID doctorId,
            UUID organizationId,
            UUID staffUserId,
            String displayName,
            String doctorType,
            String staffRole,
            boolean isActive,
            List<UUID> availabilityIds) {
    }

    public record DeactivateDoctorResponse(
            UUID doctorId,
            UUID organizationId,
            boolean isActive,
            int availabilityClosed,
            boolean membershipRevoked) {
    }
}
