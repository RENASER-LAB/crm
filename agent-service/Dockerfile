# syntax=docker/dockerfile:1
#
# Imagen del agente (P4).
#
# IMPORTANTE: el contexto de build es la RAIZ del repo, no agent-service/, porque
# el agente lee `vault/`, que vive fuera de su carpeta:
#
#   docker build -f agent-service/Dockerfile -t renaser-agent:local .
#
# No expone puertos al exterior: en compose solo lo alcanza `app` por la red
# interna. El agente no toca el esquema `crm` ni guarda memoria entre llamadas.

# ----------------------------------------------------------------- dependencias
FROM python:3.12-slim AS build

COPY --from=ghcr.io/astral-sh/uv:0.5.11 /uv /usr/local/bin/uv

WORKDIR /app
ENV UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy \
    UV_PYTHON_DOWNLOADS=never

# Las dependencias en su propia capa: solo se reinstalan si cambian pyproject o
# uv.lock, no cada vez que se toca una linea de codigo.
COPY agent-service/pyproject.toml agent-service/uv.lock ./
RUN uv sync --frozen --no-dev --no-install-project

# Ahora si el proyecto. --frozen: falla si uv.lock no cuadra, en vez de resolver
# versiones distintas a las probadas.
COPY agent-service/src/ ./src/
COPY agent-service/app.py ./
RUN uv sync --frozen --no-dev

# ------------------------------------------------------------------------ codex
# El CLI de Codex (suscripcion de ChatGPT, spec 028), con la MISMA version que el generador de landings. Se instala
# aqui, con Node, y al runtime solo pasa el binario nativo (estatico, musl) que trae el paquete: sin Node, sin npm, sin apt.
FROM node:22-bookworm-slim AS codex
ARG CODEX_VERSION=0.167.0
RUN npm install --prefix /opt/codex --omit=dev --no-audit --no-fund --loglevel=error "@openai/codex@${CODEX_VERSION}" \
 && npm cache clean --force \
 # El paquete trae el binario nativo en @openai/codex-linux-<arq>/vendor/<arq>-unknown-linux-musl (x64 o arm64).
 && mkdir -p /opt/codex-nativo \
 && cp -a /opt/codex/node_modules/@openai/codex-linux-*/vendor/*-unknown-linux-musl/. /opt/codex-nativo/ \
 && /opt/codex-nativo/bin/codex --version

# --------------------------------------------------------------------- runtime
FROM python:3.12-slim AS runtime

# Va en pareja con el TZ del backend. Si una cambia y la otra no, los horarios
# que el agente lee del contexto no cuadran con los que calcula Spring.
ENV TZ=America/Lima
RUN apt-get update \
 && apt-get install -y --no-install-recommends tzdata \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system agente \
 && useradd --system --gid agente --home /app agente

WORKDIR /app

COPY --from=build /app/.venv /app/.venv
COPY --from=codex /opt/codex-nativo /opt/codex
RUN ln -s /opt/codex/bin/codex /usr/local/bin/codex \
 # Si la version no corre en esta base (libc, libstdc++), el build falla aqui y no en produccion.
 && codex --version \
 # CODEX_HOME: las sesiones de ChatGPT (auth.json) van en volumenes con escritura (compose: agentes-codex y agentes-codex-chat).
 && mkdir -p /app/codex /app/codex-chat && chown agente:agente /app/codex /app/codex-chat
COPY agent-service/app.py ./
COPY agent-service/src/ ./src/
# Conocimiento curado por marketing. Solo lectura para el agente.
COPY vault/ /vault/

ENV PATH="/app/.venv/bin:$PATH" \
    PYTHONUNBUFFERED=1 \
    # Explicitos a proposito. La imagen base ya trae LANG=C.UTF-8, pero dejarlo
    # escrito evita que un cambio de base rompa el clasificador en silencio: todo
    # el texto que maneja (nombres de evento, tildes, "·") pasa por aqui.
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    PYTHONUTF8=1 \
    PYTHONIOENCODING=utf-8 \
    AGENT_VAULT_PATH=/vault \
    AGENTES_CODEX_HOME=/app/codex \
    # 127.0.0.1 es el default del codigo (red privada en local). Dentro de un
    # contenedor eso rechaza a `app`: aqui tiene que escuchar en todas.
    AGENT_HOST=0.0.0.0 \
    AGENT_PORT=8000

USER agente
EXPOSE 8000

# La imagen no trae curl ni wget; python si, y hace el GET de verdad.
HEALTHCHECK --interval=15s --timeout=5s --retries=5 --start-period=20s \
  CMD ["python", "-c", "import urllib.request,sys; sys.exit(0) if urllib.request.urlopen('http://localhost:8000/health', timeout=4).status == 200 else sys.exit(1)"]

CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8000"]
