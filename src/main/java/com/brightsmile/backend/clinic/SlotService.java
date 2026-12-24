package com.brightsmile.backend.clinic;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.brightsmile.backend.clinic.ClinicDtos.SlotGroup;
import com.brightsmile.backend.clinic.ClinicDtos.SlotView;
import com.brightsmile.backend.clinic.ClinicDtos.SlotsResponse;
import com.brightsmile.backend.common.feature.FeatureService;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Works out free appointment start times from doctor_availability, minus live appointments (doctor or chair),
 * doctor leaves, clinic closures, times outside clinic_hours (including breaks), inactive chairs and times already past.
 */
@Service
public class SlotService {

    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final LocalTime AFTERNOON = LocalTime.NOON;
    private static final LocalTime EVENING = LocalTime.of(17, 0);

    /** A bookable slot with everything needed to create the appointment. */
    public record FreeSlot(ZonedDateTime startsAt, ZonedDateTime endsAt, UUID doctorId, String doctorName,
            UUID clinicId, String clinicName, UUID chairId, int durationMinutes, long pricePaise) {
    }

    private record Session(UUID doctorId, String doctorName, UUID clinicId, String clinicName, UUID chairId,
            LocalTime startsAt, LocalTime endsAt, int slotMinutes, int durationMinutes, long pricePaise) {
    }

    private record SlotKey(UUID clinicId, Instant start) {
    }

    private record Busy(UUID doctorId, UUID chairId, OffsetDateTime startsAt, OffsetDateTime endsAt) {
        boolean overlaps(ZonedDateTime start, ZonedDateTime end) {
            return startsAt.toInstant().isBefore(end.toInstant()) && endsAt.toInstant().isAfter(start.toInstant());
        }
    }

    private record ServiceInfo(int durationMinutes, long pricePaise) {
    }

    private record OpenHours(UUID clinicId, LocalTime opensAt, LocalTime closesAt) {
        boolean covers(UUID clinic, ZonedDateTime start, ZonedDateTime end) {
            return clinicId.equals(clinic) && start.toLocalDate().equals(end.toLocalDate())
                    && !start.toLocalTime().isBefore(opensAt) && !end.toLocalTime().isAfter(closesAt);
        }
    }

    private final JdbcClient jdbc;
    private final Clock clock;
    private final FeatureService featureService;

    public SlotService(JdbcClient jdbc, Clock clock, FeatureService featureService) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.featureService = featureService;
    }

    @Transactional(readOnly = true)
    public SlotsResponse slots(UUID serviceId, LocalDate date, UUID doctorId, UUID clinicId) {
        ServiceInfo service = service(serviceId);
        List<FreeSlot> free = freeSlots(serviceId, service, date, doctorId, clinicId);
        Map<String, List<SlotView>> groups = new LinkedHashMap<>();
        groups.put("Morning", new ArrayList<>());
        groups.put("Afternoon", new ArrayList<>());
        groups.put("Evening", new ArrayList<>());
        for (FreeSlot slot : free) {
            LocalTime time = slot.startsAt().toLocalTime();
            String group = time.isBefore(AFTERNOON) ? "Morning" : time.isBefore(EVENING) ? "Afternoon" : "Evening";
            groups.get(group).add(new SlotView(slot.startsAt().toOffsetDateTime(), slot.endsAt().toOffsetDateTime(),
                    LABEL.format(slot.startsAt()), slot.doctorId(), slot.doctorName(), slot.chairId(),
                    slot.clinicId(), slot.clinicName()));
        }
        List<SlotGroup> result = groups.entrySet().stream().map(e -> new SlotGroup(e.getKey(), e.getValue())).toList();
        return new SlotsResponse(date, serviceId, service.durationMinutes(), free.size(), result);
    }

    /** The free slot starting exactly at startsAt, if there is one. Call inside the booking transaction. */
    public Optional<FreeSlot> findSlot(UUID serviceId, OffsetDateTime startsAt, UUID doctorId, UUID clinicId) {
        ZoneId zone = TenantContext.require().zone();
        LocalDate date = startsAt.atZoneSameInstant(zone).toLocalDate();
        return freeSlots(serviceId, service(serviceId), date, doctorId, clinicId).stream()
                .filter(s -> s.startsAt().toInstant().equals(startsAt.toInstant()))
                .findFirst();
    }

    private ServiceInfo service(UUID serviceId) {
        return jdbc.sql("SELECT duration_minutes, price_paise FROM services WHERE id = :id AND is_active")
                .param("id", serviceId)
                .query((rs, n) -> new ServiceInfo(rs.getInt("duration_minutes"), rs.getLong("price_paise")))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Service not found"));
    }

    private List<FreeSlot> freeSlots(UUID serviceId, ServiceInfo service, LocalDate date, UUID doctorId, UUID clinicId) {
        ZoneId zone = TenantContext.require().zone();
        int weekday = date.getDayOfWeek().getValue();
        List<Session> sessions = sessions(serviceId, service, date, weekday, doctorId, clinicId);
        if (sessions.isEmpty()) {
            return List.of();
        }
        ZonedDateTime dayStart = date.atStartOfDay(zone);
        ZonedDateTime dayEnd = date.plusDays(1).atStartOfDay(zone);
        List<Busy> busy = busy(dayStart, dayEnd);
        List<Busy> leaves = leaves(dayStart, dayEnd);
        List<OpenHours> hours = openHours(weekday);
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);

        Map<SlotKey, FreeSlot> byKey = new LinkedHashMap<>();
        for (Session s : sessions) {
            ZonedDateTime sessionEnd = date.atTime(s.endsAt()).atZone(zone);
            for (ZonedDateTime start = date.atTime(s.startsAt()).atZone(zone);
                    !start.plusMinutes(s.durationMinutes()).isAfter(sessionEnd);
                    start = start.plusMinutes(s.slotMinutes())) {
                ZonedDateTime end = start.plusMinutes(s.durationMinutes());
                ZonedDateTime from = start;
                SlotKey key = new SlotKey(s.clinicId(), start.toInstant());
                if (!start.isAfter(now) || byKey.containsKey(key)
                        || hours.stream().noneMatch(h -> h.covers(s.clinicId(), from, end))) {
                    continue;
                }
                boolean taken = busy.stream().anyMatch(b -> (s.doctorId().equals(b.doctorId())
                        || (s.chairId() != null && s.chairId().equals(b.chairId()))) && b.overlaps(from, end))
                        || leaves.stream().anyMatch(l -> s.doctorId().equals(l.doctorId()) && l.overlaps(from, end));
                if (!taken) {
                    byKey.put(key, new FreeSlot(start, end, s.doctorId(), s.doctorName(),
                            s.clinicId(), s.clinicName(), s.chairId(), s.durationMinutes(), s.pricePaise()));
                }
            }
        }
        return byKey.values().stream()
                .sorted(Comparator.comparing(FreeSlot::startsAt).thenComparing(FreeSlot::clinicName))
                .toList();
    }

    private List<Session> sessions(UUID serviceId, ServiceInfo service, LocalDate date, int weekday, UUID doctorId,
            UUID clinicId) {
        UUID organizationId = TenantContext.require().organizationId();
        UUID effectiveClinicId = clinicId;
        if (!featureService.isEnabled(organizationId, FeatureService.MULTI_BRANCH)) {
            Optional<UUID> primary = featureService.primaryClinicId(organizationId);
            if (primary.isEmpty()) {
                return List.of();
            }
            if (clinicId != null && !clinicId.equals(primary.get())) {
                return List.of();
            }
            effectiveClinicId = primary.get();
        }
        String sql = """
                SELECT da.doctor_id, d.display_name, da.clinic_id, c.name AS clinic_name, da.chair_id,
                       da.starts_at, da.ends_at, da.slot_minutes,
                       COALESCE(ds.duration_minutes, :duration) AS duration_minutes,
                       COALESCE(ds.price_paise, :price) AS price_paise
                FROM doctor_availability da
                JOIN doctors d ON d.id = da.doctor_id AND d.is_active
                JOIN clinics c ON c.id = da.clinic_id AND c.is_active AND c.organization_id = :organizationId
                LEFT JOIN chairs chr ON chr.id = da.chair_id
                LEFT JOIN doctor_services ds ON ds.doctor_id = d.id AND ds.service_id = :serviceId
                WHERE da.weekday = :weekday
                  AND da.valid_from <= :date AND (da.valid_until IS NULL OR da.valid_until >= :date)
                  AND (ds.doctor_id IS NOT NULL OR NOT EXISTS (SELECT 1 FROM doctor_services x WHERE x.doctor_id = d.id))
                  AND (da.chair_id IS NULL OR chr.is_active)
                  AND EXISTS (SELECT 1 FROM clinic_hours ch WHERE ch.clinic_id = da.clinic_id AND ch.weekday = :weekday)
                  AND NOT EXISTS (SELECT 1 FROM clinic_closures cc WHERE cc.clinic_id = da.clinic_id AND cc.closed_on = :date)
                """
                + (doctorId == null ? "" : "  AND d.id = :doctorId\n")
                + (effectiveClinicId == null ? "" : "  AND da.clinic_id = :clinicId\n")
                + """
                ORDER BY CASE d.doctor_type WHEN 'owner' THEN 0 ELSE 1 END, d.display_name, da.starts_at
                """;
        JdbcClient.StatementSpec spec = jdbc.sql(sql)
                .param("organizationId", organizationId)
                .param("duration", service.durationMinutes())
                .param("price", service.pricePaise())
                .param("serviceId", serviceId)
                .param("weekday", weekday)
                .param("date", date);
        if (doctorId != null) {
            spec = spec.param("doctorId", doctorId);
        }
        if (effectiveClinicId != null) {
            spec = spec.param("clinicId", effectiveClinicId);
        }
        return spec.query((rs, n) -> new Session(rs.getObject("doctor_id", UUID.class), rs.getString("display_name"),
                rs.getObject("clinic_id", UUID.class), rs.getString("clinic_name"),
                rs.getObject("chair_id", UUID.class), rs.getObject("starts_at", LocalTime.class),
                rs.getObject("ends_at", LocalTime.class), rs.getInt("slot_minutes"), rs.getInt("duration_minutes"),
                rs.getLong("price_paise")))
                .list();
    }

    /** Opening windows for the weekday, with touching or overlapping rows merged into one window. */
    private List<OpenHours> openHours(int weekday) {
        UUID organizationId = TenantContext.require().organizationId();
        List<OpenHours> rows = jdbc.sql("""
                SELECT ch.clinic_id, ch.opens_at, ch.closes_at
                FROM clinic_hours ch
                JOIN clinics c ON c.id = ch.clinic_id
                WHERE ch.weekday = :weekday AND c.organization_id = :organizationId
                ORDER BY ch.clinic_id, ch.opens_at
                """)
                .param("weekday", weekday)
                .param("organizationId", organizationId)
                .query((rs, n) -> new OpenHours(rs.getObject("clinic_id", UUID.class),
                        rs.getObject("opens_at", LocalTime.class), rs.getObject("closes_at", LocalTime.class)))
                .list();
        List<OpenHours> merged = new ArrayList<>();
        for (OpenHours row : rows) {
            OpenHours last = merged.isEmpty() ? null : merged.getLast();
            if (last != null && last.clinicId().equals(row.clinicId()) && !row.opensAt().isAfter(last.closesAt())) {
                LocalTime closes = row.closesAt().isAfter(last.closesAt()) ? row.closesAt() : last.closesAt();
                merged.set(merged.size() - 1, new OpenHours(last.clinicId(), last.opensAt(), closes));
            } else {
                merged.add(row);
            }
        }
        return merged;
    }

    private List<Busy> busy(ZonedDateTime dayStart, ZonedDateTime dayEnd) {
        return jdbc.sql("""
                SELECT doctor_id, chair_id, starts_at, ends_at FROM appointments
                WHERE status NOT IN ('cancelled', 'no_show') AND starts_at < :dayEnd AND ends_at > :dayStart
                """)
                .param("dayStart", utc(dayStart))
                .param("dayEnd", utc(dayEnd))
                .query((rs, n) -> new Busy(rs.getObject("doctor_id", UUID.class), rs.getObject("chair_id", UUID.class),
                        rs.getObject("starts_at", OffsetDateTime.class), rs.getObject("ends_at", OffsetDateTime.class)))
                .list();
    }

    private List<Busy> leaves(ZonedDateTime dayStart, ZonedDateTime dayEnd) {
        // doctor_leaves has no organization_id; joining doctors (row-level security) keeps it to this clinic.
        return jdbc.sql("""
                SELECT l.doctor_id, l.starts_at, l.ends_at FROM doctor_leaves l
                JOIN doctors d ON d.id = l.doctor_id
                WHERE l.starts_at < :dayEnd AND l.ends_at > :dayStart
                """)
                .param("dayStart", utc(dayStart))
                .param("dayEnd", utc(dayEnd))
                .query((rs, n) -> new Busy(rs.getObject("doctor_id", UUID.class), null,
                        rs.getObject("starts_at", OffsetDateTime.class), rs.getObject("ends_at", OffsetDateTime.class)))
                .list();
    }

    private static OffsetDateTime utc(ZonedDateTime time) {
        return time.toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }
}
