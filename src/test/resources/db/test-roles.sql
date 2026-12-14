-- Same split as production: Flyway runs as the container superuser (owner), the API as app_api.
CREATE ROLE app_api LOGIN PASSWORD 'app_api_test';
