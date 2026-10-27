"""EX simulado del contrato v2 (spec 014, C-9): `/contexto` sin red.

Cada postulación consultable del número tiene un contexto: el del fichero de fixtures si alguno
coincide con su `postulacionRef` (igual, o como prefijo seguido de «-», para que cada corrida use su
propia referencia: `fx-vencida-51987…` toma `fx-vencida`), o uno por defecto: «Vacante de prueba» con
horario y requisitos publicados, remuneración y beneficios NO_PUBLICADO, tres etapas y una prueba del
puesto HABILITADA y CRONOMETRADA de 90 minutos que se puede empezar hasta dentro de 2 días.

Un resultado o un cierre de convocatoria que EX haya enviado por `/v1/ex/resultados` (y el bot
guardó) se refleja en el contexto, como haría el EX real. El contexto por defecto es solo para un
vínculo activo: una postulación cerrada sin resultado conocido (cierre legado) no se lista.

Las fechas del fichero pueden ser relativas: `@ahora`, `@ahora+2d`, `@ahora-90m` o `@lima+2d 23:59`
(ese día a esa hora de Lima).
"""

import json
import re
from datetime import UTC, datetime, timedelta, timezone
from pathlib import Path

from renaser_conversacion.dominio.contrato_ex import ContextoEX, ListadoEX, Resumen

FIXTURES = Path(__file__).with_name("ex_fake_contextos.json")
ENLACE = "https://portal.renaser.example/mis-procesos"
# Lima no tiene horario de verano desde 1994: un desfase fijo evita depender de tzdata.
LIMA = timezone(timedelta(hours=-5), "America/Lima")
POR_PAGINA = 9
INSTRUCCIONES = "Resolver la prueba del puesto. Tienes 90 minutos desde que confirmes el inicio."
INGRESO = "Inicia sesión con tu correo y tu contraseña de siempre y abre la vacante en «Mis procesos»."
TERMINADO_RECIENTE = timedelta(days=30)
_AHORA = re.compile(r"^@ahora(?:([+-])(\d+)([dhm]))?$")
_LIMA = re.compile(r"^@lima(?:([+-])(\d+)d)? (\d{2}):(\d{2})$")
_UNIDADES = {"d": "days", "h": "hours", "m": "minutes"}


def _resolver(valor, momento: datetime):
    if isinstance(valor, dict):
        return {k: _resolver(v, momento) for k, v in valor.items()}
    if isinstance(valor, list):
        return [_resolver(v, momento) for v in valor]
    if isinstance(valor, str) and valor.startswith("@"):
        if m := _AHORA.match(valor):
            delta = timedelta(**{_UNIDADES[m[3]]: int(m[2])}) if m[1] else timedelta()
            return (momento + delta if m[1] != "-" else momento - delta).isoformat()
        if m := _LIMA.match(valor):
            dias = int(m[2] or 0) * (-1 if m[1] == "-" else 1)
            dia = (momento.astimezone(LIMA) + timedelta(days=dias)).date()
            return datetime(dia.year, dia.month, dia.day, int(m[3]), int(m[4]), tzinfo=LIMA).isoformat()
    return valor


def cargar_fixtures(ruta: str = "") -> dict[str, dict]:
    """Los contextos del fichero por clave. Un fichero que no existe o no se lee no detiene el bot."""
    try:
        datos = json.loads(Path(ruta or FIXTURES).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return dict(datos.get("contextos") or {})


def fixture_de(fixtures: dict[str, dict], ref: str) -> dict | None:
    if ref in fixtures:
        return fixtures[ref]
    candidatas = [k for k in fixtures if ref.startswith(k + "-")]
    return fixtures[max(candidatas, key=len)] if candidatas else None


def _campo(texto: str | None = None, estado: str | None = None) -> dict:
    return {"estado": estado or ("PUBLICADO" if texto else "NO_PUBLICADO"), "texto": texto}


def por_defecto(momento: datetime) -> dict:
    dia = (momento.astimezone(LIMA) + timedelta(days=2)).date()
    empezar = datetime(dia.year, dia.month, dia.day, 23, 59, tzinfo=LIMA)
    return {
        "consultadoEn": momento.isoformat(),
        "actualizadoEn": momento.isoformat(),
        "revisionContexto": 1,
        "vacante": {
            "ref": "vac-prueba",
            "titulo": "Vacante de prueba",
            "empresa": None,
            "distintivo": "Lima · Presencial",
            "convocatoria": {"estado": "PUBLICADA", "cerradaEn": None, "revision": 1},
            "ficha": {
                "descripcion": _campo("Apoyarás al equipo de prueba en tareas administrativas."),
                "proposito": _campo(estado="NO_APLICA"),
                "responsabilidades": _campo("• Registrar documentos\n• Atender consultas internas"),
                "requisitos": _campo("• Secundaria completa\n• Manejo básico de Excel"),
                "ubicacion": _campo("Lima"),
                "modalidad": _campo("Presencial"),
                "horario": _campo("Lunes a viernes, de 9:00 a 18:00."),
                "remuneracion": _campo(),
                "tipoContrato": _campo(),
                "beneficios": _campo(),
            },
        },
        "procedimiento": [
            {
                "codigo": "PERFIL_INTEGRAL",
                "nombre": "Evaluación inicial",
                "explicacion": "Respondes preguntas sobre tu experiencia y tus intereses.",
                "orden": 1,
                "estado": "HECHA",
            },
            {
                "codigo": "PRUEBA_PUESTO",
                "nombre": "Prueba del puesto",
                "explicacion": "Resuelves un caso parecido al trabajo real.",
                "orden": 2,
                "estado": "ACTUAL",
            },
            {
                "codigo": "DECISION",
                "nombre": "Decisión final",
                "explicacion": "El equipo revisa todo tu proceso y decide.",
                "orden": 3,
                "estado": "PREVISTA",
            },
        ],
        "situacion": {
            "estado": "ACTIVA",
            "etapaCodigo": "PRUEBA_PUESTO",
            "momento": "TURNO_CANDIDATO",
            "titulo": "Prueba del puesto habilitada",
            "texto": "El cronómetro empieza cuando confirmes y no se detiene al cerrar la página.",
            "actualizadaEn": momento.isoformat(),
        },
        "accion": {
            "tipo": "PRUEBA_PUESTO",
            "estado": "HABILITADA",
            "instrucciones": INSTRUCCIONES,
            "ingreso": INGRESO,
            "enlace": ENLACE,
            "modalidad": "CRONOMETRADA",
            "duracionMinutos": 90,
            "plazoDias": None,
            "empezarAntesDe": empezar.isoformat(),
            "iniciadaEn": None,
            "entregarAntesDe": None,
            "zonaHoraria": "America/Lima",
        },
        "resultado": None,
    }


TEXTOS_FINALES = {
    "CONTRATADO": ("Proceso finalizado", "Tu postulación terminó con tu contratación."),
    "NO_CONTINUA": ("Proceso finalizado", "En esta ocasión tu postulación no continuará en el proceso."),
    "CERRADA": ("Postulación cerrada", "Tu postulación se cerró."),
}


def contexto(ref: str, fixtures: dict, guardado: dict | None, momento: datetime) -> ContextoEX:
    """El contexto de una postulación, con lo que EX ya comunicó por eventos (resultado y convocatoria)."""
    base = _resolver(fixture_de(fixtures, ref) or por_defecto(momento), momento)
    base = json.loads(json.dumps(base)) | {"postulacionRef": ref, "consultadoEn": momento.isoformat()}
    if guardado and guardado.get("convocatoria_revision") and guardado.get("convocatoria_cerrada_en"):
        base["vacante"]["convocatoria"] = {
            "estado": "CERRADA",
            "cerradaEn": guardado["convocatoria_cerrada_en"].isoformat(),
            "revision": guardado["convocatoria_revision"],
        }
    if guardado and guardado.get("resultado_tipo"):
        titulo, texto = TEXTOS_FINALES[guardado["resultado_tipo"]]
        base["situacion"] = {
            "estado": "FINAL",
            "etapaCodigo": base["situacion"].get("etapaCodigo"),
            "momento": None,
            "titulo": titulo,
            "texto": texto,
            "actualizadaEn": guardado["resultado_fecha"].isoformat(),
        }
        base["accion"] = None
        base["resultado"] = {
            "tipo": guardado["resultado_tipo"],
            "fecha": guardado["resultado_fecha"].isoformat(),
            "revision": guardado["resultado_revision"],
            "explicacion": guardado.get("resultado_explicacion"),
            "esCorreccion": bool(guardado.get("resultado_correccion")),
            "consultableHasta": guardado["consultable_hasta"].isoformat(),
        }
        base["actualizadoEn"] = max(
            datetime.fromisoformat(base["actualizadoEn"]), guardado["resultado_fecha"]
        ).isoformat()
    return ContextoEX.model_validate(base)


def resumen(c: ContextoEX) -> Resumen:
    return Resumen(
        postulacionRef=c.postulacionRef,
        vacante={"titulo": c.vacante.titulo, "distintivo": c.vacante.distintivo},
        situacion=c.situacion.estado,
        resultado=c.resultado.tipo if c.resultado else None,
        convocatoria=c.vacante.convocatoria.estado,
        actualizadaEn=c.actualizadoEn,
    )


def listado(contextos: list[ContextoEX], cursor: str | None, momento: datetime) -> ListadoEX | None:
    """Página de 9 en 9 con un cursor opaco; None si el cursor no es de este número."""
    desde = 0
    if cursor is not None:
        if not re.fullmatch(r"fake:[0-9]{1,4}", cursor) or int(cursor[5:]) >= len(contextos):
            return None
        desde = int(cursor[5:])
    pagina = contextos[desde : desde + POR_PAGINA]
    siguiente = desde + POR_PAGINA
    return ListadoEX(
        postulaciones=[resumen(c) for c in pagina],
        cursor=f"fake:{siguiente}" if siguiente < len(contextos) else None,
        consultadoEn=momento.astimezone(UTC),
    )


def consultables(conn, telefono: str, fixtures: dict, momento: datetime) -> dict[str, ContextoEX]:
    """Los contextos que el número puede consultar (C-2), de la postulación más reciente a la más antigua.

    Una postulación con el vínculo ACTIVO tiene su contexto (el del fichero o el de por defecto). Una
    cerrada solo es consultable como finalizada: con el resultado que EX comunicó por
    `/v1/ex/resultados` o con un contexto del fichero en situación FINAL. Un cierre legado
    (`PROCESO_TERMINADO` por `/v1/ex/revocaciones`) sin resultado conocido no se presenta como una
    postulación en curso: EX no la lista, y el bot contesta «sin procesos activos» (punto 25)."""
    guardados = {
        r["postulacion_ref"]: r
        for r in conn.execute(
            "SELECT * FROM postulacion_ex WHERE telefono=%s ORDER BY created_at", (telefono,)
        ).fetchall()
    }
    vinculos = conn.execute(
        """SELECT postulacion_ref, bool_or(estado='ACTIVO') AS activo, max(created_at) AS desde
        FROM vinculo_postulante WHERE telefono=%s AND (estado='ACTIVO' OR (motivo_cierre='PROCESO_TERMINADO'
        AND cerrado_at>now()-%s)) GROUP BY postulacion_ref ORDER BY desde DESC, postulacion_ref""",
        (telefono, TERMINADO_RECIENTE),
    ).fetchall()
    activas = {r["postulacion_ref"] for r in vinculos if r["activo"]}
    refs = [r["postulacion_ref"] for r in vinculos]
    for ref, g in guardados.items():
        if g["resultado_tipo"] and g["consultable_hasta"] > datetime.now(UTC) and ref not in refs:
            refs.append(ref)
    contextos = {}
    for ref in refs:
        guardado = guardados.get(ref)
        if (guardado or {}).get("cancelado_en"):
            continue
        c = contexto(ref, fixtures, guardado, momento)
        if ref in activas or c.situacion.estado == "FINAL":
            contextos[ref] = c
    return contextos
