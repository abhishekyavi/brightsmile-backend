package com.brightsmile.backend.clinic;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.brightsmile.backend.clinic.ClinicDtos.ClinicInfo;
import com.brightsmile.backend.clinic.ClinicDtos.Closure;
import com.brightsmile.backend.clinic.ClinicDtos.DoctorView;
import com.brightsmile.backend.clinic.ClinicDtos.Location;
import com.brightsmile.backend.clinic.ClinicDtos.OpeningHours;
import com.brightsmile.backend.clinic.ClinicDtos.ServiceView;
import com.brightsmile.backend.common.feature.FeatureService;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.common.web.Money;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ClinicService {

    private final JdbcClient jdbc;
    private final Clock clock;
    private final FeatureService featureService;

    public ClinicService(JdbcClient jdbc, Clock clock, FeatureService featureService) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.featureService = featureService;
    }

    public ClinicInfo clinicInfo() {
        TenantContext.Tenant tenant = TenantContext.require();
        record Org(String appName, String currency) {
        }
        Org org = jdbc.sql("SELECT COALESCE(branding->>'appName', name) AS app_name, currency FROM organizations WHERE id = :id")
                .param("id", tenant.organizationId())
                .query((rs, n) -> new Org(rs.getString("app_name"), rs.getString("currency")))
                .single();
        LocalDate today = LocalDate.now(clock.withZone(tenant.zone()));
        boolean multiBranch = featureService.isEnabled(tenant.organizationId(), FeatureService.MULTI_BRANCH);
        String locationSql = """
                SELECT id, name, address_line, city, pincode, phone, latitude, longitude
                FROM clinics WHERE is_active ORDER BY created_at ASC, id ASC
                """ + (multiBranch ? "" : " LIMIT 1");
        List<Location> locations = jdbc.sql(locationSql)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new Location(id, rs.getString("name"), rs.getString("address_line"), rs.getString("city"),
                            rs.getString("pincode"), rs.getString("phone"), rs.getBigDecimal("latitude"),
                            rs.getBigDecimal("longitude"), hours(id), closures(id, today));
                })
                .list();
        return new ClinicInfo(tenant.slug(), tenant.name(), org.appName(), tenant.zone().getId(), org.currency(),
                locations);
    }

    private List<OpeningHours> hours(UUID clinicId) {
        return jdbc.sql("SELECT weekday, opens_at, closes_at FROM clinic_hours WHERE clinic_id = :id ORDER BY weekday, opens_at")
                .param("id", clinicId)
                .query((rs, n) -> {
                    int weekday = rs.getInt("weekday");
                    return new OpeningHours(weekday,
                            DayOfWeek.of(weekday).getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                            rs.getObject("opens_at", LocalTime.class), rs.getObject("closes_at", LocalTime.class));
                })
                .list();
    }

    private List<Closure> closures(UUID clinicId, LocalDate from) {
        return jdbc.sql("""
                SELECT closed_on, reason FROM clinic_closures
                WHERE clinic_id = :id AND closed_on >= :from ORDER BY closed_on LIMIT 30
                """)
                .param("id", clinicId)
                .param("from", from)
                .query((rs, n) -> new Closure(rs.getObject("closed_on", LocalDate.class), rs.getString("reason")))
                .list();
    }

    public List<ServiceView> services() {
        return jdbc.sql("""
                SELECT id, code, name, category, description, duration_minutes, price_paise, default_sittings
                FROM services WHERE is_active ORDER BY sort_order, name
                """)
                .query((rs, n) -> new ServiceView(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getString("name"), rs.getString("category"), rs.getString("description"),
                        rs.getInt("duration_minutes"), rs.getLong("price_paise"),
                        Money.rupees(rs.getLong("price_paise")), rs.getInt("default_sittings")))
                .list();
    }

    public List<DoctorView> doctors(UUID serviceId) {
        if (serviceId != null) {
            requireActiveService(serviceId);
        }
        String sql = """
                SELECT d.id, d.display_name, d.doctor_type::text AS doctor_type, d.qualifications, d.specialty,
                       d.experience_years, d.bio, d.photo_url
                FROM doctors d
                WHERE d.is_active
                """ + (serviceId == null ? "" : """
                  AND (EXISTS (SELECT 1 FROM doctor_services ds WHERE ds.doctor_id = d.id AND ds.service_id = :serviceId)
                       OR NOT EXISTS (SELECT 1 FROM doctor_services ds WHERE ds.doctor_id = d.id))
                """) + """
                ORDER BY CASE d.doctor_type WHEN 'owner' THEN 0 ELSE 1 END, d.display_name
                """;
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        if (serviceId != null) {
            spec = spec.param("serviceId", serviceId);
        }
        return spec.query((rs, n) -> new DoctorView(rs.getObject("id", UUID.class), rs.getString("display_name"),
                rs.getString("doctor_type"), rs.getString("qualifications"), rs.getString("specialty"),
                (Integer) rs.getObject("experience_years", Integer.class), rs.getString("bio"),
                rs.getString("photo_url")))
                .list();
    }

    void requireActiveService(UUID serviceId) {
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM services WHERE id = :id AND is_active)")
                .param("id", serviceId)
                .query(Boolean.class)
                .single();
        if (!exists) {
            throw ApiException.notFound("Service not found");
        }
    }
}
