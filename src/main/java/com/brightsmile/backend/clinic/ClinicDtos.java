package com.brightsmile.backend.clinic;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class ClinicDtos {

    private ClinicDtos() {
    }

    public record ClinicInfo(String slug, String name, String appName, String timezone, String currency,
            List<Location> locations) {
    }

    public record Location(UUID id, String name, String addressLine, String city, String pincode, String phone,
            BigDecimal latitude, BigDecimal longitude, List<OpeningHours> hours, List<Closure> upcomingClosures) {
    }

    public record OpeningHours(int weekday, String day, LocalTime opensAt, LocalTime closesAt) {
    }

    public record Closure(LocalDate date, String reason) {
    }

    public record ServiceView(UUID id, String code, String name, String category, String description,
            int durationMinutes, long pricePaise, String priceRupees, int defaultSittings) {
    }

    public record DoctorView(UUID id, String displayName, String doctorType, String qualifications, String specialty,
            Integer experienceYears, String bio, String photoUrl) {
    }

    public record SlotsResponse(LocalDate date, UUID serviceId, int durationMinutes, int totalAvailable,
            List<SlotGroup> groups) {
    }

    public record SlotGroup(String name, List<SlotView> slots) {
    }

    public record SlotView(OffsetDateTime startsAt, OffsetDateTime endsAt, String label, UUID doctorId,
            String doctorName, UUID chairId, UUID clinicId, String clinicName) {
    }
}
