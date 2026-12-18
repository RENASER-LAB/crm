"""Datos ficticios para comprobar la bandeja con el worker real y el canal simulado de pila-grupos."""
import os
import sys
from pathlib import Path
from urllib.parse import urlsplit

from pydantic import SecretStr

cs = Path(__file__).resolve().parents[2] / "conversation-service"
sys.path[:0] = [str(cs / "src"), str(cs / "tests"), str(cs / "tests/integration")]
from test_recorridos_ofrece import MASTER, Tienda, seleccion_de_pago
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings

url = os.environ["E2E_BOT_DB_URL"]
esquema = os.environ["E2E_BOT_ESQUEMA"]
if urlsplit(url).hostname != "127.0.0.1" or urlsplit(url).port != 15434 or not esquema.startswith("e2e_grupos_"):
    raise SystemExit("Solo para la pila local de ensayo")
almacen = Almacen(Settings(environment="test", database_url=SecretStr(url), database_schema=esquema))
almacen.abrir()
try:
    t = Tienda(almacen, {"ambito": "renaser", "id": os.environ["E2E_CUENTA_ID"]})
    t.evento("Masterclass del Alquimista", MASTER, definicion=seleccion_de_pago())
    t.evento("Taller gratuito de Liderazgo", [("Online", "Virtual", None, "grat2345")], gratuito=True)
finally:
    almacen.cerrar()
