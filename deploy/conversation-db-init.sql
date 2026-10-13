-- Rol y esquema del chatbot nuevo (specs/002) DENTRO de la base del CRM. Lo corre el servicio
-- `conversation-db-init` de compose.yaml (perfil chatbot) con el usuario dueño de la base, cada
-- vez que arranca: es idempotente.
--
-- Una sola base, dos dueños que no se pisan:
--   crm           lo migra Flyway con el usuario del CRM. El bot NO tiene permisos ahí.
--   conversacion  lo migra el bot con el rol `conversation`, que es su dueño y no puede más.
-- El bot habla con el CRM solo por la API (/api/integraciones/conversacion/v1), nunca por SQL.
\set ON_ERROR_STOP on
\getenv clave CLAVE_CONVERSACION

SELECT 'CREATE ROLE conversation LOGIN'
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'conversation') \gexec

-- El tope de conexiones protege al CRM: el bot no puede quedarse con las 100 de Postgres.
-- La API y el worker abren hasta 10 cada uno; la migración, una.
ALTER ROLE conversation WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
    CONNECTION LIMIT 25 PASSWORD :'clave';
ALTER ROLE conversation IN DATABASE renaser SET search_path = conversacion;
ALTER ROLE conversation IN DATABASE renaser SET statement_timeout = '30s';
ALTER ROLE conversation IN DATABASE renaser SET idle_in_transaction_session_timeout = '60s';

CREATE SCHEMA IF NOT EXISTS conversacion AUTHORIZATION conversation;
ALTER SCHEMA conversacion OWNER TO conversation;

-- Por si alguien lo concedió a mano: el bot no lee ni escribe tablas del CRM.
SELECT format('REVOKE ALL ON SCHEMA %I FROM conversation', nspname)
FROM pg_namespace WHERE nspname IN ('crm', 'langgraph') \gexec
SELECT format('REVOKE ALL ON ALL TABLES IN SCHEMA %I FROM conversation', nspname)
FROM pg_namespace WHERE nspname IN ('crm', 'langgraph') \gexec
