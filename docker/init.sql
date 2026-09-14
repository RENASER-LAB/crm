-- Dos esquemas, dos usuarios, sin permisos cruzados.
CREATE SCHEMA crm;
CREATE SCHEMA langgraph;
CREATE USER crm_app WITH PASSWORD 'crm_app';
CREATE USER agent_app WITH PASSWORD 'agent_app';
GRANT ALL ON SCHEMA crm TO crm_app;
GRANT ALL ON SCHEMA langgraph TO agent_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA crm GRANT ALL ON TABLES TO crm_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA langgraph GRANT ALL ON TABLES TO agent_app;
REVOKE ALL ON SCHEMA crm FROM agent_app;
REVOKE ALL ON SCHEMA langgraph FROM crm_app;
