# Plan LangGraph para el 16

Decisión tomada: **el servicio de agente entra en la demo.** Este documento es el plan para que quepa en dos días.

---

## 1. Consecuencia inmediata: hay que rebalancear

LangGraph en 48 h solo es viable si **Persona 4 no hace nada más**. Se le quitan la agenda y los códigos.

| | Antes | **Ahora** |
|---|---|---|
| **P1** | Canal | **Canal + agenda de envíos** (todo lo que sale) |
| **P2** | Dominio + filtro | **Dominio + filtro + códigos QR y check-in** (toda la verdad) |
| **P3** | Pantallas | Pantallas (sin cambios) |
| **P4** | Agenda + códigos + agente | **Solo el servicio de agente** |

Queda coherente: P1 es dueño de todo lo saliente, P2 de todo lo que valida, P3 de lo visible, P4 de la inteligencia.

---

## 2. El seguro que hace viable la apuesta

**Spring tiene que funcionar aunque LangGraph no responda.**

```
Spring llama al agente
   ├── responde en < 5 s  → usa su resultado
   └── falla o tarda      → responde con plantilla fija y sigue
```

Esto no es solo resiliencia: es el seguro del cronograma. Si el día 15 el grafo no está, la demo **igual funciona** y el agente se muestra en lo que sí esté listo. Sin este camino alternativo, la apuesta pone en riesgo toda la entrega.

Lo implementa P1 en el Agent Gateway. **Es lo primero que se escribe, antes que el grafo.**

---

## 3. El contrato Spring ↔ LangGraph

Una sola llamada HTTP en red privada. Spring manda el contexto ya armado — **el agente no consulta la base**.

**Petición**
```json
POST /agent/invoke
{
  "thread_id": "evento-23-asistente-928",
  "mensaje": "¿a qué hora empieza?",
  "contexto": {
    "asistente": { "id": "A928", "nombre": "María" },
    "evento": { "id": "E23", "nombre": "Congreso IA",
                "sede": "Centro de Convenciones" },
    "dias": [ { "id": "D1", "fecha": "2026-10-20",
                "inicio": "09:00", "fin": "18:00" } ],
    "inscripcion": { "estado": "CONFIRMADO", "dias": ["D1"] }
  }
}
```

**Respuesta**
```json
{
  "intencion": "CONSULTAR_HORARIO",
  "respuesta": "María, el congreso empieza el lunes 20 a las 9:00.",
  "acciones": [],
  "handoff": false,
  "confianza": 0.94
}
```

Spring **valida** las acciones antes de ejecutarlas. El agente propone; nunca escribe.

> Las herramientas que consultan de vuelta a Spring quedan para después del 16. Con el contexto precargado alcanza para todas las intenciones de la lista.

---

## 4. El grafo

```
START
  │
  ▼
input_guard          longitud, idioma, intento de inyección
  │
  ▼
clasificar           el modelo devuelve UNA intención de la lista cerrada
  │
  ▼
router
  ├── CONFIRMAR_ASISTENCIA ─┐
  ├── CANCELAR_ASISTENCIA   ├─► nodo_accion      (propone acción)
  ├── REENVIAR_QR           │
  ├── SOLICITAR_BAJA       ─┘
  │
  ├── CONSULTAR_HORARIO    ─┐
  ├── CONSULTAR_UBICACION   ├─► nodo_conocimiento (responde desde notas)
  ├── ELEGIR_DIAS          ─┘
  │
  ├── DAR_FEEDBACK          ──► nodo_feedback
  │
  └── FUERA_DE_ALCANCE      ──► nodo_handoff
  │
  ▼
output_guard         ¿mapea a intención permitida? ¿sin datos inventados?
  │
  ▼
resultado_estructurado → END
```

**Las tres barreras que lo mantienen dentro de la política de Meta:**

1. El modelo **clasifica**, no conversa: devuelve una intención de la lista, nunca texto libre sin control.
2. El contenido de las respuestas sale de las **notas curadas** y del contexto que mandó Spring. El modelo elige cuál aplica; no inventa.
3. El `output_guard` bloquea cualquier salida que no mapee a una intención permitida.

**Lista cerrada — no hay categoría "otros":**
```
CONFIRMAR_ASISTENCIA · CANCELAR_ASISTENCIA · ELEGIR_DIAS
CONSULTAR_UBICACION · CONSULTAR_HORARIO · REENVIAR_QR
DAR_FEEDBACK · SOLICITAR_BAJA · FUERA_DE_ALCANCE
```

---

## 5. Estructura del servicio

```
agent-service/
├── pyproject.toml
├── app.py                  FastAPI: POST /agent/invoke, GET /health
└── src/event_agent/
    ├── graph.py            construcción del grafo
    ├── state.py            estado tipado
    ├── nodes.py            los nodos
    ├── schemas.py          Pydantic: entrada, salida, intenciones
    ├── guards.py           input_guard, output_guard
    └── knowledge.py        lectura de las notas del vault
```

**Stack:** Python 3.12 · LangGraph · FastAPI · Pydantic v2 · SDK `anthropic` · modelo `claude-opus-5`.

**Memoria conversacional:** checkpoints de LangGraph en PostgreSQL, **esquema aparte** del CRM. `thread_id = evento + asistente`.

---

## 6. Cronograma de Persona 4

### Día 1 (hoy)
- [ ] Servicio FastAPI con `/agent/invoke` devolviendo respuesta fija ← **súbelo primero**, desbloquea a P1
- [ ] Esquemas Pydantic de entrada y salida (el contrato congelado)
- [ ] Grafo mínimo: `input_guard → clasificar → router → output_guard`
- [ ] Clasificador con la lista cerrada y salida estructurada
- [ ] Nodo de handoff

### Día 2
- [ ] `nodo_conocimiento`: horario y ubicación desde el contexto y las notas
- [ ] `nodo_accion`: propone `CONFIRMAR`, `CANCELAR`, `REENVIAR_QR`, `BAJA`
- [ ] `output_guard` completo
- [ ] Checkpoints en Postgres
- [ ] Resumen de opiniones (segundo grafo, más simple)
- [ ] Integración real con Spring y prueba de punta a punta

### Si el día 2 a mediodía el grafo no clasifica bien
**Se congela ahí.** Se demuestra lo que funciona y Spring usa el camino alternativo para el resto. No se arrastra el riesgo a la mañana del 16.

---

## 7. Recortes obligatorios

Fuera de la demo, sin discusión:

- Herramientas que consulten de vuelta a Spring (el contexto precargado alcanza)
- Subgrafos y agentes múltiples
- Memoria de largo plazo entre eventos
- Evaluaciones automatizadas
- LangSmith (útil, pero no el 16)

---

## 8. Riesgos

| Riesgo | Mitigación |
|---|---|
| El grafo no está el 15 | Camino alternativo de Spring — la demo no depende del agente |
| El clasificador confunde intenciones | Ante duda, `FUERA_DE_ALCANCE` → handoff. Equivocarse hacia el handoff es gratis |
| El modelo responde fuera de la lista | `output_guard` lo bloquea antes de salir |
| Dos lenguajes y dos despliegues | El servicio corre local durante la demo, sin infraestructura extra |
| P4 no alcanza | Ya se le quitaron agenda y códigos. Si igual no alcanza, se recorta a clasificar + handoff |

---

## 9. Lo que se muestra el 16

```
Usuario:  "¿dónde es?"
Agente:   clasifica CONSULTAR_UBICACION → responde desde las notas del evento

Usuario:  "ya no voy a poder ir"
Agente:   clasifica CANCELAR_ASISTENCIA → propone la acción
Spring:   valida, cancela, y BORRA LOS RECORDATORIOS PENDIENTES

Usuario:  "¿me recomiendas un restaurante por la zona?"
Agente:   FUERA_DE_ALCANCE → pasa a una persona
```

El tercer caso es el que hay que mostrar sí o sí: **demuestra que el sistema sabe callarse**, que es justo lo que exige la política de Meta desde enero.
