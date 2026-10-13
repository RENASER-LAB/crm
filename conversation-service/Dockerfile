FROM ghcr.io/astral-sh/uv:0.12.10@sha256:2bb3ebca0a796a155094a27773d290c4b074572e6107f171d88d086682fd2500 AS uv
FROM python:3.12-slim@sha256:78387bc3881b8273120a12ebe6c1ab22b018ccc2c9adf565ae1ac9b536e184ea
COPY --from=uv /uv /uvx /bin/
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy PYTHONUNBUFFERED=1 PYDANTIC_AI_NO_BANNER=1
WORKDIR /app
COPY pyproject.toml uv.lock ./
RUN uv sync --locked --no-dev --no-install-project
COPY src ./src
COPY migrations ./migrations
COPY tools ./tools
RUN uv sync --locked --no-dev
RUN useradd --uid 10001 --no-create-home --shell /usr/sbin/nologin conversation
USER conversation
EXPOSE 8010
CMD ["/app/.venv/bin/uvicorn", "renaser_conversacion.api.app:app", "--host", "0.0.0.0", "--port", "8010"]
