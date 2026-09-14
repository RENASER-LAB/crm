"""Memoria del grafo por hilo (thread_id = evento + asistente).

Postgres, esquema `langgraph`, usuario `agent_app` (docker/init.sql le niega el
esquema `crm`: aunque quisiéramos, no podemos leer la base del CRM).
Si no hay URL o Postgres no responde, memoria en RAM: el servicio arranca igual
y solo pierde el historial al reiniciar.
"""
from __future__ import annotations

import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from langgraph.checkpoint.base import BaseCheckpointSaver
from langgraph.checkpoint.memory import InMemorySaver

log = logging.getLogger(__name__)


@asynccontextmanager
async def abrir_checkpointer(database_url: str | None) -> AsyncIterator[tuple[BaseCheckpointSaver, str]]:
    """Cede (checkpointer, descripción). La descripción se muestra en /health."""
    if not database_url:
        log.warning("AGENT_DATABASE_URL vacío: memoria en RAM")
        yield InMemorySaver(), "memoria"
        return

    from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
    from psycopg.rows import dict_row
    from psycopg_pool import AsyncConnectionPool

    # Los kwargs son los que exige AsyncPostgresSaver (mismos que from_conn_string).
    pool = AsyncConnectionPool(
        conninfo=database_url,
        min_size=1,
        max_size=5,
        open=False,
        kwargs={"autocommit": True, "prepare_threshold": 0, "row_factory": dict_row},
    )
    try:
        await pool.open(wait=True, timeout=5)
        saver = AsyncPostgresSaver(pool)
        await saver.setup()  # crea/migra las tablas en el search_path (esquema langgraph)
    except Exception as exc:
        log.warning("Postgres no disponible (%s): memoria en RAM", exc)
        await pool.close()
        yield InMemorySaver(), "memoria (postgres no disponible)"
        return

    try:
        yield saver, "postgres"
    finally:
        await pool.close()
