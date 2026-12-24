package com.brightsmile.backend.admin;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.brightsmile.backend.admin.AdminDtos.AddClinicLocationResponse;
import com.brightsmile.backend.admin.AdminDtos.AvailabilityInput;
import com.brightsmile.backend.admin.AdminDtos.ChairRef;
import com.brightsmile.backend.admin.AdminDtos.ClinicHoursInput;
import com.brightsmile.backend.admin.AdminDtos.ClinicLocationInput;
import com.brightsmile.backend.admin.AdminDtos.ClinicOwnerDoctorInput;
import com.brightsmile.backend.admin.AdminDtos.DeactivateDoctorResponse;
import com.brightsmile.backend.admin.AdminDtos.DoctorServiceInput;
import com.brightsmile.backend.admin.AdminDtos.OnboardClinicRequest;
import com.brightsmile.backend.admin.AdminDtos.OnboardClinicResponse;
import com.brightsmile.backend.admin.AdminDtos.OnboardDoctorRequest;
import com.brightsmile.backend.admin.AdminDtos.OnboardDoctorResponse;
import com.brightsmile.backend.admin.AdminDtos.ServiceInput;
import com.brightsmile.backend.admin.AdminDtos.ServiceRef;
import com.brightsmile.backend.auth.PhoneNumbers;
import com.brightsmile.backend.common.feature.FeatureService;
import com.brightsmile.backend.common.web.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class AdminService {

    private static final Set<String> DOCTOR_TYPES = Set.of("owner", "associate", "junior", "consultant");
    private static final Set<String> STAFF_ROLES = Set.of("owner", "doctor", "receptionist", "assistant");

    private static final String MULTI_BRANCH_FORBIDDEN = "Multi-branch is a premium feature.";

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final FeatureService featureService;

    public AdminService(JdbcClient jdbc, ObjectMapper objectMapper, Clock clock, FeatureService featureService) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.featureService = featureService;
    }

    @Transactional
    public OnboardClinicResponse onboardClinic(OnboardClinicRequest request) {
        String slug = request.slug().trim().toLowerCase(Locale.ROOT);
        String timezone = blankToDefault(request.timezone(), "Asia/Kolkata");
        ZoneId orgZone = parseTimezone(timezone);
        String currency = validateCurrency(blankToDefault(request.currency(), "INR"));

        Map<String, Object> branding = new LinkedHashMap<>();
        branding.put("appName", blankToDefault(request.appName(), request.name().trim()));
        branding.put("bookingPrefix", blankToDefault(request.bookingPrefix(), "BS"));
        branding.put("patientPrefix", blankToDefault(request.patientPrefix(), "P"));
        if (request.primaryColor() != null && !request.primaryColor().isBlank()) {
            branding.put("primaryColor", request.primaryColor().trim());
        }

        UUID orgId;
        try {
            orgId = jdbc.sql("""
                    INSERT INTO organizations (slug, name, branding, timezone, currency)
                    VALUES (:slug, :name, CAST(:branding AS jsonb), :timezone, :currency)
                    RETURNING id
                    """)
                    .param("slug", slug)
                    .param("name", request.name().trim())
                    .param("branding", toJson(branding))
                    .param("timezone", timezone)
                    .param("currency", currency)
                    .query(UUID.class)
                    .single();
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("Clinic slug '" + slug + "' already exists.");
        }

        setOrgContext(orgId);

        jdbc.sql("""
                INSERT INTO code_counters (organization_id, kind, next_value)
                VALUES (:org, 'booking', 1001), (:org, 'patient', 1)
                ON CONFLICT (organization_id, kind) DO NOTHING
                """)
                .param("org", orgId)
                .update();

        CreatedLocation created = insertClinicLocation(orgId, request.clinic(), timezone);
        UUID clinicId = created.clinicId();
        List<ChairRef> chairs = created.chairs();

        List<ServiceRef> services = new ArrayList<>();
        if (request.services() != null) {
            int idx = 1;
            for (ServiceInput s : request.services()) {
                String code = s.code().trim().toLowerCase(Locale.ROOT);
                int sortOrder = s.sortOrder() == null ? idx : s.sortOrder();
                int defaultSittings = s.defaultSittings() == null ? 1 : s.defaultSittings();
                try {
                    UUID serviceId = jdbc.sql("""
                            INSERT INTO services (organization_id, code, name, category, description,
                                                  duration_minutes, price_paise, default_sittings, sort_order)
                            VALUES (:org, :code, :name, :category, :description, :duration, :price, :sittings, :sort)
                            RETURNING id
                            """)
                            .param("org", orgId)
                            .param("code", code)
                            .param("name", s.name().trim())
                            .param("category", trimOrNull(s.category()))
                            .param("description", trimOrNull(s.description()))
                            .param("duration", s.durationMinutes())
                            .param("price", s.pricePaise())
                            .param("sittings", defaultSittings)
                            .param("sort", sortOrder)
                            .query(UUID.class)
                            .single();
                    services.add(new ServiceRef(serviceId, code, s.name().trim()));
                } catch (DataIntegrityViolationException ex) {
                    throw ApiException.conflict("Duplicate service code '" + code + "'.");
                }
                idx++;
            }
        }

        OnboardDoctorResponse ownerDoctor = null;
        if (request.ownerDoctor() != null) {
            ClinicOwnerDoctorInput d = request.ownerDoctor();
            UUID defaultChairId = chairs.isEmpty() ? null : chairs.getFirst().id();
            List<AvailabilityInput> avail = d.availability() == null ? List.of() : d.availability().stream()
                    .map(a -> new AvailabilityInput(
                            a.clinicId() == null ? clinicId : a.clinicId(),
                            a.chairId() == null ? defaultChairId : a.chairId(),
                            a.weekday(), a.startsAt(), a.endsAt(), a.slotMinutes(), a.validFrom()))
                    .toList();
            ownerDoctor = insertDoctor(new OnboardDoctorRequest(
                    orgId, d.displayName(), "owner", null, d.phone(), d.email(), "owner",
                    d.calendarColor(), d.qualifications(), d.specialty(), d.registrationNumber(),
                    d.experienceYears(), d.bio(), d.photoUrl(), avail, null), orgZone);
        }

        return new OnboardClinicResponse(orgId, slug, request.name().trim(), clinicId, chairs, services, ownerDoctor);
    }

    @Transactional
    public AddClinicLocationResponse addClinicLocation(UUID organizationId, ClinicLocationInput request) {
        String timezone = jdbc.sql("SELECT timezone FROM organizations WHERE id = :org")
                .param("org", organizationId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Organization not found."));
        setOrgContext(organizationId);
        CreatedLocation created = insertClinicLocation(organizationId, request, timezone);
        return new AddClinicLocationResponse(organizationId, created.clinicId(), request.name().trim(), created.chairs());
    }

    private record CreatedLocation(UUID clinicId, List<ChairRef> chairs) {
    }

    private CreatedLocation insertClinicLocation(UUID orgId, ClinicLocationInput loc, String timezone) {
        boolean hasExistingClinic = jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM clinics WHERE organization_id = :org)")
                .param("org", orgId)
                .query(Boolean.class)
                .single();
        if (hasExistingClinic && !featureService.isEnabled(orgId, FeatureService.MULTI_BRANCH)) {
            throw ApiException.forbidden(MULTI_BRANCH_FORBIDDEN);
        }

        UUID clinicId = jdbc.sql("""
                INSERT INTO clinics (organization_id, name, address_line, city, pincode, phone, latitude, longitude, timezone)
                VALUES (:org, :name, :addressLine, :city, :pincode, :phone, :lat, :lng, :timezone)
                RETURNING id
                """)
                .param("org", orgId)
                .param("name", loc.name().trim())
                .param("addressLine", loc.addressLine().trim())
                .param("city", loc.city().trim())
                .param("pincode", trimOrNull(loc.pincode()))
                .param("phone", trimOrNull(loc.phone()))
                .param("lat", loc.latitude())
                .param("lng", loc.longitude())
                .param("timezone", timezone)
                .query(UUID.class)
                .single();

        if (loc.hours() != null) {
            for (ClinicHoursInput h : loc.hours()) {
                if (!h.closesAt().isAfter(h.opensAt())) {
                    throw ApiException.badRequest("Clinic closing time must be after opening time.");
                }
                jdbc.sql("""
                        INSERT INTO clinic_hours (clinic_id, weekday, opens_at, closes_at)
                        VALUES (:clinicId, :weekday, :opensAt, :closesAt)
                        """)
                        .param("clinicId", clinicId)
                        .param("weekday", h.weekday())
                        .param("opensAt", h.opensAt())
                        .param("closesAt", h.closesAt())
                        .update();
            }
        }

        List<String> chairNames = (loc.chairs() == null || loc.chairs().isEmpty()) ? List.of("Chair 1") : loc.chairs();
        List<ChairRef> chairs = new ArrayList<>();
        for (String rawName : chairNames) {
            String chairName = rawName.trim();
            try {
                UUID chairId = jdbc.sql("""
                        INSERT INTO chairs (clinic_id, name)
                        VALUES (:clinicId, :name)
                        RETURNING id
                        """)
                        .param("clinicId", clinicId)
                        .param("name", chairName)
                        .query(UUID.class)
                        .single();
                chairs.add(new ChairRef(chairId, chairName));
            } catch (DataIntegrityViolationException ex) {
                throw ApiException.conflict("Duplicate chair name '" + chairName + "'.");
            }
        }

        return new CreatedLocation(clinicId, chairs);
    }

    @Transactional
    public OnboardDoctorResponse onboardDoctor(OnboardDoctorRequest request) {
        UUID orgId = request.organizationId();
        ZoneId orgZone = jdbc.sql("SELECT timezone FROM organizations WHERE id = :org")
                .param("org", orgId)
                .query(String.class)
                .optional()
                .map(ZoneId::of)
                .orElseThrow(() -> ApiException.notFound("Organization not found."));
        setOrgContext(orgId);
        return insertDoctor(request, orgZone);
    }

    @Transactional
    public DeactivateDoctorResponse deactivateDoctor(UUID organizationId, UUID doctorId) {
        setOrgContext(organizationId);

        record DoctorRow(UUID id, UUID staffUserId, boolean isActive) {
        }

        DoctorRow doctor = jdbc.sql("SELECT id, staff_user_id, is_active FROM doctors WHERE id = :id")
                .param("id", doctorId)
                .query((rs, n) -> new DoctorRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("staff_user_id", UUID.class),
                        rs.getBoolean("is_active")))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Doctor not found."));

        jdbc.sql("UPDATE doctors SET is_active = FALSE WHERE id = :id")
                .param("id", doctor.id())
                .update();

        int availabilityClosed = jdbc.sql("""
                UPDATE doctor_availability
                SET valid_until = CURRENT_DATE
                WHERE doctor_id = :id
                  AND (valid_until IS NULL OR valid_until > CURRENT_DATE)
                """)
                .param("id", doctor.id())
                .update();

        boolean membershipRevoked = false;
        if (doctor.staffUserId() != null) {
            int deleted = jdbc.sql("""
                    DELETE FROM memberships
                    WHERE organization_id = :org
                      AND staff_user_id = :staffUserId
                      AND NOT EXISTS (
                          SELECT 1 FROM doctors
                          WHERE staff_user_id = :staffUserId AND is_active = TRUE AND id <> :doctorId
                      )
                    """)
                    .param("org", organizationId)
                    .param("staffUserId", doctor.staffUserId())
                    .param("doctorId", doctor.id())
                    .update();
            membershipRevoked = deleted > 0;
        }

        return new DeactivateDoctorResponse(doctor.id(), organizationId, false, availabilityClosed, membershipRevoked);
    }

    @Transactional
    public void deleteDoctor(UUID organizationId, UUID doctorId) {
        setOrgContext(organizationId);

        record DoctorRow(UUID id, UUID staffUserId) {
        }

        DoctorRow doctor = jdbc.sql("SELECT id, staff_user_id FROM doctors WHERE id = :id")
                .param("id", doctorId)
                .query((rs, n) -> new DoctorRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("staff_user_id", UUID.class)))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Doctor not found."));

        boolean hasAppointments = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM appointments
                    WHERE doctor_id = :id OR assisting_doctor_id = :id OR referred_by_doctor_id = :id
                )
                """)
                .param("id", doctor.id())
                .query(Boolean.class)
                .single();
        if (hasAppointments) {
            throw conflictUseDeactivate(doctor.id(), "existing appointments");
        }

        boolean hasTreatmentPlans = jdbc.sql("SELECT EXISTS (SELECT 1 FROM treatment_plans WHERE doctor_id = :id)")
                .param("id", doctor.id())
                .query(Boolean.class)
                .single();
        if (hasTreatmentPlans) {
            throw conflictUseDeactivate(doctor.id(), "existing treatment plans");
        }

        boolean supervisesOthers = jdbc.sql("SELECT EXISTS (SELECT 1 FROM doctors WHERE supervisor_doctor_id = :id)")
                .param("id", doctor.id())
                .query(Boolean.class)
                .single();
        if (supervisesOthers) {
            throw conflictUseDeactivate(doctor.id(), "supervised doctors");
        }

        boolean hasPayouts = jdbc.sql("SELECT EXISTS (SELECT 1 FROM doctor_payouts WHERE doctor_id = :id)")
                .param("id", doctor.id())
                .query(Boolean.class)
                .single();
        if (hasPayouts) {
            throw conflictUseDeactivate(doctor.id(), "existing payout records");
        }

        jdbc.sql("DELETE FROM doctors WHERE id = :id")
                .param("id", doctor.id())
                .update();

        if (doctor.staffUserId() != null) {
            jdbc.sql("""
                    DELETE FROM memberships
                    WHERE organization_id = :org
                      AND staff_user_id = :staffUserId
                      AND NOT EXISTS (
                          SELECT 1 FROM doctors
                          WHERE staff_user_id = :staffUserId AND is_active = TRUE
                      )
                    """)
                    .param("org", organizationId)
                    .param("staffUserId", doctor.staffUserId())
                    .update();
        }
    }

    private OnboardDoctorResponse insertDoctor(OnboardDoctorRequest request, ZoneId orgZone) {
        UUID orgId = request.organizationId();
        String doctorType = blankToDefault(request.doctorType(), "associate").toLowerCase(Locale.ROOT);
        if (!DOCTOR_TYPES.contains(doctorType)) {
            throw ApiException.badRequest("doctorType must be one of: " + DOCTOR_TYPES);
        }

        if (request.supervisorDoctorId() != null) {
            boolean supervisorExists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM doctors WHERE id = :id)")
                    .param("id", request.supervisorDoctorId())
                    .query(Boolean.class)
                    .single();
            if (!supervisorExists) {
                throw ApiException.notFound("Supervisor doctor not found in this organization.");
            }
        }

        UUID staffUserId = null;
        String staffRole = null;
        if (request.phone() != null && !request.phone().isBlank()) {
            String phone = PhoneNumbers.normalize(request.phone());
            String email = trimOrNull(request.email());
            staffRole = blankToDefault(request.staffRole(), "owner".equals(doctorType) ? "owner" : "doctor")
                    .toLowerCase(Locale.ROOT);
            if (!STAFF_ROLES.contains(staffRole)) {
                throw ApiException.badRequest("staffRole must be one of: " + STAFF_ROLES);
            }

            try {
                staffUserId = jdbc.sql("""
                        INSERT INTO staff_users (phone, email, full_name)
                        VALUES (:phone, CAST(:email AS citext), :fullName)
                        ON CONFLICT (phone) DO UPDATE
                        SET full_name = EXCLUDED.full_name,
                            email = COALESCE(EXCLUDED.email, staff_users.email),
                            is_active = TRUE
                        RETURNING id
                        """)
                        .param("phone", phone)
                        .param("email", email)
                        .param("fullName", request.displayName().trim())
                        .query(UUID.class)
                        .single();
            } catch (DataIntegrityViolationException ex) {
                throw ApiException.conflict("Staff email is already registered to another user.");
            }

            boolean activeDoctorExists = jdbc.sql("""
                    SELECT EXISTS (
                        SELECT 1 FROM doctors
                        WHERE staff_user_id = :staffUserId AND is_active = TRUE
                    )
                    """)
                    .param("staffUserId", staffUserId)
                    .query(Boolean.class)
                    .single();
            if (activeDoctorExists) {
                throw ApiException.conflict("An active doctor with this phone number already exists in this organization.");
            }

            jdbc.sql("""
                    INSERT INTO memberships (organization_id, staff_user_id, role)
                    VALUES (:org, :staffUserId, CAST(:role AS staff_role))
                    ON CONFLICT (organization_id, staff_user_id) DO UPDATE
                    SET role = EXCLUDED.role
                    """)
                    .param("org", orgId)
                    .param("staffUserId", staffUserId)
                    .param("role", staffRole)
                    .update();
        }

        UUID doctorId = jdbc.sql("""
                INSERT INTO doctors (organization_id, staff_user_id, display_name, doctor_type,
                                     supervisor_doctor_id, calendar_color, qualifications, specialty,
                                     registration_number, experience_years, bio, photo_url, is_active)
                VALUES (:org, :staffUserId, :displayName, CAST(:doctorType AS doctor_type),
                        :supervisorId, :color, :qualifications, :specialty,
                        :regNo, :expYears, :bio, :photoUrl, TRUE)
                RETURNING id
                """)
                .param("org", orgId)
                .param("staffUserId", staffUserId)
                .param("displayName", request.displayName().trim())
                .param("doctorType", doctorType)
                .param("supervisorId", request.supervisorDoctorId())
                .param("color", trimOrNull(request.calendarColor()))
                .param("qualifications", trimOrNull(request.qualifications()))
                .param("specialty", trimOrNull(request.specialty()))
                .param("regNo", trimOrNull(request.registrationNumber()))
                .param("expYears", request.experienceYears())
                .param("bio", trimOrNull(request.bio()))
                .param("photoUrl", trimOrNull(request.photoUrl()))
                .query(UUID.class)
                .single();

        List<UUID> availabilityIds = new ArrayList<>();
        if (request.availability() != null) {
            boolean multiBranchEnabled = featureService.isEnabled(orgId, FeatureService.MULTI_BRANCH);
            UUID primaryClinicId = multiBranchEnabled ? null : featureService.primaryClinicId(orgId).orElse(null);
            for (AvailabilityInput a : request.availability()) {
                if (a.clinicId() == null) {
                    throw ApiException.badRequest("clinicId is required for each availability row.");
                }
                if (!a.endsAt().isAfter(a.startsAt())) {
                    throw ApiException.badRequest("Availability endsAt must be after startsAt.");
                }
                boolean clinicExists = jdbc.sql(
                                "SELECT EXISTS (SELECT 1 FROM clinics WHERE id = :id AND organization_id = :orgId)")
                        .param("id", a.clinicId())
                        .param("orgId", orgId)
                        .query(Boolean.class)
                        .single();
                if (!clinicExists) {
                    throw ApiException.notFound("Clinic location not found in this organization.");
                }
                if (!multiBranchEnabled && primaryClinicId != null && !primaryClinicId.equals(a.clinicId())) {
                    throw ApiException.forbidden(MULTI_BRANCH_FORBIDDEN);
                }
                if (a.chairId() != null) {
                    boolean chairBelongs = jdbc.sql("""
                                    SELECT EXISTS (
                                        SELECT 1 FROM chairs ch
                                        JOIN clinics c ON c.id = ch.clinic_id
                                        WHERE ch.id = :chairId AND ch.clinic_id = :clinicId AND c.organization_id = :orgId
                                    )
                                    """)
                            .param("chairId", a.chairId())
                            .param("clinicId", a.clinicId())
                            .param("orgId", orgId)
                            .query(Boolean.class)
                            .single();
                    if (!chairBelongs) {
                        throw ApiException.badRequest("Chair does not belong to the specified clinic.");
                    }
                }
                int slotMinutes = a.slotMinutes() == null ? 30 : a.slotMinutes();
                LocalDate validFrom = a.validFrom() == null ? LocalDate.now(clock.withZone(orgZone)) : a.validFrom();
                try {
                    UUID availId = jdbc.sql("""
                            INSERT INTO doctor_availability (doctor_id, clinic_id, chair_id, weekday,
                                                             starts_at, ends_at, slot_minutes, valid_from)
                            VALUES (:doctorId, :clinicId, :chairId, :weekday, :startsAt, :endsAt, :slotMinutes, :validFrom)
                            RETURNING id
                            """)
                            .param("doctorId", doctorId)
                            .param("clinicId", a.clinicId())
                            .param("chairId", a.chairId())
                            .param("weekday", a.weekday())
                            .param("startsAt", a.startsAt())
                            .param("endsAt", a.endsAt())
                            .param("slotMinutes", slotMinutes)
                            .param("validFrom", validFrom)
                            .query(UUID.class)
                            .single();
                    availabilityIds.add(availId);
                } catch (DataIntegrityViolationException ex) {
                    throw ApiException.conflict("Availability overlaps an existing chair or doctor session.");
                }
            }
        }

        if (request.services() != null) {
            for (DoctorServiceInput ds : request.services()) {
                boolean serviceExists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM services WHERE id = :id)")
                        .param("id", ds.serviceId())
                        .query(Boolean.class)
                        .single();
                if (!serviceExists) {
                    throw ApiException.notFound("Service not found in this organization.");
                }
                jdbc.sql("""
                        INSERT INTO doctor_services (doctor_id, service_id, price_paise, duration_minutes)
                        VALUES (:doctorId, :serviceId, :price, :duration)
                        ON CONFLICT (doctor_id, service_id) DO UPDATE
                        SET price_paise = EXCLUDED.price_paise,
                            duration_minutes = EXCLUDED.duration_minutes
                        """)
                        .param("doctorId", doctorId)
                        .param("serviceId", ds.serviceId())
                        .param("price", ds.pricePaise())
                        .param("duration", ds.durationMinutes())
                        .update();
            }
        }

        return new OnboardDoctorResponse(doctorId, orgId, staffUserId, request.displayName().trim(),
                doctorType, staffRole, true, availabilityIds);
    }

    private void setOrgContext(UUID organizationId) {
        jdbc.sql("SELECT set_config('app.org_id', :orgId, true)")
                .param("orgId", organizationId.toString())
                .query(String.class)
                .single();
    }

    private static ApiException conflictUseDeactivate(UUID doctorId, String reason) {
        return ApiException.conflict("Cannot hard-delete doctor because they have " + reason
                + ". Use POST /api/admin/doctors/" + doctorId + "/deactivate instead.");
    }

    private String toJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize branding JSON", ex);
        }
    }

    private static String validateCurrency(String raw) {
        String code = raw.toUpperCase(Locale.ROOT);
        try {
            return Currency.getInstance(code).getCurrencyCode();
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("Invalid ISO 4217 currency code: " + raw);
        }
    }

    private static ZoneId parseTimezone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            throw ApiException.badRequest("Invalid timezone: " + timezone);
        }
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String trimOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
