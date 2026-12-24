package com.brightsmile.backend.staff;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class StaffDtos {

    private StaffDtos() {
    }

    public record StaffClinicRef(String slug, String name) {
    }

    public record StaffLoginResponse(
            String token,
            String tokenType,
            Instant expiresAt,
            UUID staffUserId,
            String fullName,
            String role,
            UUID doctorId,
            StaffClinicRef clinic) {
    }

    public record StaffDoctorProfile(
            UUID id,
            String displayName,
            String qualifications,
            String specialty,
            String doctorType) {
    }

    public record StaffClinicDetail(
            String slug,
            String name,
            String bookingPrefix,
            String timezone) {
    }

    public record StaffMeResponse(
            UUID staffUserId,
            String fullName,
            String phone,
            String role,
            StaffDoctorProfile doctor,
            StaffClinicDetail clinic) {
    }

    public record StaffServiceRef(String code, String name, int durationMinutes) {
    }

    public record StaffDoctorRef(UUID id, String name) {
    }

    public record StaffPatientRef(
            UUID id,
            String name,
            String phone,
            String gender,
            LocalDate dateOfBirth,
            List<String> alerts) {
    }

    public record StaffClinicLocationRef(UUID id, String name, String city) {
    }

    public record StaffAppointmentView(
            UUID id,
            String bookingCode,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            String status,
            String visitType,
            String source,
            String concern,
            StaffServiceRef service,
            StaffDoctorRef doctor,
            StaffPatientRef patient,
            StaffClinicLocationRef clinic,
            boolean isFirstVisit) {
    }

    public record RecentVisitRef(
            UUID id,
            String bookingCode,
            OffsetDateTime startsAt,
            String status,
            String serviceName,
            String doctorName) {
    }

    public record StaffAppointmentDetailView(
            UUID id,
            String bookingCode,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            String status,
            String visitType,
            String source,
            String concern,
            StaffServiceRef service,
            StaffDoctorRef doctor,
            StaffPatientRef patient,
            StaffClinicLocationRef clinic,
            boolean isFirstVisit,
            List<RecentVisitRef> recentVisits) {
    }

    public record StatusUpdateRequest(
            @NotBlank(message = "status is required")
            @Pattern(regexp = "scheduled|checked_in|in_chair|completed|no_show|cancelled",
                    message = "status must be one of scheduled, checked_in, in_chair, completed, no_show, cancelled")
            String status,
            @Size(max = 300, message = "Reason is too long") String reason) {
    }
}
