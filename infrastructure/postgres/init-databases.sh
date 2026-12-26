#!/bin/sh
set -eu

echo "[BookFlow PostgreSQL Init] Creating isolated databases and least-privilege application users..."

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "postgres" <<-EOSQL
    DO \$\$
    BEGIN
        IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = '${AUTH_DB_USER}') THEN
            CREATE ROLE ${AUTH_DB_USER} WITH LOGIN PASSWORD '${AUTH_DB_PASSWORD}';
        END IF;
        IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = '${LIBRARY_DB_USER}') THEN
            CREATE ROLE ${LIBRARY_DB_USER} WITH LOGIN PASSWORD '${LIBRARY_DB_PASSWORD}';
        END IF;
    END
    \$\$;

    CREATE DATABASE ${AUTH_DB_NAME} OWNER ${AUTH_DB_USER};
    CREATE DATABASE ${LIBRARY_DB_NAME} OWNER ${LIBRARY_DB_USER};

    REVOKE ALL ON DATABASE ${AUTH_DB_NAME} FROM PUBLIC;
    GRANT CONNECT, TEMPORARY, CREATE ON DATABASE ${AUTH_DB_NAME} TO ${AUTH_DB_USER};

    REVOKE ALL ON DATABASE ${LIBRARY_DB_NAME} FROM PUBLIC;
    GRANT CONNECT, TEMPORARY, CREATE ON DATABASE ${LIBRARY_DB_NAME} TO ${LIBRARY_DB_USER};
EOSQL

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "${AUTH_DB_NAME}" <<-EOSQL
    REVOKE ALL ON SCHEMA public FROM PUBLIC;
    GRANT ALL ON SCHEMA public TO ${AUTH_DB_USER};
EOSQL

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "${LIBRARY_DB_NAME}" <<-EOSQL
    REVOKE ALL ON SCHEMA public FROM PUBLIC;
    GRANT ALL ON SCHEMA public TO ${LIBRARY_DB_USER};
EOSQL

echo "[BookFlow PostgreSQL Init] Successfully initialized ${AUTH_DB_NAME} and ${LIBRARY_DB_NAME} with isolated privileges."
