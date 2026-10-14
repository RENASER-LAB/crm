"""Ayudas de prueba de los postulantes de EX (spec 007): firma, cuerpos del contrato y un EX al otro
lado de `httpx.MockTransport`. Números y nombres ficticios."""

import json
import time
from datetime import timedelta

import httpx
from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.contrato_ex import EsperaEX
from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.infraestructura.ex import PREFIJO, ClienteEX, firma_valida, firmar

ENTRADA = "solo-desarrollo-ex-entrada"
SALIDA = "solo-desarrollo-ex-salida"
TELEFONO = "+51987654321"
INTERLOCUTOR = TELEFONO[1:]
CONSENTIMIENTO = "Acepto que RENASER me escriba por WhatsApp sobre esta postulación."


def cuerpo_json(datos) -> bytes:
    return json.dumps(datos, ensure_ascii=False, separators=(",", ":")).encode()


def cabeceras(ruta: str, cuerpo: bytes, secreto: str = ENTRADA, marca: int | None = None) -> dict:
    marca_txt = str(int(time.time()) if marca is None else marca)
    return {
        "Content-Type": "application/json",
        "X-Renaser-Marca": marca_txt,
        "X-Renaser-Firma": firmar(secreto.encode(), marca_txt, ruta, cuerpo),
    }


def llamar(client: TestClient, ruta: str, datos, **firma) -> httpx.Response:
    cuerpo = datos if isinstance(datos, bytes) else cuerpo_json(datos)
    return client.post(ruta, content=cuerpo, headers=cabeceras(ruta, cuerpo, **firma))


def espera(telefono=TELEFONO, ref="post-A", horas: float = 24) -> dict:
    return {
        "telefono": telefono,
        "postulacionRef": ref,
        "caducaEn": (ahora() + timedelta(hours=horas)).isoformat(),
        "consentimiento": {
            "tipo": "WHATSAPP",
            "version": "1.0",
            "texto": CONSENTIMIENTO,
            "aceptadoEn": ahora().isoformat(),
        },
    }


def aviso(telefono=TELEFONO, ref="post-A", tipo="PRUEBA_DISPONIBLE", aviso_id=None, texto=None) -> dict:
    return {
        "avisoId": str(aviso_id or nuevo_id()),
        "telefono": telefono,
        "postulacionRef": ref,
        "tipo": tipo,
        "nombre": "Ana",
        "vacante": "Asistente Contable",
        "texto": texto
        or "Ana, ya puedes rendir tu prueba del puesto. Entra en el portal, en «Mis procesos».",
    }


def revocacion(telefono=TELEFONO, ref="post-A", motivo="DEJAR_DE_RECIBIR") -> dict:
    return {"telefono": telefono, "postulacionRef": ref, "motivo": motivo}


def anunciar(almacen, telefono=TELEFONO, ref="post-A", horas: float = 24):
    PostulantesEX(almacen).esperar(EsperaEX.model_validate(espera(telefono, ref, horas)))


def mensaje(
    mid: str, texto="Hola, escribo por mi postulación", remitente=INTERLOCUTOR, tipo="text", contenido=None
):
    return Entrada(
        cuenta_externa="111",
        provider_message_id=mid,
        remitente=remitente,
        tipo=tipo,
        texto=texto,
        timestamp=ahora().replace(microsecond=0),
        contenido=contenido or {"text": {"body": texto}},
    )


def app_ex(almacen, modo="fake") -> TestClient:
    return TestClient(crear_app(almacen.settings.model_copy(update={"ex_mode": modo}), almacen))


def novedad(vacante="Asistente Contable", texto="Estamos calificando tus respuestas. Suele tardar poco."):
    return {"vacante": vacante, "titulo": "Calificando", "texto": texto}


def vinculo_ok(*refs, nombre="Ana", novedades=None) -> httpx.Response:
    return httpx.Response(
        200,
        json={
            "postulaciones": [{"postulacionRef": r} for r in refs],
            "nombre": nombre,
            "novedades": [novedad(f"Vacante {r}") for r in refs] if novedades is None else novedades,
        },
    )


class EXHttp:
    """EX del otro lado: comprueba la firma de salida de cada petición y responde lo encolado (o lo
    de siempre). Una excepción encolada se lanza como error de red."""

    def __init__(self):
        self.peticiones: list[tuple[str, dict]] = []
        self.colas: dict[str, list] = {}
        # Fábricas: una respuesta httpx no se reutiliza entre peticiones.
        self.por_defecto = {
            "/vinculos": lambda: vinculo_ok("post-A"),
            "/novedades": lambda: httpx.Response(200, json={"novedades": [novedad()]}),
            "/bajas": lambda: httpx.Response(204),
        }

    def responder(self, ruta: str, *respuestas):
        self.colas.setdefault(ruta, []).extend(respuestas)
        return self

    def rutas(self) -> list[str]:
        return [r for r, _ in self.peticiones]

    def __call__(self, request: httpx.Request) -> httpx.Response:
        path = request.url.path
        assert path.startswith(PREFIJO) and request.method == "POST"
        assert firma_valida(
            SALIDA.encode(),
            request.headers["X-Renaser-Marca"],
            request.headers["X-Renaser-Firma"],
            path,
            request.content,
        )
        ruta = path.removeprefix(PREFIJO)
        self.peticiones.append((ruta, json.loads(request.content)))
        cola = self.colas.get(ruta)
        respuesta = cola.pop(0) if cola else self.por_defecto[ruta]
        if isinstance(respuesta, Exception):
            raise respuesta
        return respuesta if isinstance(respuesta, httpx.Response) else respuesta()

    def cliente(self, **opciones) -> ClienteEX:
        return ClienteEX(
            "https://ex.invalid", SecretStr(SALIDA), transport=httpx.MockTransport(self), **opciones
        )
