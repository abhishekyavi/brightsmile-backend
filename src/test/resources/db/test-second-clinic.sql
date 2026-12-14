-- A second, unrelated clinic used to prove tenant isolation.
INSERT INTO organizations (id, slug, name, branding)
VALUES ('aaaaaaaa-0000-0000-0000-000000000001', 'othersmile', 'Other Smile Dental', '{"bookingPrefix": "OS"}')
ON CONFLICT (id) DO NOTHING;
INSERT INTO clinics (id, organization_id, name, address_line, city)
VALUES ('aaaaaaaa-0000-0000-0000-000000000002', 'aaaaaaaa-0000-0000-0000-000000000001', 'Other Smile, Nashik', '1 Test Road', 'Nashik')
ON CONFLICT (id) DO NOTHING;
INSERT INTO clinic_hours (id, clinic_id, weekday, opens_at, closes_at)
SELECT ('aaaaaaaa-0000-0000-0001-00000000000' || d)::uuid, 'aaaaaaaa-0000-0000-0000-000000000002', d, TIME '10:00', TIME '18:00'
FROM generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;
INSERT INTO doctors (id, organization_id, display_name)
VALUES ('aaaaaaaa-0000-0000-0000-000000000003', 'aaaaaaaa-0000-0000-0000-000000000001', 'Dr. Test Other')
ON CONFLICT (id) DO NOTHING;
INSERT INTO doctor_availability (id, doctor_id, clinic_id, weekday, starts_at, ends_at, valid_from)
SELECT ('aaaaaaaa-0000-0000-0002-00000000000' || d)::uuid, 'aaaaaaaa-0000-0000-0000-000000000003',
       'aaaaaaaa-0000-0000-0000-000000000002', d, TIME '10:00', TIME '18:00', DATE '2026-01-01'
FROM generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;
INSERT INTO services (id, organization_id, code, name, duration_minutes, price_paise)
VALUES ('aaaaaaaa-0000-0000-0000-000000000004', 'aaaaaaaa-0000-0000-0000-000000000001', 'consultation', 'Other Consultation', 30, 40000)
ON CONFLICT (id) DO NOTHING;
