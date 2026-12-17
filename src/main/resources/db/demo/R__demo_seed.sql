-- Demo clinics for local development and Postman testing. BrightSmile, Sharma and Patel are fictional;
-- FacioMax (at the end) is Dr. Sunil Dutt's real clinic, with no patient data.
-- Repeatable and idempotent: re-running never duplicates rows or resets counters.

INSERT INTO organizations (id, slug, name, branding, timezone, currency)
VALUES ('11111111-1111-1111-1111-111111111111', 'brightsmile', 'BrightSmile Dental Care',
        '{"appName": "BrightSmile Dental", "bookingPrefix": "BS", "patientPrefix": "P", "primaryColor": "#2B7DE9"}',
        'Asia/Kolkata', 'INR')
ON CONFLICT (id) DO NOTHING;

INSERT INTO clinics (id, organization_id, name, address_line, city, pincode, phone, latitude, longitude)
VALUES ('22222222-2222-2222-2222-222222222222', '11111111-1111-1111-1111-111111111111',
        'BrightSmile Dental Care, Koregaon Park', 'Shop 4, Palm Grove Arcade, Koregaon Park', 'Pune', '411001',
        '+91 20 4000 1234', 18.536200, 73.893800)
ON CONFLICT (id) DO NOTHING;

-- Mon-Fri 09:00-20:00, Sat 09:00-14:00, Sunday closed (no row).
INSERT INTO clinic_hours (id, clinic_id, weekday, opens_at, closes_at)
SELECT ('66666666-6666-6666-6666-00000000000' || d)::uuid, '22222222-2222-2222-2222-222222222222', d,
       TIME '09:00', CASE WHEN d = 6 THEN TIME '14:00' ELSE TIME '20:00' END
FROM generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;

INSERT INTO chairs (id, clinic_id, name) VALUES
    ('33333333-3333-3333-3333-333333333331', '22222222-2222-2222-2222-222222222222', 'Chair 1'),
    ('33333333-3333-3333-3333-333333333332', '22222222-2222-2222-2222-222222222222', 'Chair 2')
ON CONFLICT (id) DO NOTHING;

INSERT INTO doctors (id, organization_id, display_name, doctor_type, calendar_color, qualifications, specialty,
                     registration_number, experience_years, bio)
VALUES ('44444444-4444-4444-4444-444444444441', '11111111-1111-1111-1111-111111111111', 'Dr. Ananya Kulkarni',
        'owner', '#2B7DE9', 'BDS, MDS (Prosthodontics)', 'Dentist & Prosthodontist', 'MH-DEMO-0001', 12,
        'Gentle, patient-first dental care with 12 years of experience in restorative and cosmetic dentistry.')
ON CONFLICT (id) DO NOTHING;

-- Dr. Ananya works on Chair 1: Mon-Fri 09:00-20:00, Sat 09:00-14:00, 30-minute slots.
INSERT INTO doctor_availability (id, doctor_id, clinic_id, chair_id, weekday, starts_at, ends_at, slot_minutes, valid_from)
SELECT ('77777777-7777-7777-7777-00000000000' || d)::uuid, '44444444-4444-4444-4444-444444444441',
       '22222222-2222-2222-2222-222222222222', '33333333-3333-3333-3333-333333333331', d,
       TIME '09:00', CASE WHEN d = 6 THEN TIME '14:00' ELSE TIME '20:00' END, 30, DATE '2026-01-01'
FROM generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;

INSERT INTO services (id, organization_id, code, name, category, description, duration_minutes, price_paise, default_sittings, sort_order) VALUES
    ('55555555-5555-5555-5555-555555555501', '11111111-1111-1111-1111-111111111111', 'consultation', 'Consultation & Check-up', 'General',
     'Full oral examination, digital X-ray review and a personalised treatment plan.', 30, 50000, 1, 1),
    ('55555555-5555-5555-5555-555555555502', '11111111-1111-1111-1111-111111111111', 'cleaning', 'Teeth Cleaning', 'General',
     'Scaling and polishing to remove plaque and tartar.', 45, 120000, 1, 2),
    ('55555555-5555-5555-5555-555555555503', '11111111-1111-1111-1111-111111111111', 'whitening', 'Teeth Whitening', 'Cosmetic',
     'In-clinic whitening for a brighter smile in one visit.', 60, 600000, 1, 3),
    ('55555555-5555-5555-5555-555555555504', '11111111-1111-1111-1111-111111111111', 'fillings', 'Fillings', 'General',
     'Tooth-coloured composite fillings for cavities.', 45, 150000, 1, 4),
    ('55555555-5555-5555-5555-555555555505', '11111111-1111-1111-1111-111111111111', 'root-canal', 'Root Canal Treatment', 'General',
     'Painless rotary root canal treatment to save an infected tooth.', 90, 500000, 2, 5),
    ('55555555-5555-5555-5555-555555555506', '11111111-1111-1111-1111-111111111111', 'braces', 'Braces & Clear Aligners', 'Orthodontics',
     'Orthodontic consultation and adjustments for braces and clear aligners.', 45, 100000, 1, 6),
    ('55555555-5555-5555-5555-555555555507', '11111111-1111-1111-1111-111111111111', 'implants', 'Dental Implants', 'Surgery',
     'Implant consultation and planning to replace missing teeth.', 60, 200000, 3, 7),
    ('55555555-5555-5555-5555-555555555508', '11111111-1111-1111-1111-111111111111', 'crowns', 'Crowns & Bridges', 'Cosmetic',
     'Natural-looking crowns and bridges to restore damaged or missing teeth.', 60, 450000, 2, 8),
    ('55555555-5555-5555-5555-555555555509', '11111111-1111-1111-1111-111111111111', 'extraction', 'Tooth Extraction', 'Surgery',
     'Simple and surgical extractions, including wisdom teeth.', 45, 150000, 1, 9),
    ('55555555-5555-5555-5555-555555555510', '11111111-1111-1111-1111-111111111111', 'kids', 'Kids'' Dentistry', 'Kids',
     'Friendly check-ups, fluoride and sealants for children.', 30, 60000, 1, 10)
ON CONFLICT (id) DO NOTHING;

INSERT INTO code_counters (organization_id, kind, next_value) VALUES
    ('11111111-1111-1111-1111-111111111111', 'booking', 1001),
    ('11111111-1111-1111-1111-111111111111', 'patient', 1)
ON CONFLICT (organization_id, kind) DO NOTHING;

-- Two more fictional clinics matching the clinicbook app's dr-sharma and dr-patel flavors.
-- The app sends its flavor's tenantId as the slug.
INSERT INTO organizations (id, slug, name, branding, timezone, currency) VALUES
    ('c1000000-0000-0000-0000-000000000001', 'dr-sharma', 'Sharma Dental Care',
     '{"appName": "Sharma Dental", "bookingPrefix": "SD", "patientPrefix": "P", "primaryColor": "#00897B"}',
     'Asia/Kolkata', 'INR'),
    ('c2000000-0000-0000-0000-000000000001', 'dr-patel', 'Patel Smile Studio',
     '{"appName": "Smile Studio", "bookingPrefix": "PS", "patientPrefix": "P", "primaryColor": "#6A3FB5"}',
     'Asia/Kolkata', 'INR')
ON CONFLICT (id) DO NOTHING;

INSERT INTO clinics (id, organization_id, name, address_line, city, pincode, phone) VALUES
    ('c1000000-0000-0000-0000-000000000002', 'c1000000-0000-0000-0000-000000000001',
     'Sharma Dental Care, Ashok Nagar', '14 Residency Road, Ashok Nagar', 'Bengaluru', '560025', '+91 80 4000 5678'),
    ('c2000000-0000-0000-0000-000000000002', 'c2000000-0000-0000-0000-000000000001',
     'Patel Smile Studio, CG Road', '3rd Floor, Orion Arcade, CG Road', 'Ahmedabad', '380009', '+91 79 4000 9012')
ON CONFLICT (id) DO NOTHING;

-- Sharma: Mon-Sat 09:00-20:00. Patel: Mon-Sat 09:00-20:30. Sunday closed.
INSERT INTO clinic_hours (id, clinic_id, weekday, opens_at, closes_at)
SELECT (c.prefix || '-0000-0000-0001-00000000000' || d)::uuid, c.clinic_id, d, TIME '09:00', c.closes_at
FROM (VALUES ('c1000000', 'c1000000-0000-0000-0000-000000000002'::uuid, TIME '20:00'),
             ('c2000000', 'c2000000-0000-0000-0000-000000000002'::uuid, TIME '20:30')) AS c(prefix, clinic_id, closes_at)
CROSS JOIN generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;

INSERT INTO chairs (id, clinic_id, name) VALUES
    ('c1000000-0000-0000-0000-000000000003', 'c1000000-0000-0000-0000-000000000002', 'Chair 1'),
    ('c2000000-0000-0000-0000-000000000003', 'c2000000-0000-0000-0000-000000000002', 'Chair 1')
ON CONFLICT (id) DO NOTHING;

INSERT INTO doctors (id, organization_id, display_name, doctor_type, calendar_color, qualifications, specialty,
                     registration_number, experience_years, bio) VALUES
    ('c1000000-0000-0000-0000-000000000004', 'c1000000-0000-0000-0000-000000000001', 'Dr. Rohit Sharma',
     'owner', '#00897B', 'BDS, MDS (Orthodontics)', 'Dentist & Orthodontist', 'KA-DEMO-0001', 15,
     'Helps children and adults get straighter, healthier smiles with braces and clear aligners.'),
    ('c2000000-0000-0000-0000-000000000004', 'c2000000-0000-0000-0000-000000000001', 'Dr. Meera Patel',
     'owner', '#6A3FB5', 'BDS, MDS (Endodontics)', 'Dentist & Endodontist', 'GJ-DEMO-0001', 9,
     'Specialises in saving natural teeth with painless root canals and natural-looking cosmetic smiles.')
ON CONFLICT (id) DO NOTHING;

INSERT INTO doctor_availability (id, doctor_id, clinic_id, chair_id, weekday, starts_at, ends_at, slot_minutes, valid_from)
SELECT (c.prefix || '-0000-0000-0002-00000000000' || d)::uuid, (c.prefix || '-0000-0000-0000-000000000004')::uuid,
       (c.prefix || '-0000-0000-0000-000000000002')::uuid, (c.prefix || '-0000-0000-0000-000000000003')::uuid, d,
       TIME '09:00', c.ends_at, 30, DATE '2026-01-01'
FROM (VALUES ('c1000000', TIME '20:00'), ('c2000000', TIME '20:30')) AS c(prefix, ends_at)
CROSS JOIN generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;

-- Same service menu as BrightSmile; ids are derived from the clinic and service code so re-runs never duplicate.
INSERT INTO services (id, organization_id, code, name, category, description, duration_minutes, price_paise,
                      default_sittings, sort_order)
SELECT md5(o.id::text || s.code)::uuid, o.id, s.code, s.name, s.category, s.description, s.duration_minutes,
       s.price_paise, s.default_sittings, s.sort_order
FROM services s
CROSS JOIN (VALUES ('c1000000-0000-0000-0000-000000000001'::uuid),
                   ('c2000000-0000-0000-0000-000000000001'::uuid)) AS o(id)
WHERE s.organization_id = '11111111-1111-1111-1111-111111111111'
ON CONFLICT (id) DO NOTHING;

INSERT INTO code_counters (organization_id, kind, next_value) VALUES
    ('c1000000-0000-0000-0000-000000000001', 'booking', 1001),
    ('c1000000-0000-0000-0000-000000000001', 'patient', 1),
    ('c2000000-0000-0000-0000-000000000001', 'booking', 1001),
    ('c2000000-0000-0000-0000-000000000001', 'patient', 1)
ON CONFLICT (organization_id, kind) DO NOTHING;


-- FacioMax Dental-Facial Clinic (Dr. Sunil Dutt), the clinicbook app's faciomax flavor.
-- Every procedure is booked as a Rs 500 consultation; treatment costs are quoted at the visit.
INSERT INTO organizations (id, slug, name, branding, timezone, currency) VALUES
    ('d1000000-0000-0000-0000-000000000001', 'faciomax', 'FacioMax Dental Clinic',
     '{"appName": "FacioMax", "bookingPrefix": "FM", "patientPrefix": "P", "primaryColor": "#1F9E98"}',
     'Asia/Kolkata', 'INR')
ON CONFLICT (id) DO NOTHING;

INSERT INTO clinics (id, organization_id, name, address_line, city, pincode, phone) VALUES
    ('d1000000-0000-0000-0000-000000000002', 'd1000000-0000-0000-0000-000000000001',
     'FacioMax Dental Clinic, Madiwala', 'Madiwala', 'Bengaluru', NULL, '+91 98457 61522')
ON CONFLICT (id) DO NOTHING;

-- Mon-Sat 09:00-20:00, Sunday closed.
INSERT INTO clinic_hours (id, clinic_id, weekday, opens_at, closes_at)
SELECT ('d1000000-0000-0000-0001-00000000000' || d)::uuid, 'd1000000-0000-0000-0000-000000000002', d,
       TIME '09:00', TIME '20:00'
FROM generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;

INSERT INTO chairs (id, clinic_id, name) VALUES
    ('d1000000-0000-0000-0000-000000000003', 'd1000000-0000-0000-0000-000000000002', 'Chair 1')
ON CONFLICT (id) DO NOTHING;

INSERT INTO doctors (id, organization_id, display_name, doctor_type, calendar_color, qualifications, specialty,
                     registration_number, experience_years, bio) VALUES
    ('d1000000-0000-0000-0000-000000000004', 'd1000000-0000-0000-0000-000000000001', 'Dr. Sunil Dutt',
     'owner', '#1F9E98', 'BDS, MDS (Oral & Maxillofacial Surgery)', 'Oral & Maxillofacial Surgeon & Implantologist',
     NULL, 25,
     'Oral and maxillofacial surgeon and implantologist; former Professor and Head of Oral and Maxillofacial '
     'Surgery at several dental colleges.')
ON CONFLICT (id) DO NOTHING;

INSERT INTO doctor_availability (id, doctor_id, clinic_id, chair_id, weekday, starts_at, ends_at, slot_minutes, valid_from)
SELECT ('d1000000-0000-0000-0002-00000000000' || d)::uuid, 'd1000000-0000-0000-0000-000000000004',
       'd1000000-0000-0000-0000-000000000002', 'd1000000-0000-0000-0000-000000000003', d,
       TIME '09:00', TIME '20:00', 30, DATE '2026-01-01'
FROM generate_series(1, 6) AS d
ON CONFLICT (id) DO NOTHING;

-- Codes match the app's faciomax services. Each is a 30-minute, Rs 500 consultation.
INSERT INTO services (id, organization_id, code, name, category, description, duration_minutes, price_paise,
                      default_sittings, sort_order)
SELECT md5('d1000000-0000-0000-0000-000000000001' || s.code)::uuid, 'd1000000-0000-0000-0000-000000000001',
       s.code, s.name, s.category, s.description, 30, 50000, 1, s.sort_order
FROM (VALUES
    ('implants', 'Dental Implants', 'Surgery',
     'Consultation for single, multiple or full-mouth implants to replace missing teeth.', 1),
    ('aligners', 'Clear Aligners', 'Orthodontics',
     'Consultation for clear, removable aligners that straighten teeth.', 2),
    ('veneers', 'Veneers', 'Cosmetic',
     'Consultation for thin porcelain or composite shells that improve the front teeth.', 3),
    ('smile-design', 'Smile Design', 'Cosmetic',
     'Consultation for a planned smile makeover suited to your face.', 4),
    ('fractures', 'Facial & Tooth Fractures', 'Surgery',
     'Consultation for broken teeth and fractures of the jaw and facial bones.', 5),
    ('cysts-tumours', 'Cysts & Tumours', 'Surgery',
     'Consultation for cysts and growths in the jaws and mouth.', 6),
    ('oral-cancer', 'Oral Cancer', 'Surgery',
     'Consultation for screening, biopsy and surgical treatment of mouth cancer.', 7),
    ('rhinoplasty', 'Rhinoplasty', 'Facial',
     'Consultation for nose reshaping surgery.', 8),
    ('orthognathic', 'Orthognathic Surgery', 'Facial',
     'Consultation for corrective jaw surgery.', 9)
) AS s(code, name, category, description, sort_order)
ON CONFLICT (id) DO NOTHING;

INSERT INTO code_counters (organization_id, kind, next_value) VALUES
    ('d1000000-0000-0000-0000-000000000001', 'booking', 1001),
    ('d1000000-0000-0000-0000-000000000001', 'patient', 1)
ON CONFLICT (organization_id, kind) DO NOTHING;

-- Seeded staff accounts for the DoctorsApp (local dev phones; OTP is app.otp.fixed-code = 123456).
INSERT INTO staff_users (id, phone, full_name) VALUES
    ('88888888-8888-8888-8888-000000000001', '+919900000001', 'Dr. Ananya Kulkarni'),
    ('88888888-8888-8888-8888-000000000002', '+919900000002', 'Dr. Rohit Sharma'),
    ('88888888-8888-8888-8888-000000000003', '+919900000003', 'Dr. Meera Patel'),
    ('88888888-8888-8888-8888-000000000004', '+919900000004', 'Dr. Sunil Dutt')
ON CONFLICT (id) DO NOTHING;

UPDATE doctors SET staff_user_id = '88888888-8888-8888-8888-000000000001'
WHERE id = '44444444-4444-4444-4444-444444444441' AND staff_user_id IS NULL;
UPDATE doctors SET staff_user_id = '88888888-8888-8888-8888-000000000002'
WHERE id = 'c1000000-0000-0000-0000-000000000004' AND staff_user_id IS NULL;
UPDATE doctors SET staff_user_id = '88888888-8888-8888-8888-000000000003'
WHERE id = 'c2000000-0000-0000-0000-000000000004' AND staff_user_id IS NULL;
UPDATE doctors SET staff_user_id = '88888888-8888-8888-8888-000000000004'
WHERE id = 'd1000000-0000-0000-0000-000000000004' AND staff_user_id IS NULL;

INSERT INTO memberships (organization_id, staff_user_id, role) VALUES
    ('11111111-1111-1111-1111-111111111111', '88888888-8888-8888-8888-000000000001', 'owner'),
    ('c1000000-0000-0000-0000-000000000001', '88888888-8888-8888-8888-000000000002', 'owner'),
    ('c2000000-0000-0000-0000-000000000001', '88888888-8888-8888-8888-000000000003', 'owner'),
    ('d1000000-0000-0000-0000-000000000001', '88888888-8888-8888-8888-000000000004', 'owner')
ON CONFLICT (organization_id, staff_user_id) DO NOTHING;
