"""Punto de entrada: `uv run uvicorn app:app --port 8000` (o `uv run python app.py`)."""
import logging

from event_agent.api.app import create_app
from event_agent.settings import get_settings

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")

app = create_app()

if __name__ == "__main__":
    import uvicorn

    s = get_settings()
    uvicorn.run("app:app", host=s.agent_host, port=s.agent_port, reload=True)
