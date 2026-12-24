package com.brightsmile.backend.staff;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.brightsmile.backend.common.security.StaffPrincipal;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.staff.StaffDtos.RecentVisitRef;
import com.brightsmile.backend.staff.StaffDtos.StaffAppointmentDetailView;
import com.brightsmile.backend.staff.StaffDtos.StaffAppointmentView;
import com.brightsmile.backend.staff.StaffDtos.StaffClinicDetail;
import com.brightsmile.backend.staff.StaffDtos.StaffClinicLocationRef;
import com.brightsmile.backend.staff.StaffDtos.StaffDoctorProfile;
import com.brightsmile.backend.staff.StaffDtos.StaffDoctorRef;
import com.brightsmile.backend.staff.StaffDtos.StaffMeResponse;
import com.brightsmile.backend.staff.StaffDtos.StaffPatientRef;
import com.brightsmile.backend.staff.StaffDtos.StaffServiceRef;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffService {

    private static final long MAX_RANGE_DAYS = 62;

    private static final String SELECT_APPOINTMENT = """
            SELECT a.id, a.booking_code, a.starts_at, a.ends_at, a.status::text AS status,
                   a.visit_type::text AS visit_type, a.source::text AS source, a.concern,
                   s.code AS service_code, s.name AS service_name, s.duration_minutes,
                   d.id AS doctor_id, d.display_name AS doctor_name,
                   c.id AS clinic_id, c.name AS clinic_name, c.city AS clinic_city,
                   p.id AS patient_id, p.full_name AS patient_name, p.phone AS patient_phone,
                   p.gender::text AS patient_gender, p.date_of_birth AS patient_dob,
                   COALESCE(ARRAY(
                       SELECT pa.description FROM patient_alerts pa
                       WHERE pa.patient_id = p.id AND pa.is_active = TRUE
                       ORDER BY pa.created_at
                   ), ARRAY[]::text[]) AS patient_alerts
            FROM appointments a
            JOIN services s ON s.id = a.service_id
            JOIN doctors d ON d.id = a.doctor_id
            JOIN clinics c ON c.id = a.clinic_id
            JOIN patients p ON p.id = a.patient_id
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    public StaffService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public StaffMeResponse me(StaffPrincipal principal) {
        TenantContext.Tenant tenant = TenantContext.require();
        return jdbc.sql("""
                SELECT su.id AS staff_user_id, su.full_name, su.phone, m.role::text AS role,
                       d.id AS doctor_id, d.display_name AS doctor_name, d.qualifications,
                       d.specialty, d.doctor_type::text AS doctor_type
                FROM staff_users su
                JOIN memberships m ON m.staff_user_id = su.id AND m.organization_id = :org
                LEFT JOIN doctors d ON d.staff_user_id = su.id AND d.organization_id = m.organization_id AND d.is_active = TRUE
                WHERE su.id = :staffUserId AND su.is_active = TRUE
                """)
                .param("org", tenant.organizationId())
                .param("staffUserId", principal.staffUserId())
                .query((rs, n) -> {
                    UUID doctorId = rs.getObject("doctor_id", UUID.class);
                    StaffDoctorProfile doctor = doctorId == null ? null : new StaffDoctorProfile(
                            doctorId,
                            rs.getString("doctor_name"),
                            rs.getString("qualifications"),
                            rs.getString("specialty"),
                            rs.getString("doctor_type"));
                    return new StaffMeResponse(
                            rs.getObject("staff_user_id", UUID.class),
                            rs.getString("full_name"),
                            rs.getString("phone"),
                            rs.getString("role"),
                            doctor,
                            new StaffClinicDetail(
                                    tenant.slug(),
                                    tenant.name(),
                                    tenant.bookingPrefix(),
                                    tenant.zone().getId()));
                })
                .optional()
                .orElseThrow(() -> ApiException.unauthorized("Staff account is no longer active."));
    }

    @Transactional(readOnly = true)
    public List<StaffAppointmentView> listAppointments(StaffPrincipal principal, LocalDate from, LocalDate to,
            UUID doctorId) {
        if (from == null || to == null) {
            throw ApiException.badRequest("Both from and to dates are required.");
        }
        if (to.isBefore(from)) {
            throw ApiException.badRequest("to date must be on or after from date.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throw ApiException.badRequest("Date range cannot exceed " + MAX_RANGE_DAYS + " days.");
        }

        StaffPrincipal active = requireActiveStaff(principal);
        UUID effectiveDoctorId = resolveDoctorFilter(active, doctorId);
        if (active.isDoctorOnly() && effectiveDoctorId == null) {
            return List.of();
        }

        ZoneId zone = TenantContext.require().zone();
        OffsetDateTime fromStart = from.atStartOfDay(zone).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime toEndExclusive = to.plusDays(1).atStartOfDay(zone).toOffsetDateTime()
                .withOffsetSameInstant(ZoneOffset.UTC);

        StringBuilder sql = new StringBuilder(SELECT_APPOINTMENT)
                .append("WHERE a.starts_at >= :fromStart AND a.starts_at < :toEnd ");
        if (effectiveDoctorId != null) {
            sql.append("AND a.doctor_id = :doctorId ");
        }
        sql.append("ORDER BY a.starts_at ASC");

        var spec = jdbc.sql(sql.toString())
                .param("fromStart", fromStart)
                .param("toEnd", toEndExclusive);
        if (effectiveDoctorId != null) {
            spec = spec.param("doctorId", effectiveDoctorId);
        }
        return spec.query((rs, n) -> mapAppointment(rs, zone)).list();
    }

    @Transactional(readOnly = true)
    public StaffAppointmentDetailView getAppointment(StaffPrincipal principal, UUID appointmentId) {
        StaffPrincipal active = requireActiveStaff(principal);
        ZoneId zone = TenantContext.require().zone();
        StaffAppointmentView item = jdbc.sql(SELECT_APPOINTMENT + "WHERE a.id = :id")
                .param("id", appointmentId)
                .query((rs, n) -> mapAppointment(rs, zone))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Appointment not found"));

        enforceDoctorOwnership(active, item.doctor().id());

        List<RecentVisitRef> recentVisits = jdbc.sql("""
                SELECT a.id, a.booking_code, a.starts_at, a.status::text AS status,
                       s.name AS service_name, d.display_name AS doctor_name
                FROM appointments a
                JOIN services s ON s.id = a.service_id
                JOIN doctors d ON d.id = a.doctor_id
                WHERE a.patient_id = :patientId AND a.id <> :appointmentId AND a.status = 'completed'
                ORDER BY a.starts_at DESC
                LIMIT 3
                """)
                .param("patientId", item.patient().id())
                .param("appointmentId", appointmentId)
                .query((rs, n) -> new RecentVisitRef(
                        rs.getObject("id", UUID.class),
                        rs.getString("booking_code"),
                        local(rs.getObject("starts_at", OffsetDateTime.class), zone),
                        rs.getString("status"),
                        rs.getString("service_name"),
                        rs.getString("doctor_name")))
                .list();

        return new StaffAppointmentDetailView(
                item.id(), item.bookingCode(), item.startsAt(), item.endsAt(), item.status(),
                item.visitType(), item.source(), item.concern(), item.service(), item.doctor(),
                item.patient(), item.clinic(), item.isFirstVisit(), recentVisits);
    }

    @Transactional
    public StaffAppointmentView updateStatus(StaffPrincipal principal, UUID appointmentId, String nextStatus,
            String reason) {
        StaffPrincipal active = requireActiveStaff(principal);
        record LockedRow(String status, UUID doctorId) {
        }
        LockedRow row = jdbc.sql("""
                SELECT a.status::text AS status, a.doctor_id
                FROM appointments a
                WHERE a.id = :id
                FOR UPDATE
                """)
                .param("id", appointmentId)
                .query((rs, n) -> new LockedRow(rs.getString("status"), rs.getObject("doctor_id", UUID.class)))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Appointment not found"));

        enforceDoctorOwnership(active, row.doctorId());

        if (!isAllowedTransition(row.status(), nextStatus)) {
            throw ApiException.conflict(
                    "Cannot change appointment status from " + row.status() + " to " + nextStatus + ".");
        }

        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        if ("cancelled".equals(nextStatus)) {
            String cancelReason = reason == null || reason.isBlank() ? "Cancelled by clinic" : reason.trim();
            jdbc.sql("""
                    UPDATE appointments
                    SET status = 'cancelled', cancelled_at = :now, cancel_reason = :reason, updated_at = :now
                    WHERE id = :id
                    """)
                    .param("now", now)
                    .param("reason", cancelReason)
                    .param("id", appointmentId)
                    .update();
        } else {
            jdbc.sql("""
                    UPDATE appointments
                    SET status = CAST(:status AS appointment_status), updated_at = :now
                    WHERE id = :id
                    """)
                    .param("status", nextStatus)
                    .param("now", now)
                    .param("id", appointmentId)
                    .update();
        }

        jdbc.sql("""
                INSERT INTO appointment_events (appointment_id, from_status, to_status, changed_by, changed_at)
                VALUES (:id, CAST(:from AS appointment_status), CAST(:to AS appointment_status), :changedBy, :now)
                """)
                .param("id", appointmentId)
                .param("from", row.status())
                .param("to", nextStatus)
                .param("changedBy", principal.staffUserId())
                .param("now", now)
                .update();

        ZoneId zone = TenantContext.require().zone();
        return jdbc.sql(SELECT_APPOINTMENT + "WHERE a.id = :id")
                .param("id", appointmentId)
                .query((rs, n) -> mapAppointment(rs, zone))
                .single();
    }

    private StaffPrincipal requireActiveStaff(StaffPrincipal principal) {
        TenantContext.Tenant tenant = TenantContext.require();
        return jdbc.sql("""
                SELECT su.id AS staff_user_id, m.organization_id, m.role::text AS role, d.id AS doctor_id
                FROM staff_users su
                JOIN memberships m ON m.staff_user_id = su.id AND m.organization_id = :org
                LEFT JOIN doctors d ON d.staff_user_id = su.id AND d.organization_id = m.organization_id AND d.is_active = TRUE
                WHERE su.id = :staffUserId AND su.is_active = TRUE
                """)
                .param("org", tenant.organizationId())
                .param("staffUserId", principal.staffUserId())
                .query((rs, n) -> new StaffPrincipal(
                        rs.getObject("staff_user_id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("role"),
                        rs.getObject("doctor_id", UUID.class)))
                .optional()
                .orElseThrow(() -> ApiException.unauthorized("Staff account is no longer active."));
    }

    private static UUID resolveDoctorFilter(StaffPrincipal principal, UUID requestedDoctorId) {
        if (principal.isDoctorOnly()) {
            if (requestedDoctorId != null && !requestedDoctorId.equals(principal.doctorId())) {
                throw ApiException.forbidden("Doctors can only view their own appointments.");
            }
            return principal.doctorId();
        }
        return requestedDoctorId;
    }

    private static void enforceDoctorOwnership(StaffPrincipal principal, UUID appointmentDoctorId) {
        if (principal.isDoctorOnly() && !appointmentDoctorId.equals(principal.doctorId())) {
            throw ApiException.forbidden("Doctors can only access their own appointments.");
        }
    }

    private static boolean isAllowedTransition(String from, String to) {
        return switch (from) {
            case "scheduled" -> Set.of("checked_in", "no_show", "cancelled").contains(to);
            case "checked_in" -> Set.of("in_chair", "no_show", "cancelled").contains(to);
            case "in_chair" -> "completed".equals(to);
            default -> false;
        };
    }

    private static StaffAppointmentView mapAppointment(ResultSet rs, ZoneId zone) throws SQLException {
        String visitType = rs.getString("visit_type");
        Array alertsArray = rs.getArray("patient_alerts");
        List<String> alerts = alertsArray == null ? List.of() : List.of((String[]) alertsArray.getArray());
        return new StaffAppointmentView(
                rs.getObject("id", UUID.class),
                rs.getString("booking_code"),
                local(rs.getObject("starts_at", OffsetDateTime.class), zone),
                local(rs.getObject("ends_at", OffsetDateTime.class), zone),
                rs.getString("status"),
                visitType,
                rs.getString("source"),
                rs.getString("concern"),
                new StaffServiceRef(
                        rs.getString("service_code"),
                        rs.getString("service_name"),
                        rs.getInt("duration_minutes")),
                new StaffDoctorRef(
                        rs.getObject("doctor_id", UUID.class),
                        rs.getString("doctor_name")),
                new StaffPatientRef(
                        rs.getObject("patient_id", UUID.class),
                        rs.getString("patient_name"),
                        rs.getString("patient_phone"),
                        rs.getString("patient_gender"),
                        rs.getObject("patient_dob", LocalDate.class),
                        alerts),
                new StaffClinicLocationRef(
                        rs.getObject("clinic_id", UUID.class),
                        rs.getString("clinic_name"),
                        rs.getString("clinic_city")),
                "first_visit".equals(visitType));
    }

    private static OffsetDateTime local(OffsetDateTime time, ZoneId zone) {
        return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
    }
}
