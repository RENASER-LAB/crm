#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export TEST_CRM_JDBC_URL='jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm'
if [[ "${1:-}" == "--completo" ]]; then
  ./mvnw -o -Dspring.test.context.cache.maxSize=6 verify
else
  ./mvnw -o -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=ConversacionOperacionesIT verify
fi
conversation-service/.venv/bin/python conversation-service/tools/probar_integracion_crm.py
