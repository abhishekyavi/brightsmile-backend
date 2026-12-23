INFO 2026-12-23T17:26:42.354558Z [httpRequest.requestMethod: GET] [httpRequest.status: 200] [httpRequest.responseSize: 610 B] [httpRequest.latency: 93 ms] [httpRequest.userAgent: Chrome 159.0.0.0] https://brightsmile-backend-dev-674105999007.asia-south1.run.app/api/clinics/faciomax/slots?serviceId=80a46b59-b376-ffe9-b909-cc52bb210ecd&date=2027-01-06
INFO 2026-12-23T17:27:35.915346Z [httpRequest.requestMethod: OPTIONS] [httpRequest.status: 200] [httpRequest.responseSize: 507 B] [httpRequest.latency: 5 ms] [httpRequest.userAgent: Chrome 159.0.0.0] https://brightsmile-backend-dev-674105999007.asia-south1.run.app/api/clinics/faciomax/me/appointments
ERROR 2026-12-23T17:27:35.988145Z [httpRequest.requestMethod: POST] [httpRequest.status: 500] [httpRequest.responseSize: 554 B] [httpRequest.latency: 162 ms] [httpRequest.userAgent: Chrome 159.0.0.0] https://brightsmile-backend-dev-674105999007.asia-south1.run.app/api/clinics/faciomax/me/appointments
DEFAULT 2026-12-23T17:27:36.099689Z 2026-12-23T17:27:36.095Z ERROR 1 --- [brightsmile-backend] [io-8080-exec-10] o.a.c.c.C.[.[.[/].[dispatcherServlet] : Servlet.service() for servlet [dispatcherServlet] in context with path [] threw exception [Request processing failed: org.springframework.dao.DataIntegrityViolationException: PreparedStatementCallback; SQL [INSERT INTO appointments (organization_id, booking_code, clinic_id, doctor_id, patient_id, service_id,
DEFAULT 2026-12-23T17:27:36.099694Z chair_id, starts_at, ends_at, status, visit_type, source, concern, price_paise,
DEFAULT 2026-12-23T17:27:36.099696Z created_by_account_id, rescheduled_from_id)
DEFAULT 2026-12-23T17:27:36.099705Z VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'scheduled',
DEFAULT 2026-12-23T17:27:36.099706Z CAST(? AS visit_type), 'patient_app', ?, ?, ?, ?)
DEFAULT 2026-12-23T17:27:36.099708Z RETURNING id
DEFAULT 2026-12-23T17:27:36.099709Z ]; ERROR: insert or update on table "appointments" violates foreign key constraint "appointments_organization_id_clinic_id_fkey"
DEFAULT 2026-12-23T17:27:36.099711Z Detail: Key (organization_id, clinic_id)=(d0fb16ab-7edd-4fb4-98c3-fc706b9a7382, 56e11207-16e3-48d7-9c18-81377318a189) is not present in table "clinics".] with root cause
DEFAULT 2026-12-23T17:27:36.099712Z org.postgresql.util.PSQLException: ERROR: insert or update on table "appointments" violates foreign key constraint "appointments_organization_id_clinic_id_fkey"
DEFAULT 2026-12-23T17:27:36.099713Z Detail: Key (organization_id, clinic_id)=(d0fb16ab-7edd-4fb4-98c3-fc706b9a7382, 56e11207-16e3-48d7-9c18-81377318a189) is not present in table "clinics".
DEFAULT 2026-12-23T17:27:36.099715Z at org.postgresql.core.v3.QueryExecutorImpl.receiveErrorResponse(QueryExecutorImpl.java:2993) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099716Z at org.postgresql.core.v3.QueryExecutorImpl.processResults(QueryExecutorImpl.java:2656) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099717Z at org.postgresql.core.v3.QueryExecutorImpl.execute(QueryExecutorImpl.java:446) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099719Z at org.postgresql.jdbc.PgStatement.executeInternal(PgStatement.java:533) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099720Z at org.postgresql.jdbc.PgStatement.execute(PgStatement.java:449) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099721Z at org.postgresql.jdbc.PgPreparedStatement.executeWithFlags(PgPreparedStatement.java:197) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099722Z at org.postgresql.jdbc.PgPreparedStatement.executeQuery(PgPreparedStatement.java:140) ~[postgresql-42.7.14.jar!/:42.7.14]
DEFAULT 2026-12-23T17:27:36.099724Z at com.zaxxer.hikari.pool.ProxyPreparedStatement.executeQuery(ProxyPreparedStatement.java:52) ~[HikariCP-7.1.0.jar!/:na]
DEFAULT 2026-12-23T17:27:36.099725Z at com.zaxxer.hikari.pool.HikariProxyPreparedStatement.executeQuery(HikariProxyPreparedStatement.java) ~[HikariCP-7.1.0.jar!/:na]
DEFAULT 2026-12-23T17:27:36.099726Z at org.springframework.jdbc.core.JdbcTemplate.lambda$query$0(JdbcTemplate.java:738) ~[spring-jdbc-7.1.0.jar!/:7.1.0]
DEFAULT 2026-12-23T17:27:36.099727Z at org.springframework.jdbc.core.JdbcTemplate.execute(JdbcTemplate.java:670) ~[spring-jdbc-7.1.0.jar!/:7.1.0]
DEFAULT 2026-12-23T17:27:36.099729Z at org.springframework.jdbc.core.JdbcTemplate.query(JdbcTemplate.java:732) ~[spring-jdbc-7.1.0.jar!/:7.1.0]
DEFAULT 2026-12-23T17:27:36.099730Z at org.springframework.jdbc.core.JdbcTemplate.query(JdbcTemplate.java:752) ~[spring-jdbc-7.1.0.jar!/:7.1.0]
