"""FAQ heredadas de la bandeja aparte → «Lo que el bot sabe en general» del CRM (spec 011, T028).

Se corre UNA vez, antes de retirar la bandeja aparte (8443). Sin `--aplicar` solo cuenta: las FAQ vigentes que
se publicaron desde la bandeja (fuente `consola`) en la base del bot. Con `--aplicar`, por cada una:

1. la crea en `crm.conocimiento_faq` con `importada_de` = `<fuente>/<entidad>` (y su fila de auditoría
   `FAQ_PUBLICADA`), si no se importó antes;
2. la retira en el bot con un tombstone de su MISMA fuente y entidad (revisión siguiente), por el mismo camino
   que una publicación de la bandeja (`Publicaciones.ingresar`), con una credencial `knowledge:publish` que se
   revoca al terminar.

Después el CRM la publica por su feed como `faq:<id>` y el worker del bot la toma en ≤ 60 s: desde ahí se
edita en Ajustes. Repetirlo no duplica nada: lo ya importado se reutiliza y lo ya retirado no cuenta.

Uso, con `CONVERSATION_DATABASE_URL` (y `CONVERSATION_DATABASE_SCHEMA` si no es el de siempre) del bot en el
entorno, como `tools/operadores.py`:

    CRM_DB_URL=postgresql://USUARIO:CLAVE@HOST:PUERTO/BASE uv run python tools/importar_faq_bandeja.py
    CRM_DB_URL=… uv run python tools/importar_faq_bandeja.py --aplicar
"""

import argparse
import hashlib
import json
import os
from datetime import UTC, datetime
from uuid import UUID

import psycopg
from psycopg.rows import dict_row

from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import digest, nuevo_id
from renaser_conversacion.dominio.publicaciones import TIPO, Publicaciones
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings

APROBADA_POR = "importada-al-crm"


def vigentes(store, fuente: str) -> list[dict]:
    """La última revisión de cada FAQ de esa fuente, si no está retirada."""
    with store.conexion() as conn:
        filas = conn.execute(
            """SELECT DISTINCT ON (ambito, entidad_externa) ambito, fuente, entidad_externa, revision,
                   contenido, retirada, approved_by, entidad_id
            FROM publicacion WHERE fuente=%s ORDER BY ambito, entidad_externa, revision DESC""",
            (fuente,),
        ).fetchall()
    return [f for f in filas if not f["retirada"] and (f["contenido"] or {}).get("type", "FAQ") == "FAQ"]


def id_de_la_bandeja(ambito: str, fuente: str, entidad: str) -> UUID:
    """El `entity_id` que calculaba la bandeja (`sobre.ts:entityIdFor`), por si la fila vieja no lo guardó."""
    b = bytearray(hashlib.sha256("|".join(("publicacion", ambito, fuente, entidad)).encode()).digest()[:16])
    b[6] = (b[6] & 0x0F) | 0x70
    b[8] = (b[8] & 0x3F) | 0x80
    return UUID(bytes=bytes(b))


def pregunta_de(fila: dict) -> str:
    """La bandeja no guardaba la pregunta: se toma de los datos, de la primera palabra o de la entidad."""
    contenido = fila["contenido"] or {}
    palabras = contenido.get("palabras") or []
    for candidata in (
        (contenido.get("facts") or {}).get("pregunta"),
        f"¿{palabras[0].strip()[:1].upper()}{palabras[0].strip()[1:].rstrip('?')}?" if palabras else None,
        fila["entidad_externa"],
    ):
        if candidata and 5 <= len(candidata.strip()) <= 300:
            return candidata.strip()
    return f"Pregunta frecuente: {fila['entidad_externa']}"[:300]


def importar_en_crm(crm, fila: dict) -> UUID:
    clave = f"{fila['fuente']}/{fila['entidad_externa']}"
    previa = crm.execute("SELECT id FROM crm.conocimiento_faq WHERE importada_de=%s", (clave,)).fetchone()
    if previa:
        return previa["id"]
    contenido = fila["contenido"] or {}
    palabras = [p.strip() for p in contenido.get("palabras") or [] if 2 <= len(p.strip()) <= 60][:100]
    respuesta = (contenido.get("respuesta") or "").strip()
    if not palabras or not 5 <= len(respuesta) <= 2000:
        raise SystemExit(
            f"{clave}: palabras o respuesta fuera de las reglas del CRM; créala a mano en Ajustes"
        )
    faq_id, pregunta, ahora = nuevo_id(), pregunta_de(fila), datetime.now(UTC)
    aprobada_por = fila["approved_by"] or APROBADA_POR
    crm.execute(
        """INSERT INTO crm.conocimiento_faq(id, pregunta, palabras, respuesta, revision, retirada,
               aprobada_por, aprobada_en, importada_de)
           VALUES (%s, %s, %s, %s, 1, false, %s, %s, %s)""",
        (faq_id, pregunta, palabras, respuesta, aprobada_por, ahora, clave),
    )
    detalle = {"revision": 1, "pregunta": pregunta, "aprobadaPor": aprobada_por, "importadaDe": clave}
    crm.execute(
        """INSERT INTO crm.auditoria(id, ocurrido_en, actor, accion, entidad, entidad_id, detalle)
           VALUES (gen_random_uuid(), %s, %s, 'FAQ_PUBLICADA', 'FAQ', %s, %s)""",
        (ahora, aprobada_por, faq_id, json.dumps(detalle, ensure_ascii=False)),
    )
    return faq_id


def retirar_en_bot(publicaciones: Publicaciones, principal: dict, fila: dict) -> str:
    ahora = datetime.now(UTC)
    contenido = {"type": "FAQ", **(fila["contenido"] or {})}
    payload = {
        "source": fila["fuente"],
        "external_entity": fila["entidad_externa"],
        "revision": fila["revision"] + 1,
        "published_at": ahora.isoformat().replace("+00:00", "Z"),
        "valid_until": None,
        "retired": True,
        "content": contenido,
        "approved_by": APROBADA_POR,
    }
    sobre = SobreIntegracion(
        schema_version=1,
        event_id=nuevo_id(),
        type=TIPO,
        origin=fila["fuente"],
        occurred_at=ahora,
        ambito=fila["ambito"],
        entity_type="publicacion",
        entity_id=fila["entidad_id"]
        or id_de_la_bandeja(fila["ambito"], fila["fuente"], fila["entidad_externa"]),
        entity_version=payload["revision"],
        correlation_id=nuevo_id(),
        payload=payload,
        payload_hash=digest(payload),
    )
    r = publicaciones.ingresar(principal, sobre, str(sobre.event_id))
    return f"{r.estado}{' (' + r.reason + ')' if r.reason else ''}"


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--crm-db",
        default=os.environ.get("CRM_DB_URL"),
        help="URL de PostgreSQL del CRM (esquema crm); por defecto, la variable CRM_DB_URL",
    )
    parser.add_argument("--fuente", default="consola", help="fuente con la que publicaba la bandeja aparte")
    parser.add_argument("--aplicar", action="store_true", help="importa y retira; sin esto solo cuenta")
    args = parser.parse_args()
    if not args.crm_db:
        parser.error("falta --crm-db (o la variable CRM_DB_URL)")

    store = Almacen(Settings())
    store.abrir()
    try:
        filas = vigentes(store, args.fuente)
        print(f"FAQ vigentes publicadas desde la bandeja aparte (fuente «{args.fuente}»): {len(filas)}")
        for f in filas:
            print(f"  {f['ambito']} · {f['entidad_externa']} · revisión {f['revision']} · {pregunta_de(f)}")
        if not filas or not args.aplicar:
            return
        autenticacion = Autenticacion(store)
        publicaciones = Publicaciones(store)
        for ambito in sorted({f["ambito"] for f in filas}):
            with store.conexion() as conn:
                filas_cuenta = conn.execute("SELECT id FROM cuenta_canal WHERE ambito=%s", (ambito,))
                cuentas = [r["id"] for r in filas_cuenta]
            token = autenticacion.alta_servicio(ambito, ["knowledge:publish"], cuentas)
            try:
                principal = autenticacion.servicio(token)
                for f in (x for x in filas if x["ambito"] == ambito):
                    with psycopg.connect(args.crm_db, row_factory=dict_row) as crm:
                        faq_id = importar_en_crm(crm, f)
                    estado = retirar_en_bot(publicaciones, principal, f)
                    print(f"  {f['entidad_externa']} → CRM {faq_id}; retirada en el bot: {estado}")
            finally:
                autenticacion.revocar_servicio(token)
        print("Listo. El bot toma la versión del CRM en ≤ 60 s; desde ahora se editan en Ajustes.")
    finally:
        store.cerrar()


if __name__ == "__main__":
    main()
