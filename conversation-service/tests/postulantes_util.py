"""Ayudas de prueba de los postulantes de EX (specs 007 y 014): firma, cuerpos del contrato v1 y v2 y un
EX al otro lado de `httpx.MockTransport`. Números y nombres ficticios."""

import copy
import json
import time
from datetime import UTC, datetime, timedelta

import httpx
from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.contrato_ex import EsperaEX
from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.infraestructura import ex_simulado
from renaser_conversacion.infraestructura.ex import PREFIJO, PREFIJO_V2, ClienteEX, firma_valida, firmar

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


def vinculacion(telefono=TELEFONO, refs=("post-A",), motivo="ACTIVACION", nombre="Ana") -> dict:
    """`POST /v1/ex/vinculaciones` (spec 034): EX vincula sin mensaje al encender los avisos en el portal."""
    return {
        "telefono": telefono,
        "nombre": nombre,
        "motivo": motivo,
        "postulaciones": [{"postulacionRef": r, "vacante": f"Vacante {r}"} for r in refs],
        "consentimiento": {"texto": CONSENTIMIENTO, "version": "2.0", "aceptadoEn": ahora().isoformat()},
    }


def recordatorio(
    telefono=TELEFONO, recordatorio_id=None, plataforma="Indeed", vacante_id=29, **cambios
) -> dict:
    """`POST /v1/ex/recordatorios` (V97 de EX): el WhatsApp a un invitado de Drive que no postuló."""
    return {
        "recordatorioId": str(recordatorio_id or nuevo_id()),
        "telefono": telefono,
        "nombre": "Ana",
        "vacante": "Asistente contable",
        "vacanteId": vacante_id,
        "plataforma": plataforma,
    } | cambios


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


def app_ex(almacen, modo="fake", version=1) -> TestClient:
    ajustes = almacen.settings.model_copy(update={"ex_mode": modo, "ex_version": version})
    return TestClient(crear_app(ajustes, almacen))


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
        self.anuncios: list[tuple[str, dict]] = []
        self.colas: dict[str, list] = {}
        # Fábricas: una respuesta httpx no se reutiliza entre peticiones.
        self.por_defecto = {
            "/vinculos": lambda: vinculo_ok("post-A"),
            "/novedades": lambda: httpx.Response(200, json={"novedades": [novedad()]}),
            "/bajas": lambda: httpx.Response(204),
            "/anuncios": lambda: httpx.Response(200, json={"esperas": []}),
            "/recordatorios/resultado": lambda: httpx.Response(204),
        }

    def responder(self, ruta: str, *respuestas):
        self.colas.setdefault(ruta, []).extend(respuestas)
        return self

    def rutas(self) -> list[str]:
        return [r for r, _ in self.peticiones]

    def __call__(self, request: httpx.Request) -> httpx.Response:
        path = request.url.path
        assert path.startswith((PREFIJO, PREFIJO_V2)) and request.method == "POST"
        assert firma_valida(
            SALIDA.encode(),
            request.headers["X-Renaser-Marca"],
            request.headers["X-Renaser-Firma"],
            path,
            request.content,
        )
        ruta = path.removeprefix(PREFIJO).removeprefix(PREFIJO_V2)
        # La búsqueda de anuncios perdidos va aparte: precede a casi cualquier turno y las pruebas de
        # cada flujo miran sus propias llamadas.
        (self.anuncios if ruta == "/anuncios" else self.peticiones).append(
            (ruta, json.loads(request.content))
        )
        cola = self.colas.get(ruta)
        respuesta = cola.pop(0) if cola else self.por_defecto[ruta]
        if isinstance(respuesta, Exception):
            raise respuesta
        return respuesta if isinstance(respuesta, httpx.Response) else respuesta()

    def cliente(self, **opciones) -> ClienteEX:
        return ClienteEX(
            "https://ex.invalid", SecretStr(SALIDA), transport=httpx.MockTransport(self), **opciones
        )


# ------------------------------------------------------------------ contrato v2 (spec 014)

FIXTURES = ex_simulado.cargar_fixtures()


def contexto_json(ref="pw_" + "a" * 32, fixture: str | None = None, **cambios) -> dict:
    """Un `200` de `/contexto` con referencia (C-3): el de un fixture del EX simulado o el por defecto."""
    momento = datetime.now(UTC)
    fixtures = {ref: FIXTURES[fixture]} if fixture else {}
    datos = json.loads(ex_simulado.contexto(ref, fixtures, None, momento).model_dump_json())
    for clave, valor in cambios.items():
        destino, *ruta = clave.split("__")
        nodo = datos
        for paso in [destino, *ruta][:-1]:
            nodo = nodo[paso]
        nodo[[destino, *ruta][-1]] = copy.deepcopy(valor)
    return datos


def resumen_json(
    ref,
    titulo="Vacante de prueba",
    distintivo=None,
    situacion="ACTIVA",
    resultado=None,
    convocatoria="PUBLICADA",
) -> dict:
    return {
        "postulacionRef": ref,
        "vacante": {"titulo": titulo, "distintivo": distintivo},
        "situacion": situacion,
        "resultado": resultado,
        "convocatoria": convocatoria,
        "actualizadaEn": ahora().isoformat(),
    }


def listado_json(*resumenes, cursor=None) -> dict:
    return {"postulaciones": list(resumenes), "cursor": cursor, "consultadoEn": ahora().isoformat()}


def evento(
    telefono=TELEFONO,
    ref="post-A",
    tipo="RESULTADO",
    resultado="NO_CONTINUA",
    revision=1,
    evento_id=None,
    autorizado=True,
    caduca_horas: float = 20,
    correccion=False,
    explicacion=None,
) -> dict:
    """Un evento final de EX (`POST /v1/ex/resultados`, C-4)."""
    ocurrido = ahora() - timedelta(minutes=5)
    cuerpo = {
        "eventoId": str(evento_id or nuevo_id()),
        "tipo": tipo,
        "telefono": telefono,
        "postulacionRef": ref,
        "nombre": "Ana",
        "vacante": "Asistente Contable",
        "ocurridoEn": ocurrido.isoformat(),
        "aviso": {
            "autorizado": autorizado,
            "caducaEn": (ocurrido + timedelta(hours=caduca_horas)).isoformat(),
        },
        "cierraVinculo": tipo == "RESULTADO",
    }
    if tipo == "RESULTADO":
        cuerpo["resultado"] = {
            "tipo": resultado,
            "fecha": ocurrido.isoformat(),
            "revision": revision,
            "explicacion": explicacion,
            "esCorreccion": correccion,
            "consultableHasta": (ocurrido + timedelta(days=30)).isoformat(),
        }
    else:
        cuerpo["convocatoria"] = {"cerradaEn": ocurrido.isoformat(), "revision": revision}
    return cuerpo
