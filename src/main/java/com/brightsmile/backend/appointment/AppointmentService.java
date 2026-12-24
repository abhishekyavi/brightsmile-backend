package com.brightsmile.backend.appointment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.brightsmile.backend.appointment.AppointmentDtos.AppointmentView;
import com.brightsmile.backend.appointment.AppointmentDtos.BookRequest;
import com.brightsmile.backend.appointment.AppointmentDtos.ChairRef;
import com.brightsmile.backend.appointment.AppointmentDtos.ClinicRef;
import com.brightsmile.backend.appointment.AppointmentDtos.DoctorRef;
import com.brightsmile.backend.appointment.AppointmentDtos.PatientRef;
import com.brightsmile.backend.appointment.AppointmentDtos.ServiceRef;
import com.brightsmile.backend.clinic.SlotService;
import com.brightsmile.backend.clinic.SlotService.FreeSlot;
import com.brightsmile.backend.common.tenant.CodeGenerator;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.common.web.Money;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppointmentService {

    public enum Scope { UPCOMING, PAST }

    private static final String SLOT_TAKEN = "Slot no longer available. Please pick another time.";
    private static final String EXCLUSION_VIOLATION = "23P01";
    private static final String LIVE = "('scheduled', 'checked_in', 'in_chair')";

    /** Every query joins patients on account_id, so a patient can only ever see their own family's bookings. */
    private static final String SELECT = """
            SELECT a.id, a.booking_code, a.status::text AS status, a.starts_at, a.ends_at, a.price_paise,
                   a.visit_type::text AS visit_type, a.source::text AS source, a.concern, a.created_at,
                   a.cancelled_at, a.cancel_reason, a.rescheduled_from_id,
                   p.id AS patient_id, p.patient_code, p.full_name AS patient_name,
                   s.id AS service_id, s.name AS service_name, s.category AS service_category,
                   d.id AS doctor_id, d.display_name AS doctor_name, d.qualifications AS doctor_qualifications,
                   ch.id AS chair_id, ch.name AS chair_name,
                   c.id AS clinic_id, c.name AS clinic_name, c.address_line, c.city, c.pincode, c.phone AS clinic_phone
            FROM appointments a
            JOIN patients p ON p.id = a.patient_id AND p.account_id = :account
            JOIN services s ON s.id = a.service_id
            JOIN doctors d ON d.id = a.doctor_id
            JOIN clinics c ON c.id = a.clinic_id
            LEFT JOIN chairs ch ON ch.id = a.chair_id
            """;

    private final JdbcClient jdbc;
    private final SlotService slotService;
    private final CodeGenerator codes;
    private final Clock clock;

    public AppointmentService(JdbcClient jdbc, SlotService slotService, CodeGenerator codes, Clock clock) {
        this.jdbc = jdbc;
        this.slotService = slotService;
        this.codes = codes;
        this.clock = clock;
    }

    @Transactional
    public AppointmentView book(UUID accountId, BookRequest request) {
        boolean ownsPatient = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM patients WHERE id = :patient AND account_id = :account AND deleted_at IS NULL)
                """)
                .param("patient", request.patientId())
                .param("account", accountId)
                .query(Boolean.class)
                .single();
        if (!ownsPatient) {
            throw ApiException.notFound("Patient not found");
        }
        UUID id = insert(accountId, request.patientId(), request.serviceId(), request.doctorId(), request.clinicId(),
                request.startsAt(), request.visitType(), request.concern(), null);
        return get(accountId, id);
    }

    @Transactional(readOnly = true)
    public List<AppointmentView> list(UUID accountId, Scope scope) {
        String sql = SELECT + (scope == Scope.UPCOMING
                ? "WHERE a.status IN " + LIVE + " AND a.ends_at > :now ORDER BY a.starts_at ASC"
                : "WHERE NOT (a.status IN " + LIVE + " AND a.ends_at > :now) ORDER BY a.starts_at DESC");
        return jdbc.sql(sql)
                .param("account", accountId)
                .param("now", now())
                .query((rs, n) -> map(rs))
                .list();
    }

    @Transactional(readOnly = true)
    public AppointmentView get(UUID accountId, UUID appointmentId) {
        return jdbc.sql(SELECT + "WHERE a.id = :id")
                .param("account", accountId)
                .param("id", appointmentId)
                .query((rs, n) -> map(rs))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Appointment not found"));
    }

    @Transactional
    public AppointmentView cancel(UUID accountId, UUID appointmentId, String reason) {
        cancelOwned(accountId, appointmentId, reason == null || reason.isBlank() ? "Cancelled by patient" : reason.trim());
        return get(accountId, appointmentId);
    }

    /**
     * Cancels the old booking and creates the new one in a single transaction. If the new time is taken, the
     * whole transaction rolls back and the old booking is left exactly as it was.
     */
    @Transactional
    public AppointmentView reschedule(UUID accountId, UUID appointmentId, OffsetDateTime startsAt, UUID doctorId,
            UUID clinicId) {
        Locked old = cancelOwned(accountId, appointmentId, "Rescheduled by patient");
        UUID targetClinicId = clinicId != null ? clinicId : old.clinicId();
        UUID id = insert(accountId, old.patientId(), old.serviceId(), doctorId, targetClinicId, startsAt,
                old.visitType(), old.concern(), appointmentId);
        return get(accountId, id);
    }

    private record Locked(UUID patientId, UUID serviceId, UUID clinicId, String visitType, String concern) {
    }

    private Locked cancelOwned(UUID accountId, UUID appointmentId, String reason) {
        record Row(String status, OffsetDateTime startsAt, Locked locked) {
        }
        Row row = jdbc.sql("""
                SELECT a.status::text AS status, a.starts_at, a.patient_id, a.service_id, a.clinic_id,
                       a.visit_type::text AS visit_type, a.concern
                FROM appointments a
                JOIN patients p ON p.id = a.patient_id AND p.account_id = :account
                WHERE a.id = :id
                FOR UPDATE OF a
                """)
                .param("account", accountId)
                .param("id", appointmentId)
                .query((rs, n) -> new Row(rs.getString("status"), rs.getObject("starts_at", OffsetDateTime.class),
                        new Locked(rs.getObject("patient_id", UUID.class), rs.getObject("service_id", UUID.class),
                                rs.getObject("clinic_id", UUID.class), rs.getString("visit_type"),
                                rs.getString("concern"))))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Appointment not found"));
        if (!"scheduled".equals(row.status()) || !row.startsAt().isAfter(now())) {
            throw ApiException.conflict("Only upcoming scheduled appointments can be changed");
        }
        jdbc.sql("""
                UPDATE appointments SET status = 'cancelled', cancelled_at = :now, cancel_reason = :reason, updated_at = :now
                WHERE id = :id
                """)
                .param("now", now())
                .param("reason", reason)
                .param("id", appointmentId)
                .update();
        event(appointmentId, "scheduled", "cancelled");
        return row.locked();
    }

    private UUID insert(UUID accountId, UUID patientId, UUID serviceId, UUID doctorId, UUID clinicId,
            OffsetDateTime startsAt, String visitType, String concern, UUID rescheduledFromId) {
        if (!startsAt.isAfter(now())) {
            throw ApiException.badRequest("Pick a time in the future");
        }
        FreeSlot slot = slotService.findSlot(serviceId, startsAt, doctorId, clinicId)
                .orElseThrow(() -> ApiException.conflict(SLOT_TAKEN));
        // Lock the patient so two parallel requests cannot both pass the overlap check below.
        jdbc.sql("SELECT id FROM patients WHERE id = :patient FOR UPDATE").param("patient", patientId).query(UUID.class).single();
        boolean patientBusy = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM appointments
                    WHERE patient_id = :patient AND status NOT IN ('cancelled', 'no_show')
                      AND starts_at < :endsAt AND ends_at > :startsAt)
                """)
                .param("patient", patientId)
                .param("startsAt", utc(slot.startsAt().toOffsetDateTime()))
                .param("endsAt", utc(slot.endsAt().toOffsetDateTime()))
                .query(Boolean.class)
                .single();
        if (patientBusy) {
            throw ApiException.conflict("This patient already has a booking at that time");
        }
        TenantContext.Tenant tenant = TenantContext.require();
        boolean clinicBelongsToOrg = jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM clinics WHERE id = :clinicId AND organization_id = :orgId)")
                .param("clinicId", slot.clinicId())
                .param("orgId", tenant.organizationId())
                .query(Boolean.class)
                .single();
        if (!clinicBelongsToOrg) {
            throw ApiException.conflict("Slot clinic does not belong to this organization.");
        }
        String bookingCode = codes.next("booking", tenant.bookingPrefix());
        UUID id;
        try {
            id = jdbc.sql("""
                    INSERT INTO appointments (organization_id, booking_code, clinic_id, doctor_id, patient_id, service_id,
                        chair_id, starts_at, ends_at, status, visit_type, source, concern, price_paise,
                        created_by_account_id, rescheduled_from_id)
                    VALUES (:org, :code, :clinic, :doctor, :patient, :service, :chair, :startsAt, :endsAt, 'scheduled',
                        CAST(:visitType AS visit_type), 'patient_app', :concern, :price, :account, :rescheduledFrom)
                    RETURNING id
                    """)
                    .param("org", tenant.organizationId())
                    .param("code", bookingCode)
                    .param("clinic", slot.clinicId())
                    .param("doctor", slot.doctorId())
                    .param("patient", patientId)
                    .param("service", serviceId)
                    .param("chair", slot.chairId())
                    .param("startsAt", utc(slot.startsAt().toOffsetDateTime()))
                    .param("endsAt", utc(slot.endsAt().toOffsetDateTime()))
                    .param("visitType", visitType)
                    .param("concern", concern == null || concern.isBlank() ? null : concern.trim())
                    .param("price", slot.pricePaise())
                    .param("account", accountId)
                    .param("rescheduledFrom", rescheduledFromId)
                    .query(UUID.class)
                    .single();
        } catch (DataAccessException e) {
            if (isExclusionViolation(e)) {
                throw ApiException.conflict(SLOT_TAKEN);
            }
            throw e;
        }
        event(id, null, "scheduled");
        return id;
    }

    private void event(UUID appointmentId, String from, String to) {
        jdbc.sql("""
                INSERT INTO appointment_events (appointment_id, from_status, to_status, changed_at)
                VALUES (:id, CAST(:from AS appointment_status), CAST(:to AS appointment_status), :now)
                """)
                .param("id", appointmentId)
                .param("from", from)
                .param("to", to)
                .param("now", now())
                .update();
    }

    private static boolean isExclusionViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && EXCLUSION_VIOLATION.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private AppointmentView map(ResultSet rs) throws SQLException {
        ZoneId zone = TenantContext.require().zone();
        OffsetDateTime startsAt = local(rs.getObject("starts_at", OffsetDateTime.class), zone);
        OffsetDateTime endsAt = local(rs.getObject("ends_at", OffsetDateTime.class), zone);
        String status = rs.getString("status");
        boolean changeable = "scheduled".equals(status) && startsAt.isAfter(now());
        UUID chairId = rs.getObject("chair_id", UUID.class);
        long price = rs.getLong("price_paise");
        return new AppointmentView(
                rs.getObject("id", UUID.class), rs.getString("booking_code"), status, startsAt, endsAt,
                (int) Duration.between(startsAt, endsAt).toMinutes(), price, Money.rupees(price),
                rs.getString("visit_type"), rs.getString("source"), rs.getString("concern"),
                new PatientRef(rs.getObject("patient_id", UUID.class), rs.getString("patient_code"),
                        rs.getString("patient_name")),
                new ServiceRef(rs.getObject("service_id", UUID.class), rs.getString("service_name"),
                        rs.getString("service_category")),
                new DoctorRef(rs.getObject("doctor_id", UUID.class), rs.getString("doctor_name"),
                        rs.getString("doctor_qualifications")),
                chairId == null ? null : new ChairRef(chairId, rs.getString("chair_name")),
                new ClinicRef(rs.getObject("clinic_id", UUID.class), rs.getString("clinic_name"),
                        rs.getString("address_line"), rs.getString("city"), rs.getString("pincode"),
                        rs.getString("clinic_phone")),
                local(rs.getObject("created_at", OffsetDateTime.class), zone),
                local(rs.getObject("cancelled_at", OffsetDateTime.class), zone),
                rs.getString("cancel_reason"), rs.getObject("rescheduled_from_id", UUID.class),
                changeable, changeable);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static OffsetDateTime utc(OffsetDateTime time) {
        return time.withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static OffsetDateTime local(OffsetDateTime time, ZoneId zone) {
        return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
    }
}
