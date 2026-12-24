package com.brightsmile.backend.appointment;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AppointmentDtos {

    private AppointmentDtos() {
    }

    public record BookRequest(
            @NotNull(message = "patientId is required") UUID patientId,
            @NotNull(message = "serviceId is required") UUID serviceId,
            UUID doctorId,
            UUID clinicId,
            @NotNull(message = "startsAt is required") OffsetDateTime startsAt,
            @NotNull(message = "visitType is required") @Pattern(regexp = "first_visit|follow_up", message = "visitType must be first_visit or follow_up") String visitType,
            @Size(max = 500, message = "Concern is too long") String concern) {
    }

    public record CancelRequest(@Size(max = 300, message = "Reason is too long") String reason) {
    }

    public record RescheduleRequest(
            @NotNull(message = "startsAt is required") OffsetDateTime startsAt,
            UUID doctorId,
            UUID clinicId) {
    }

    public record AppointmentView(
            UUID id,
            String bookingCode,
            String status,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            int durationMinutes,
            long pricePaise,
            String priceRupees,
            String visitType,
            String source,
            String concern,
            PatientRef patient,
            ServiceRef service,
            DoctorRef doctor,
            ChairRef chair,
            ClinicRef clinic,
            OffsetDateTime bookedAt,
            OffsetDateTime cancelledAt,
            String cancelReason,
            UUID rescheduledFromId,
            boolean canCancel,
            boolean canReschedule) {
    }

    public record PatientRef(UUID id, String patientCode, String fullName) {
    }

    public record ServiceRef(UUID id, String name, String category) {
    }

    public record DoctorRef(UUID id, String displayName, String qualifications) {
    }

    public record ChairRef(UUID id, String name) {
    }

    public record ClinicRef(UUID id, String name, String addressLine, String city, String pincode, String phone) {
    }
}
