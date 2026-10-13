import hashlib
import hmac

from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.settings import Settings


def test_sin_dsn_no_hay_ready_ni_ack_en_memoria():
    settings = Settings(environment="test", database_url="")
    raw = b'{"object":"whatsapp_business_account","entry":[]}'
    firma = (
        "sha256="
        + hmac.new(settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256).hexdigest()
    )
    with TestClient(crear_app(settings)) as client:
        assert client.get("/health/live").status_code == 200
        assert client.get("/health/ready").status_code == 503
        response = client.post("/webhooks/whatsapp", content=raw, headers={"x-hub-signature-256": firma})
        assert response.status_code == 503 and response.json()["retryable"]
