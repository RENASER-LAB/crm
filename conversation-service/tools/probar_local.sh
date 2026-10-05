#!/usr/bin/env bash
# Verifica el incremento disponible contra PostgreSQL local y dobles de CRM/Meta/IA.
set -euo pipefail

directorio_servicio="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd -- "$directorio_servicio"
interprete="$directorio_servicio/.venv/bin/python"

if [[ ! -x "$interprete" || ! -x .venv/bin/pytest || ! -x .venv/bin/ruff ]]; then
  printf '%s\n' 'Falta el entorno de desarrollo. Ejecuta uv sync --locked --python 3.12 en conversation-service.' >&2
  exit 1
fi

# Fijar el destino evita heredar una URL de CRM o una base remota del entorno.
export TEST_DATABASE_URL='postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation'
export CONVERSATION_ENVIRONMENT=test
export CONVERSATION_MODEL_MODE=fake
export CONVERSATION_CHANNEL_MODE=fake
export PYDANTIC_AI_NO_BANNER=1

printf '%s\n' 'Prueba local: PostgreSQL en 127.0.0.1:15434; CRM, modelo y canal simulados.'
.venv/bin/ruff check src tests tools
.venv/bin/ruff format --check src tests tools
.venv/bin/pytest tests -q --tb=short
"$interprete" tools/demo_autonomia.py
printf '%s\n' 'Incremento local verificado. La integración CRM, la bandeja humana y la migración siguen pendientes.'
