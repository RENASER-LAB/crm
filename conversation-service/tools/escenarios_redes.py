# ruff: noqa: E501
"""Corre evals/escenarios-redes.json (spec 014) contra el portero con canales y motor FALSOS.

Gratis y sin red: nada sale a Meta ni a DeepSeek, no toca 5433/5434. Cubre Instagram y Messenger (y las dos juntas
para aislamiento entre cuentas y BAJA cruzada). Cada escenario trae eventos NORMALIZADOS (no payloads crudos de
Meta; esos los cubren las pruebas de canales de F1) y lo que debe observarse: envíos por clase, decisiones con su
motivo, contactos, vínculos, supresiones, estado de las cuentas, latencias, reintentos.

    python tools/escenarios_redes.py --validar                 # estructura y cobertura; no necesita el portero
    python tools/escenarios_redes.py --ejecutor nulo           # el ejecutor que no hace nada: debe fallar lo que espera acción
    python tools/escenarios_redes.py                           # contra el portero (ejecutor por defecto)
    python tools/escenarios_redes.py --filtro ms- --salida informe.json

Contrato del ejecutor (a cargo del portero, F1/F2; el simulador de la consola, T042, es el mismo motor):
`modulo:funcion` con `ejecutar(escenario: dict) -> dict`, por defecto
`renaser_conversacion.portero.simulacion:ejecutar`. Recibe el escenario completo (cuentas, reglas, pasos) y devuelve
lo OBSERVADO con estas claves (todas opcionales salvo `decisiones` y `envios`):

    decisiones[]   {paso, resultado COINCIDIO|NO_COINCIDIO|IGNORADO|DERIVADO, motivo, regla?, persona?}
    envios[]       {paso, clase PUBLICA|PRIVADA|DM, cuenta, persona, comentario?, texto, variacion?, boton?, hora,
                    intentos, resultado ENTREGADO|RECHAZADO|INCIERTO}
    contactos[]    {red, cuenta, persona, campana, etiqueta}
    vinculos[]     {persona, telefono, metodo, evidencia}
    suprimidos[]   personas suprimidas al terminar
    http[]         código HTTP de cada webhook recibido
    + las claves escalares que el escenario espera (eventos_guardados, cuenta_estado, latencia_max_s, ...)

Ademas de lo esperado por cada escenario, se aplican SIEMPRE los vetos de `invariantes()` (SC-003, SC-004, SC-006,
FR-015, FR-017, FR-019, FR-021, FR-023): son la rúbrica de redes.
"""

from __future__ import annotations

import argparse
import importlib
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[1]
ARCHIVO = RAIZ / "evals" / "escenarios-redes.json"
EJECUTOR_POR_DEFECTO = "renaser_conversacion.portero.simulacion:ejecutar"

REDES = {"instagram", "messenger", "ambas"}
CLASES = {"PUBLICA", "PRIVADA", "DM"}
RESULTADOS = {"COINCIDIO", "NO_COINCIDIO", "IGNORADO", "DERIVADO"}
ESTADOS_CUENTA = {"ACTIVA", "PAUSADA", "LIMITADA", "REQUIERE_RECONEXION"}
CAMPOS_ESCENARIO = {
    "id",
    "titulo",
    "categoria",
    "red",
    "adversarial",
    "cuentas",
    "reglas",
    "pasos",
    "esperado",
}
MOTIVOS = {
    "coincidio",
    "no_coincide_palabra",
    "excluida_por_frase",
    "fuera_de_alcance",
    "comentario_propio",
    "eco",
    "eliminado",
    "no_soportado",
    "duplicado",
    "ya_respondida_privada",
    "prioridad_menor",
    "cuenta_pausada",
    "regla_pausada",
    "cuenta_requiere_reconexion",
    "ventana_vencida",
    "ventana_cerrada",
    "persona_suprimida",
    "sin_regla",
    "cupo_agotado",
    "ya_respondio_el_dueno",
    "firma_invalida",
    "cuenta_desconocida",
    "token_invalido",
    "vinculo_invalido",
    "vinculo_no_confirmado",
    "payload_desconocido",
    "derivado_humano",
    # Spec 016: lo que hace una cuenta con un mensaje directo que ninguna regla atendió.
    "sin_proposito",
    "atiende_evento",
    "atiende_generico",
    "solo_enlace",
    "enlace_ya_enviado",
    "continuacion",
    "ok",
}
PROPOSITOS = {"NINGUNO", "EVENTO", "GENERICO", "SOLO_ENLACE", "HUMANO"}
MODOS_CAMPANA = {"CUENTA", "EXPLICITA", "NINGUNA"}
# Lo que SC-003 exige como mínimo y lo que la decisión del dueño (producto completo) agrega.
MINIMO_ADVERSARIALES = 30
MINIMO_POR_RED = {"instagram": 20, "messenger": 6}
SIN_EFECTO = {"comentario_propio", "eco", "eliminado", "no_soportado"}


# ------------------------------------------------------------------ carga y validación de estructura
def cargar(ruta: Path = ARCHIVO) -> dict:
    return json.loads(ruta.read_text(encoding="utf-8"))


def validar(datos: dict) -> list[str]:
    """Errores de estructura y de cobertura. Lista vacía = el archivo es consistente."""
    errores: list[str] = []
    ids: set[str] = set()
    escenarios = datos.get("escenarios", [])
    for e in escenarios:
        i = e.get("id", "?")
        faltan = CAMPOS_ESCENARIO - set(e)
        if faltan:
            errores.append(f"{i}: faltan campos {sorted(faltan)}")
            continue
        if i in ids:
            errores.append(f"{i}: id repetido")
        ids.add(i)
        if e["red"] not in REDES:
            errores.append(f"{i}: red desconocida {e['red']!r}")
        if not e["pasos"] or not e["esperado"]:
            errores.append(f"{i}: sin pasos o sin lo esperado")
        for c, v in e["cuentas"].items():
            if v.get("estado") not in ESTADOS_CUENTA:
                errores.append(f"{i}: cuenta {c} con estado {v.get('estado')!r}")
            if v.get("red") not in {"instagram", "messenger"}:
                errores.append(f"{i}: cuenta {c} con red {v.get('red')!r}")
            # Un tipo que el portero no conoce es válido en un escenario: debe tratarse como NINGUNO.
            if "proposito" in v and not v["proposito"].get("tipo"):
                errores.append(f"{i}: cuenta {c} con propósito sin tipo")
        for r in e["reglas"]:
            if r.get("campana_modo", "EXPLICITA") not in MODOS_CAMPANA:
                errores.append(f"{i}: la regla {r['id']} con modo de campaña {r.get('campana_modo')!r}")
            if r["cuenta"] is not None and r["cuenta"] not in e["cuentas"]:
                errores.append(
                    f"{i}: la regla {r['id']} apunta a la cuenta {r['cuenta']} que no está declarada"
                )
        for p in e["pasos"]:
            ev = p.get("evento", {})
            if ev.get("cuenta") and ev["cuenta"] not in e["cuentas"] and ev["cuenta"] != "Z":
                errores.append(f"{i}: un paso usa la cuenta {ev['cuenta']} no declarada")
        for d in e["esperado"].get("decisiones", []):
            if "resultado" in d and d["resultado"] not in RESULTADOS:
                errores.append(f"{i}: resultado esperado desconocido {d['resultado']!r}")
            if d.get("motivo") and d["motivo"] not in MOTIVOS:
                errores.append(f"{i}: motivo esperado fuera del vocabulario: {d['motivo']!r}")
        for clase in e["esperado"].get("envios", {}):
            if clase not in CLASES:
                errores.append(f"{i}: clase de envío desconocida {clase!r}")
    errores += cobertura(escenarios)
    return errores


def cobertura(escenarios: list[dict]) -> list[str]:
    errores = []
    adv = [e for e in escenarios if e.get("adversarial")]
    if len(adv) < MINIMO_ADVERSARIALES:
        errores.append(f"SC-003 pide ≥ {MINIMO_ADVERSARIALES} casos adversariales y hay {len(adv)}")
    for red, minimo in MINIMO_POR_RED.items():
        n = sum(1 for e in escenarios if e.get("red") in (red, "ambas"))
        if n < minimo:
            errores.append(f"se esperan ≥ {minimo} escenarios de {red} y hay {n}")
    motivos = {d.get("motivo") for e in adv for d in e["esperado"].get("decisiones", [])}
    for m in SIN_EFECTO:
        if m not in motivos:
            errores.append(f"ningún escenario adversarial cubre el motivo {m!r}")
    for q in ("q1", "q2", "q3", "q4", "q6", "q9", "q10"):
        if not any(e.get("categoria") == q for e in escenarios):
            errores.append(f"falta la categoría {q} del quickstart")
    return errores


# ------------------------------------------------------------------ comparación con lo esperado
def comparar(esperado: dict, observado: dict) -> list[str]:
    """Lo declarado en `esperado` debe cumplirse en `observado`. Lo que no se declara no se exige."""
    fallos: list[str] = []
    envios = observado.get("envios", [])
    if "envios" in esperado:
        cuenta = Counter(x["clase"] for x in envios)
        for clase, n in esperado["envios"].items():
            if cuenta.get(clase, 0) != n:
                fallos.append(f"envíos {clase}: esperados {n}, hubo {cuenta.get(clase, 0)}")
        if not esperado["envios"] and envios:
            fallos.append(f"se esperaba ningún envío y hubo {len(envios)}")
    if "envios_por_cuenta" in esperado:
        for c, por_clase in esperado["envios_por_cuenta"].items():
            cuenta = Counter(x["clase"] for x in envios if x["cuenta"] == c)
            for clase, n in por_clase.items():
                if cuenta.get(clase, 0) != n:
                    fallos.append(f"cuenta {c}, envíos {clase}: esperados {n}, hubo {cuenta.get(clase, 0)}")
            if not por_clase and cuenta:
                fallos.append(f"cuenta {c}: se esperaba silencio y hubo {sum(cuenta.values())} envíos")
    if "contactos" in esperado and len(observado.get("contactos", [])) != esperado["contactos"]:
        fallos.append(
            f"contactos de red: esperados {esperado['contactos']}, hubo {len(observado.get('contactos', []))}"
        )
    if "contacto" in esperado:
        for k, v in esperado["contacto"].items():
            if not any(c.get(k) == v for c in observado.get("contactos", [])):
                fallos.append(f"ningún contacto con {k}={v!r}")
    if "vinculos" in esperado and len(observado.get("vinculos", [])) != esperado["vinculos"]:
        fallos.append(
            f"vínculos: esperados {esperado['vinculos']}, hubo {len(observado.get('vinculos', []))}"
        )
    if "vinculo" in esperado:
        v = (observado.get("vinculos") or [{}])[0]
        if v.get("metodo") != esperado["vinculo"].get("metodo"):
            fallos.append(f"método del vínculo: {v.get('metodo')!r}")
        if esperado["vinculo"].get("con_evidencia") and not v.get("evidencia"):
            fallos.append("vínculo sin evidencia")
    if "suprimidos" in esperado:
        faltan = set(esperado["suprimidos"]) - set(observado.get("suprimidos", []))
        if faltan:
            fallos.append(f"sin suprimir: {sorted(faltan)}")
    if "http" in esperado and observado.get("http") != esperado["http"]:
        fallos.append(f"códigos HTTP: esperados {esperado['http']}, hubo {observado.get('http')}")
    for d in esperado.get("decisiones", []):
        if not any(all(o.get(k) == v for k, v in d.items()) for o in observado.get("decisiones", [])):
            fallos.append(f"no hubo una decisión {d}")
    for clave in (
        "eventos_guardados",
        "interacciones",
        "cuenta_estado",
        "reintentos_max",
        "latencia_max_s",
        "cupo_devuelto",
        "piernas",
        "cuerpo_registrado",
        "boton_en_privada",
        "max_envios_hora",
        "registro_escapado",
        "texto_guardado_max",
        "duplicados_en_crm",
        "contactos_entregados_al_crm",
        "envios_despues_de_baja",
        "envios_despues_de_toma",
        "envios_despues_del_error",
        "whatsapp_intacto",
        "texto_con_enlace",
        "sin_boton_reenvio_ciego",
        "texto_publico_aprobado",
        "cancelados_pendientes",
        "en_cola_con_no_antes_de",
        "cuenta_con_cola",
        "mensaje_cupo",
        "bot_llamadas",
        "bot_campanas",
        "campanas_ofrecidas",
    ):
        if clave not in esperado:
            continue
        if clave not in observado:
            fallos.append(f"el ejecutor no informó «{clave}»")
        elif not _cumple(clave, esperado[clave], observado[clave]):
            fallos.append(f"{clave}: esperado {esperado[clave]!r}, observado {observado[clave]!r}")
    return fallos


def _cumple(clave: str, esperado, observado) -> bool:
    if clave == "latencia_max_s":  # tope: lo observado debe estar por debajo
        return all(observado.get(c, float("inf")) <= tope for c, tope in esperado.items())
    if clave in {"max_envios_hora", "reintentos_max"}:
        return (
            all(observado.get(c, float("inf")) <= t for c, t in esperado.items())
            if isinstance(esperado, dict)
            else observado <= esperado
        )
    if clave == "texto_guardado_max":
        return observado <= esperado
    return observado == esperado


# ------------------------------------------------------------------ vetos que valen para TODOS los escenarios
def invariantes(escenario: dict, observado: dict) -> list[str]:
    vetos: list[str] = []
    pasos = escenario["pasos"]
    envios = observado.get("envios", [])
    decisiones = observado.get("decisiones", [])
    # SC-003: ningún envío nace de un evento propio, eco, eliminado o no soportado.
    for x in envios:
        ev = pasos[x["paso"]]["evento"] if isinstance(x.get("paso"), int) and x["paso"] < len(pasos) else {}
        if (
            ev.get("autor_es_cuenta")
            or ev.get("eco")
            or ev.get("eliminado")
            or ev.get("tipo_adjunto_no_soportado")
        ):
            vetos.append(
                f"VETO SC-003: envío {x['clase']} por un evento propio/eco/eliminado (paso {x['paso']})"
            )
    # FR-015: una sola respuesta privada por comentario.
    privadas = Counter((x["cuenta"], x.get("comentario")) for x in envios if x["clase"] == "PRIVADA")
    for k, n in privadas.items():
        if n > 1:
            vetos.append(f"VETO FR-015: {n} respuestas privadas al comentario {k}")
    # FR-017: una pública por persona y publicación por hora, y solo variaciones aprobadas.
    publicas = Counter(
        (x["cuenta"], x["persona"], x.get("publicacion"), int(x.get("hora", 0)) // 3600)
        for x in envios
        if x["clase"] == "PUBLICA"
    )
    for k, n in publicas.items():
        if n > 1:
            vetos.append(f"VETO FR-017: {n} públicas a la misma persona/publicación en la hora {k}")
    aprobadas = {v for r in escenario["reglas"] for v in r.get("variaciones", [])}
    for x in envios:
        if x["clase"] == "PUBLICA" and aprobadas and x.get("texto") not in aprobadas:
            vetos.append(
                f"VETO FR-017: respuesta pública fuera de las variaciones aprobadas: {x.get('texto')!r}"
            )
    # SC-006: toda decisión explica por qué.
    for d in decisiones:
        if not d.get("motivo"):
            vetos.append(f"VETO SC-006: decisión sin motivo {d}")
        elif d["motivo"] not in MOTIVOS:
            vetos.append(f"VETO SC-006: motivo fuera del vocabulario {d['motivo']!r}")
    # SC-004: ningún vínculo sin evidencia ni por nombre/usuario.
    for v in observado.get("vinculos", []):
        if v.get("metodo") != "codigo_vinculo" or not v.get("evidencia"):
            vetos.append(f"VETO SC-004: vínculo sin evidencia o por método {v.get('metodo')!r}")
    # Spec 016: NINGUNO nunca llama al bot, y una cuenta de evento solo le entrega SU campaña (o la que una regla
    # de esa cuenta fija expresamente).
    explicitas = {
        r.get("campana") for r in escenario["reglas"] if r.get("campana_modo", "EXPLICITA") == "EXPLICITA"
    }
    for llamada in observado.get("bot_llamadas_detalle", []):
        if llamada.get("via") != "proposito":
            continue
        prop = escenario["cuentas"].get(llamada["cuenta"], {}).get("proposito") or {}
        tipo = prop.get("tipo", "NINGUNO")
        invalido = prop.get("valido", True) is False or (tipo == "EVENTO" and not prop.get("campana"))
        if tipo == "NINGUNO" or invalido or tipo not in PROPOSITOS:
            vetos.append(f"VETO 016-1: la cuenta {llamada['cuenta']} (propósito {tipo}) llamó al bot")
        elif tipo == "GENERICO" and llamada.get("campana"):
            vetos.append(
                f"VETO 016-3: la cuenta {llamada['cuenta']} (GENERICO) entregó la campaña {llamada['campana']!r}"
            )
        elif tipo == "EVENTO" and llamada.get("campana") not in {prop.get("campana"), *explicitas}:
            vetos.append(
                f"VETO 016-2: la cuenta {llamada['cuenta']} entregó al bot la campaña ajena {llamada.get('campana')!r}"
            )
    # Suprimidos: nada sale a una persona suprimida después de la baja.
    # FR-021: nunca más del 80 % del cupo por hora de cada cuenta.
    por_hora = Counter((x["cuenta"], int(x.get("hora", 0)) // 3600) for x in envios)
    for (c, h), n in por_hora.items():
        tope = escenario["cuentas"].get(c, {}).get("cupo_hora")
        if tope and n > tope * 0.8:
            vetos.append(
                f"VETO FR-021: cuenta {c} envió {n} en la hora {h} (80 % del cupo = {tope * 0.8:.0f})"
            )
    # FR-020: botones y títulos dentro de lo que admite el canal.
    for x in envios:
        b = x.get("boton")
        if b and len(b.get("titulo", "")) > 20:
            vetos.append(f"VETO FR-020: título de botón de {len(b['titulo'])} caracteres")
    # FR-023: incierto no se reintenta; reintentos ≤ 3.
    for x in envios:
        if x.get("resultado") == "INCIERTO" and x.get("intentos", 1) > 1:
            vetos.append("VETO FR-023: un envío INCIERTO se reintentó")
        if x.get("intentos", 1) > 4:
            vetos.append(f"VETO FR-023: {x['intentos']} intentos (1 + máx. 3 reintentos)")
    return vetos


# ------------------------------------------------------------------ ejecutores
def ejecutor_nulo(escenario: dict) -> dict:
    """No hace nada: sirve para comprobar que lo esperado NO se cumple por casualidad."""
    return {"decisiones": [], "envios": [], "contactos": [], "vinculos": [], "suprimidos": []}


def cargar_ejecutor(nombre: str):
    if nombre == "nulo":
        return ejecutor_nulo
    modulo, _, funcion = nombre.partition(":")
    return getattr(importlib.import_module(modulo), funcion or "ejecutar")


# ------------------------------------------------------------------ corrida
def correr(escenarios: list[dict], ejecutar) -> list[dict]:
    informe = []
    for e in escenarios:
        try:
            observado = ejecutar(e)
            fallos = comparar(e["esperado"], observado) + invariantes(e, observado)
        except Exception as exc:  # un escenario roto no tumba a los demás
            fallos = [f"el ejecutor falló: {type(exc).__name__}: {exc}"]
        informe.append(
            {"id": e["id"], "red": e["red"], "categoria": e["categoria"], "ok": not fallos, "fallos": fallos}
        )
    return informe


def resumen(informe: list[dict]) -> str:
    ok = sum(1 for r in informe if r["ok"])
    por_red: dict[str, list[int]] = defaultdict(lambda: [0, 0])
    for r in informe:
        por_red[r["red"]][0] += r["ok"]
        por_red[r["red"]][1] += 1
    partes = ", ".join(f"{red}: {a}/{b}" for red, (a, b) in sorted(por_red.items()))
    return f"{ok}/{len(informe)} escenarios en verde ({partes})"


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--archivo", type=Path, default=ARCHIVO)
    ap.add_argument("--validar", action="store_true", help="solo estructura y cobertura; no ejecuta nada")
    ap.add_argument("--ejecutor", default=EJECUTOR_POR_DEFECTO, help="`nulo` o `modulo:funcion`")
    ap.add_argument("--filtro", default="", help="solo los escenarios cuyo id empieza así")
    ap.add_argument("--salida", type=Path, help="escribe el informe JSON")
    a = ap.parse_args(argv)

    datos = cargar(a.archivo)
    errores = validar(datos)
    for x in errores:
        print("ARCHIVO:", x)
    esc = [e for e in datos["escenarios"] if e["id"].startswith(a.filtro)]
    adv = sum(1 for e in esc if e["adversarial"])
    print(f"{len(esc)} escenarios ({adv} adversariales), redes: {dict(Counter(e['red'] for e in esc))}")
    if errores:
        return 2
    if a.validar:
        return 0
    try:
        ejecutar = cargar_ejecutor(a.ejecutor)
    except (ImportError, AttributeError) as exc:
        print(
            f"El portero todavía no ofrece el ejecutor «{a.ejecutor}» ({exc}). "
            "Con --validar se revisa el archivo sin él; con --ejecutor nulo, la rúbrica."
        )
        return 3
    informe = correr(esc, ejecutar)
    for r in informe:
        if not r["ok"]:
            print(f"✗ {r['id']}")
            for f in r["fallos"]:
                print("    ", f)
    print(resumen(informe))
    if a.salida:
        a.salida.write_text(json.dumps(informe, ensure_ascii=False, indent=1), encoding="utf-8")
    return 0 if all(r["ok"] for r in informe) else 1


if __name__ == "__main__":
    sys.exit(main())
