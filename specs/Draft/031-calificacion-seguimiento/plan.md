# Plan técnico: Calificación y Seguimiento (spec 031)

**Depende de:** spec 030 y Marcas fase 1 (#87, #88), Marcas fase 2 (evento con marca) y la fase 3 de agentes (alcance
`MARCA`, cola de agentes, Validador y bitácora de la spec 028). Se construye sobre esa base, no sobre main de hoy.

**Partes protegidas que toca:** el envío de mensajes (topes, ventana de 24 h, BAJA) y el bot. Ambas con las pruebas y
e2e de siempre. **No toca** la landing, postulantes, pagos (solo lee el estado del pago) ni el mensaje único de la
spec 026.

## Dónde va cada requisito

| Requisito | Dónde | Cómo se prueba |
| --- | --- | --- |
| FR-001, FR-002, FR-003 Puntaje con desglose | CRM, módulo nuevo `seguimiento/`: `dominio/Calificador` (reglas puras) y `PesosDeSeguimiento` (`renaser.seguimiento.pesos.*`) | Pruebas unitarias por señal y por combinación; mismo resultado con los mismos datos |
| FR-004 Excluir BAJA y supresión | `dominio/Elegibilidad` consulta `consent` por puerto | Unitarias + IT con BAJA |
| D-09 Solo tras el mensaje único (+3 días, sin inscripción) | `aplicacion/ListarElegibles` lee `interesados` (spec 026) por puerto | IT con interesado ofrecido hace 2 y 4 días |
| FR-005, FR-006, FR-007 Lectura con IA | `agent-service`: nodo `leer_conversacion` en el grafo `seguimiento` (etiquetas D-02 + ajuste ≤ 10 + frase); contrato `POST /agent/seguimiento` | Pytest sin red con el proveedor falso; guardarraíl de frase real; eval con el modelo real |
| FR-008, D-04 Borrador | Nodo `redactar` del mismo grafo; plantillas de texto por caso (amable «estamos validando tu pago») | Pytest: «ya pagué» → borrador sin oferta; otro evento solo de la misma marca |
| FR-009, D-05 Reglas del canal | Validador del CRM (`agentes/dominio`, reglas nuevas): 24 h → texto libre; si no, plantilla `seguimiento_interes` aprobada; nunca el mismo evento dos veces | Unitarias del Validador |
| FR-010 a FR-012, D-07 Bandeja | CRM `seguimiento/web` + consola `features/seguimiento/` (por marca, filtro por evento, tomar/soltar caso, aprobar/editar/descartar, recalcular con comentario) | IT de la API, Vitest de la pantalla, Playwright |
| FR-013, FR-014 Envío | Reutiliza el camino de envíos al bot (número del evento, topes); recomprobación justo antes | IT: BAJA entre aprobar y enviar → no envía |
| FR-015, FR-016, D-06 Frecuencia y costo | `aplicacion/RecalcularPuntajes` (eventos del CRM + tarea diaria) y `LecturaDiaria` (5:00, top 20 por marca, botón «Analizar»), cola y topes de la spec 028, cache por huella | IT con reloj fijo; prueba de huella sin cambios → no llama a la IA |
| FR-017 Aprendizaje | Tabla `seguimiento_resultado` (puntaje, etiquetas, resultado real) y reporte de acierto por rango | IT |
| FR-018, FR-019 Bitácora y privacidad | Tablas de la spec 028 (`agente_*`) con tipo `SEGUIMIENTO`; sin datos personales en logs; sin búsqueda web | IT + revisión de logs en la e2e |

## Datos

Migración del CRM (siguiente libre al implementar): `seguimiento_puntaje` (interesado, marca, evento, puntaje base,
desglose JSON, ajuste IA, etiquetas JSON, huella, calculado_en), `seguimiento_caso` (estado, tomado_por, tomado_en),
`seguimiento_resultado`. Tipo `SEGUIMIENTO` en `agente_tarea`.

## Contratos

- `contracts/openapi-agent.yaml`: `POST /agent/seguimiento` (contexto del interesado, conversación resumida, señales y
  puntaje base → etiquetas con frase, ajuste, acción y borrador).
- `contracts/openapi-crm.yaml`: `/api/admin/seguimiento*` (lista por marca, caso, tomar/soltar, decisión, recalcular,
  analizar). Descripciones con coma entre comillas.

## E2E

- HTTP bot↔CRM, modo nuevo `seguimiento` en `probar_integracion_crm.py`: interesado de un evento de **pago** y uno
  **gratuito** → calificado → borrador → aprobado → enviado por el número del evento; uno con «ya pagué» → borrador
  amable + «verificar pago»; uno con «no me escriban» → bloqueado.
- Playwright: bandeja por marca, tomar un caso, editar y aprobar, recalcular con comentario.
- Además `numeros`, `interesados`, `bienvenida` y `marcas` en verde.

## Verificación

`scripts/verificar.sh` (CRM, consola, bot y agente) con `pesado.sh`, y las e2e. Memoria: arrancar con ≥ 4 GB libres.

## Notas de la revisión (11/11/2026)

Ver «Decisiones de Ricardo del 11/11/2026» en `spec.md` (D-10 a D-14). Resumen técnico: cola de IA propia con el candado y el tope de la
028; `FrasesDeBaja` (dominio puro) + evento `AsistenteSolicitoBaja` hacia `consent` para la baja; `reclamarEnvio` (UPDATE condicional)
como candado de aprobaciones simultáneas; auditoría con Jackson.

D-15 (prioridad de la cola): `ProcesarLecturas` cede el turno si `agente_tarea` tiene PENDIENTE; `analisis_manual` (V64) ordena
«Analizar» antes que la lectura diaria. El trabajo de seguimiento suelta el candado al instante (`lockAtLeastFor=PT0S`) para no
quitarle vueltas a los agentes.
