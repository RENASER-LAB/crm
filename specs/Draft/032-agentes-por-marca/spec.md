# Agentes por marca: reporte, propuestas con datos y bandeja (fase 3)

Estado: borrador (nodo «especificar» del arnés; las decisiones de Ricardo van en «Aclaraciones»)

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Pasar el Analista de la spec 028 (hoy: reporte semanal de un evento) a **reporte por marca con propuestas para atraer
más gente**, cada una respaldada por un dato del CRM, con una bandeja para aprobarlas o descartarlas y la **medición de
si funcionaron**. Es el Sprint 2 del diseño (https://claude.ai/artifact/1f2hPrGSK3Astv6ViQyb6w). Pedido por Ricardo el
10/11/2026. Depende de la spec 029 fase 2 (cada evento pertenece a una marca).

## Requisitos

### Alcance por marca
- **FR-001** El valor de alcance `PROYECTO` de la spec 028 pasa a `MARCA` (tablas, CHECK, contrato
  `POST /agent/analisis-proyecto` y su espejo), en una migración nueva y con prueba de contrato.
- **FR-002** «Generar reporte» acepta una marca y una semana; las cifras suman los eventos de la marca y la gente que
  trajeron sus cuentas (atribución de la spec 029), incluida la de cuentas de otras marcas.

### Propuestas
- **FR-003** El Analista devuelve, además del reporte, **hasta N propuestas** (A-01), cada una con: qué cambiar, el dato
  que la respalda (nombre y valor de una cifra del contexto) y el resultado esperado.
- **FR-004** Tipos de propuesta de un conjunto cerrado (A-02).
- **FR-005** El Validador bloquea una propuesta sin dato o con un dato que no está en el contexto; marca «poca
  evidencia» si la muestra es menor al mínimo (A-03); toda propuesta que implique gastar, publicar o cambiar precios
  queda en REVISIÓN (la ejecuta una persona).

### Bandeja de propuestas
- **FR-006** Pantalla de propuestas por marca: aprobar, descartar o editar, con el dato y el resultado esperado.
- **FR-007** Una propuesta aprobada **no se ejecuta sola** en esta fase: queda como tarea para el equipo (A-04).

### Medición
- **FR-008** Al marcar la tarea como hecha (D-07), se guarda la línea base (la cifra que la propuesta quiere mover, en las 2
  semanas anteriores a «hecha»).
- **FR-009** A los 7 y 14 días se compara y se marca `FUNCIONÓ`, `NO FUNCIONÓ` o `SIN EVIDENCIA` (A-05), en
  `agente_resultado`; un resumen por marca muestra el acierto por tipo de propuesta.
- **FR-010** El Analista recibe en su contexto los resultados de propuestas anteriores de esa marca.

### Instrucciones por marca
- **FR-011** Cada marca tiene sus instrucciones (público, tono) en `vault/marcas/<slug>.md` (A-06); si no existe, las
  genéricas.

### Ejecución y costo
- **FR-012** Corre a pedido y programado (A-07) con la cola, el cerebro y los topes de la spec 028 (suscripción de
  ChatGPT `gpt-6.1-sol` xhigh, respaldo DeepSeek); no llama a la IA si la huella no cambió.

### Plantillas
- **FR-013** Las plantillas que usan los agentes y el seguimiento (`seguimiento_interes`, `interes_evento`,
  `interes_evento_dia`) se crean desde la pantalla «Plantillas» del CRM (ya envía a Meta y sigue la revisión); para un
  número de otra cuenta de WhatsApp (Kelin), en la cuenta de ese número con su token (spec 025).

## Criterios de éxito
- **SC-001** Reporte de una marca con eventos de pago y gratuitos y gente traída por una cuenta de otra marca.
- **SC-002** Ninguna propuesta pasa sin un dato real del contexto.
- **SC-003** Una propuesta aprobada guarda su línea base y a los 7 días tiene resultado.
- **SC-004** E2E: consola → CRM → agent-service (proveedor falso) → propuestas → aprobar → resultado simulado.

## Fuera de alcance
Ejecutar propuestas automáticamente (gastar, publicar), el Director (fase siguiente), métricas por cuenta desde Meta
(otra spec), la landing y postulantes.

## Aclaraciones (decididas por Ricardo el 10/11/2026, nodo «aclarar» del arnés)

- **D-01 Cantidad (A-01):** hasta **3 propuestas** por marca y semana.
- **D-02 Tipos (A-02):** `CUENTA_O_DIA` (anunciar desde la cuenta que mejor convierte, aunque sea de otra marca, o
  mover el anuncio a los días/horas con más registros), `MENSAJE_O_LANDING` (cambiar el texto del anuncio o de la
  landing, o una variante A/B nueva con su código) y `RECUPERAR_INTERESADOS` (enlaza con la bandeja de Seguimiento,
  spec 031). **No** precio ni cupos.
- **D-03 Evidencia y éxito (A-03, A-05):** muestra mínima **≥ 30 visitas o ≥ 10 registros**; por debajo, «poca
  evidencia». **Funcionó** si la cifra objetivo mejora **≥ 15 %** frente a las 2 semanas anteriores; se mide a los 7 y
  14 días. Configurables.
- **D-04 Al aprobar (A-04):** queda como **tarea asignable con responsable y fecha** en la consola; la medición empieza
  cuando la tarea se marca hecha.
- **D-07 Línea base al marcar hecha (cambia D-04 y FR-008), decidido por Ricardo el 11/11/2026:** la línea base NO se toma al
  aprobar sino **al marcar hecha**: se compara lo de las 2 semanas anteriores a «hecha» con lo de los 7 y 14 días
  posteriores. Aprobar solo guarda responsable y fecha.
- **D-05 Instrucciones por marca (A-06):** el equipo de desarrollo propone un borrador de `vault/marcas/<slug>.md` para
  cada una de las 4 marcas con lo que hay en el CRM y las landings, y Ricardo lo aprueba antes de usarlo.
- **D-06 Cuándo corre (A-07):** **lunes 5:00** (antes de que se usen las landings) y a pedido.
