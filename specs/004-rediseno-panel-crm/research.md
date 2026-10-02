# Research: Rediseño del panel del CRM

**Fase 0 de** [plan.md](plan.md) · **Fecha**: 2026-10-02

Las decisiones salen de tres fuentes: el código de `main` en `dc0c554`, los metadatos de npm
consultados ese día y la entrevista con el dueño. No queda ningún «NEEDS CLARIFICATION» abierto.

## R1. Componentes: propios, sobre Angular Aria y CDK

**Decision** (la aprobó el dueño en la entrevista):
- Los componentes son **propios**, con el aspecto de Zard UI y HeroUI, sobre los tokens SCSS
  actuales.
- El comportamiento accesible sale de `@angular/aria` y `@angular/cdk`, en la línea **22.1**, la
  de `@angular/core` 22.1.6. Así no hace falta subir Angular.
- Aria aporta menús, pestañas, listbox y combobox; CDK aporta overlay, foco y diálogos.
- No se añade Tailwind. Instalar es una tarea y se confirma ese día, con la versión y el tamaño.

**Rationale**:
- La consola ya tiene un sistema de tokens cuidado: neutros, acento configurable, tema oscuro y
  reglas de 40+.
- Aria y CDK son de Angular, con licencia MIT, y van al ritmo de sus versiones.
- Resuelven lo difícil (teclado, foco, ARIA) sin imponer un aspecto.

**Alternatives considered** (npm, 02/10/2026):

| Opción | Versión | Angular 22 | Tailwind | Licencia | Por qué no |
|---|---|---|---|---|---|
| Zard UI (`@ngzard/ui`) | 1.0.0-beta.31 (17/12/2025) | sin declarar | sí | MIT | Beta y sin publicaciones desde hace 10 meses |
| Spartan UI (`@spartan-ng/brain`) | 1.5.0 (21/09/2026) | ✅ `>=21 <23` | **v4 obligatorio** | MIT | Dos sistemas de estilos conviviendo con el SCSS |
| PrimeNG | 22.1.2 | ✅ | no | **PrimeUI License (comercial)** | Gratis solo con menos de 5 desarrolladores, menos de 10 empleados y menos de 1 M USD |
| Taiga UI | 5.26.0 | ✅ | no | Apache-2.0 | Su aspecto propio se aleja de la referencia |
| Angular Material | 22.2.1 | ✅ | no | MIT | El aspecto Material hay que deshacerlo entero |
| ng-zorro-antd | 22.1.1 | ✅ | no | MIT | Aspecto Ant Design, lejos de la referencia |

## R2. Gráficos en SVG propio

**Decision**: el donut de orígenes, la línea de conversión y las barras del embudo son
**componentes SVG propios**. Cada uno lleva detrás una tabla accesible con los mismos datos. Los
colores salen de tokens, así que siguen al tema y al acento (aprobado en la entrevista).

**Rationale**:
- Son tres gráficos sencillos y no justifican cientos de KB.
- El contraste de 7:1, el tema oscuro y la ausencia de datos inventados quedan bajo control.

**Alternatives considered**: ngx-echarts 22.0.0, que pesa mucho; ng2-charts 11, que dibuja en
canvas y es peor para la accesibilidad y el tema; @swimlane/ngx-charts 25, con un aspecto difícil de
ajustar.

## R3. Tokens del diseño nuevo

**Decision**:
- **Acento por defecto**: el azul `#1d4ed8`. El blanco sobre él da 6,7:1, y él sobre el fondo
  claro, 6,25:1.
- **Lateral**: marino `#0f1b3d`, con el texto en `#cbd5e1` (11,4:1). El gris `#94a3b8` se descarta
  porque da 6,6:1, menos que la regla de 7:1.
- **Área de trabajo**: gris muy claro, con tarjetas blancas, radio de 14 px y sombra mínima.
- **Texto secundario**: se mantiene un 7:1 o más (`#475569` sobre blanco da 7,6:1).
- **Ajustes → Apariencia**: el acento `'tinta'` sigue como opción y el defecto pasa a azul. Quien ya
  eligió un acento lo conserva. El tema oscuro oscurece el área de trabajo, y el lateral sigue
  siendo marino.
- **Base**: los valores exactos se fijan en la tarea de tokens, con una prueba que mide el
  contraste.

**Rationale**: reproduce la referencia sin bajar ninguna regla de 40+ (FR-031).

## R4. De dónde sale cada dato

Cada endpoint nuevo va en el paquete `api`, bajo `/api/admin/panel/...`. Copia el patrón de
`KpisLector` y `WhatsAppLector`, que leen las tablas de otros módulos por SQL sin importar sus
tipos internos, y por eso pasan `EstructuraModulithTest`. Al estar bajo `/api/admin*`, quedan
detrás del `basic_auth` de Caddy.

| Bloque | Fuente | ¿Existe? |
|---|---|---|
| Contador de la bandeja y campana | `GET /api/conversaciones?pendientes=true`, que da `total` y `conteos.atencion` | Sí |
| Lo que necesita tu atención | Lo que ya usa Inicio: conversaciones pendientes, interesados y eventos | Sí |
| 4 indicadores con variación | **Nuevo** `GET /api/admin/panel/indicadores?periodo=` (actual y anterior) | No |
| Leads por origen | **Nuevo** `GET /api/admin/panel/origenes?periodo=` | No |
| Conversión por día | **Nuevo** `GET /api/admin/panel/conversion?periodo=` | No |
| Embudo por etapas | `GET /api/admin/contactos?size=1`, con `conteos` por etapa, y enlace con `?etapa=` | Sí |
| Rendimiento por campaña | **Nuevo** `GET /api/admin/panel/campanas?periodo=` | No |
| Actividad reciente | **Nuevo** `GET /api/admin/panel/actividad?limite=` | No |
| Canales conectados | **Nuevo** `GET /api/admin/panel/canales` | No |
| Búsqueda global | **Nuevo** `GET /api/admin/panel/buscar?q=` | No |
| Pestañas persona y bot | `GET /api/conversaciones?ultimo=EQUIPO\|BOT`, con `conteos.ultimo.*` | Sí |
| Ficha del contacto | `GET /api/admin/contactos/{clave}`, con etiquetas y notas | Sí |
| Nombre del saludo | `SettingsStore.staffUsuario`, en el navegador | Sí |

**Cómo se calcula cada bloque nuevo**:
- **Lead nuevo**: el primer contacto de un teléfono dentro del periodo. Es el primero entre
  `interesado.primer_contacto`, `asistente.creado_en` y `conversacion.creado_en`, unidos por
  teléfono como hace `IndiceContactos`.
- **Origen**:
  - para quien se inscribió, su `consentimiento.canal_origen` (`LANDING`, `CTWA`, `WHATSAPP` o
    `IMPORTACION`);
  - para un lead sin inscripción, `WHATSAPP`, desglosado por `interesado.origen` (`MENU`,
    `INSCRIPCION_A_MEDIAS` o `CONSULTA`).
  - **No existe un origen «a mano»**: `MANUAL` es un modo de escaneo, no de contacto.
- **Conversión diaria**: de los leads nuevos de cada día, los que tienen inscripción. Se lee de
  `interesado.convertido_en`, del asistente y de su teléfono.
- **Asistencia del último evento**: el evento con el último día ya pasado, y sus `escaneados`
  distintos frente a los `registrados`, como hace `MetricasService`.
- **Campañas**: por campaña activa, los registros de `EmbudoCampanas`, más los leads y las
  conversaciones del periodo, sacados de `interesado.campana_id` y de `bot_recorrido.campana_id`
  con el paso `CAMPANA_ENTRADA`.
- **Actividad**: la unión de estas fuentes, ordenada por fecha y con un tope de 20:
  - mensajes entrantes (`mensaje.direccion='ENTRANTE'`);
  - leads nuevos;
  - inscripciones (`asistente.creado_en`);
  - escaneos (`escaneo.escaneado_en`).

  Solo lectura, sin tocar `auditoria`.
- **Canales**: WhatsApp aparece como `CONECTADO` si `renaser.canal.proveedor=meta` y hay
  `phone-number-id`, y como `PRUEBA` con el proveedor `fake`. Se lee de la configuración, sin
  importar `whatsapp.config`, que es de Edson. Los demás canales salen como `PROXIMAMENTE`.
- **Búsqueda**: por nombre, por los dígitos del teléfono (como ya hacen contactos y conversaciones)
  y por **correo**, que hoy no busca ningún endpoint de contactos. Devuelve la clave de la ficha y
  la conversación, si existe.

**Rationale**:
- Cada bloque nuevo tiene su propio endpoint, así que si uno falla, falla solo, como pide el caso
  límite de la especificación.
- Calcular en el servidor mantiene la misma cifra que en las pantallas de detalle (FR-021).

**Alternatives considered**:
- Un solo endpoint para todo Inicio: un fallo dejaría Inicio en blanco.
- Calcular en el navegador a partir de listas: descargaría miles de filas y daría cifras distintas
  a las del detalle.

## R5. Lo que la especificación pide y el CRM no hace

**Decision**:
- **«Tomar la conversación»**: sale como «Próximamente», decidido en la entrevista. Hoy el bot solo
  se pausa para todos (`PUT /api/admin/bot/estado`), y hacerlo por conversación tocaría `whatsapp/`
  y el agente.
- **Las pestañas persona y bot** filtran por quién respondió por última vez.
- **Crear ticket, Crear lead, Crear contacto, Llamadas, Tickets, Redes sociales, Equipo, Base de conocimiento
  y los canales que no son WhatsApp** salen como «Próximamente».

## R6. Deuda del contrato

**Decision**:
- Los endpoints nuevos (`/api/admin/panel/*`) entran en `contracts/openapi-crm.yaml` en el mismo
  cambio, como pide la constitución.
- **Deuda existente**: `/api/conversaciones*`, `/api/admin/kpis`, `/api/admin/contactos*`,
  `/api/admin/interesados`, `/api/admin/oportunidades*` y `/api/admin/bot/*` funcionan, pero **no
  están en el contrato**. Se documentan solo si este rediseño los cambia; si no, quedan anotados
  como pendiente.

## R7. Convivir con lo que ya existe

**Decision**:
- **Rutas**: no cambia ninguna, así que los enlaces guardados siguen funcionando.
- **Sesión**: el login conserva su lógica (`core/auth/sesion.ts`) y solo cambia su aspecto.
- **Escáner**: se cambia solo su acceso y su marco. Las pantallas de resultado y los tokens
  `--puerta-*` no se tocan.
- **Maestro**: los flujos `00` a `05` buscan textos e identificadores (`t-nueva`, «Plantilla»,
  «Empieza»…). Una tarea que cambie uno de ellos MUST actualizar su flujo en el mismo cambio.
- **Pruebas**: las 397 pruebas de Vitest siguen pasando. Cada componente nuevo trae su prueba, y
  cada parte se entrega con `ng test` y `./mvnw verify` en verde.
- **Revisión visual**: cada entrega se compara con las capturas de referencia en la vista previa
  del navegador, en tema claro y oscuro, a 1366 y a 1920 px.
