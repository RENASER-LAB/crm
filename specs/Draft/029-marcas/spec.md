# Marcas: Paraíso Renaser, Escuela Renaser, Renaser Consulting y Kelin Merma

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Agregar un nivel arriba de todo: la **marca**. Cada marca tiene sus **cuentas conectadas** de Meta (páginas de
Facebook, Instagram, números de WhatsApp y cuentas de anuncios), y uno o muchos **eventos**; cada evento tiene una o
muchas **campañas**. Un evento de una marca se puede anunciar desde cuentas de otras marcas, y la gente se registra igual
que hoy. Todas las cuentas de Meta se cargan solas desde el portafolio comercial, no una por una.

Pedido por Ricardo el 09/11/2026. Se llama «Marca» y no «Proyecto», «Cuenta» ni «Perfil»: en Meta una cuenta o un perfil
es UNA conexión (una página, un Instagram, un número), y una marca tiene varias; además una cuenta puede anunciar eventos
de otra marca. Diseño: «Diseño del sistema de agentes del CRM» (https://claude.ai/artifact/1f2hPrGSK3Astv6ViQyb6w).

```
Marca (Paraíso Renaser, Escuela Renaser, Renaser Consulting, Kelin Merma)
├── Cuentas conectadas: página de Facebook, Instagram, número de WhatsApp, cuenta de anuncios
└── Eventos
    └── Campañas (cada una anunciada desde una o varias cuentas, con un código por cuenta)
```

## Reglas

### Marcas y eventos

1. **No se renombra nada por dentro.** `evento`, `campana` y `red_cuenta` siguen igual; la consola muestra
   Marca → Evento → Campaña y el menú «Eventos» pasa a «Marcas».
2. **Tabla `marca`** (nombre, slug único, iniciales y color para la consola, números de WhatsApp predeterminados,
   archivada o no). `evento.marca_id` obligatorio para eventos nuevos.
3. **Migración de datos:** los eventos actuales pasan a la marca que Ricardo indique antes de desplegar (por defecto,
   Paraíso Renaser). La migración es aditiva: `marca_id` se rellena en la misma migración y recién después pasa a
   obligatorio.
4. **CRUD de marcas:** crear, editar, archivar y restaurar (como los eventos de la spec 030). Una marca con eventos o
   cuentas no se elimina, se archiva.
5. **Pertenencia:** el evento y la inscripción son de la marca organizadora. El consentimiento nombra a esa marca,
   no a la cuenta que hizo el anuncio.
6. **Número que conversa:** el que el evento eligió (spec 025); al crear el evento se proponen los de su marca.

### Cuentas de Meta (carga automática)

7. **Una sola conexión:** se conecta una vez el portafolio comercial de Renaser Lab (1528892082259280) con un token de
   usuario del sistema. El CRM lista solo todos sus activos: páginas de Facebook, cuentas de Instagram vinculadas,
   números de WhatsApp de sus cuentas de WhatsApp Business y cuentas de anuncios.
8. **Cuentas compartidas:** los activos que otro portafolio comparte con Renaser (por ejemplo, los de Kelin Merma) se
   listan igual, marcados como «compartida» y con su dueño.
9. **Sincronización:** al conectar, a pedido («Sincronizar ahora») y una vez al día. Un activo nuevo aparece como
   **«Sin asignar»**; uno que ya no existe o perdió permisos queda «Por reconectar» o «Sin acceso», nunca se borra
   (guarda su historial de atribución).
10. **Asignar a marca:** cada cuenta tiene un selector «Marca». Una cuenta pertenece a una sola marca, pero puede
    anunciar campañas de cualquier marca.
11. **Reutiliza lo que existe:** las cuentas de Instagram y Facebook siguen en `red_cuenta` (se suma `marca_id`,
    `id_portafolio`, `compartida`, `dueno`); los números de WhatsApp siguen en el bot (`cuenta_canal`, spec 025) y el
    CRM guarda su `marca_id` en `cuenta_marca` por `cuenta_id`. Las cuentas de anuncios van en una tabla nueva
    `cuenta_anuncios`. La pantalla «Cuentas de Meta» las junta en una sola vista; no se duplican datos.
12. **Permisos de Meta necesarios:** `business_management`, `pages_show_list`, `pages_read_engagement`,
    `instagram_basic`, `ads_read` (y los de WhatsApp que ya existen), aprobados en la revisión de la app. Sin ellos, la
    pantalla dice exactamente qué permiso falta y la carga de cuentas manual sigue funcionando como hoy.
13. **Límites de Meta:** la sincronización y la carga de métricas van en cola por cuenta, leen
    `X-Business-Use-Case-Usage` / `X-App-Usage`, se detienen al tope y esperan `estimated_time_to_regain_access`; si
    una cuenta espera, las demás siguen. Webhooks donde existan.
14. **Tokens:** cifrados como los de WhatsApp (spec 025); nunca en logs ni en respuestas de la API. Aviso en la consola
    antes de que venzan.

### Campañas desde varias cuentas

15. **Una variante por cuenta que anuncia** (`campana_variante.red_cuenta_id`), con su código propio. Misma landing,
    mismo formulario, mismo bot.
16. **Atribución:** el registro guarda la marca organizadora y la cuenta (y su marca) que trajo a la persona.
17. **Reportes:** por marca organizadora y por marca o cuenta que trajo a la gente.
18. **Agentes (spec 028):** el alcance `PROYECTO` que ya existe en `agente_tarea` y en el contrato
    `POST /agent/analisis-proyecto` pasa a llamarse `MARCA` en la misma migración de esta spec (valores, CHECK y
    contrato, con su prueba de contrato); el reporte del Analista pasa a ser por marca.
19. **Métricas por cuenta:** tabla `metrica_cuenta_diaria` (alcance, interacciones, clics, visitas a la landing,
    registros atribuidos y gasto si hay anuncios). Es la única fuente de cifras de los agentes (spec 028).

## Criterios de aceptación

- AC-01 Crear un evento exige elegir su marca; los eventos migrados quedan en la marca indicada y nada de lo existente
  cambia (registros, conversaciones, pagos, landings publicadas).
- AC-02 Conectar el portafolio lista todas sus páginas, Instagram, números y cuentas de anuncios, y las compartidas por
  otros portafolios marcadas como tales.
- AC-03 Una cuenta nueva en Meta aparece «Sin asignar» en la siguiente sincronización sin tocar código; una que perdió
  acceso queda «Por reconectar» y conserva su historial.
- AC-04 Asignar una cuenta a una marca la muestra en esa marca y en sus reportes.
- AC-05 Una campaña de Paraíso anunciada desde una cuenta de Paraíso y otra de Escuela registra a la gente igual por
  ambas (evento de pago y evento gratuito), con el mismo formulario y el mismo bot.
- AC-06 El registro guarda la marca organizadora y la cuenta que trajo a la persona; la conversación sale por el número
  del evento, no por el de la cuenta que anunció.
- AC-07 Si Meta responde límite para una cuenta, esa cuenta espera y las demás siguen; sin permisos, la pantalla dice
  cuál falta.
- AC-08 Ningún token aparece en logs ni en la API.
- AC-09 Una marca con eventos o cuentas no se puede eliminar, solo archivar.

## Pruebas obligatorias (que nada falle)

Antes de abrir el PR, todas en verde y con sus números en el PR:

1. **CRM completo:** `./mvnw clean verify` en H2 (incluye `EstructuraModulithTest`) e IT de AC-01 a AC-09 con un
   evento de pago y uno gratuito; Meta simulado con un servidor de prueba que imite las respuestas reales del
   portafolio, incluidos límite (código 80001 y encabezados de uso), permisos faltantes y activos compartidos.
2. **Consola:** `ng test` y `ng build` sin errores.
3. **Bot:** suite completa con base aislada, sobre todo `tests/contract` (el contrato `openapi-crm.yaml` validado:
   descripciones con coma entre comillas).
4. **Agentes:** `pytest` del `agent-service` si cambia el contexto que reciben.
5. **E2E HTTP bot↔CRM** (`probar_integracion_crm.py`): `numeros`, `interesados`, `bienvenida` y uno nuevo `marcas` que
   recorra: marca creada → cuentas sincronizadas y asignadas → evento de pago y gratuito en la marca → campaña con dos
   variantes de cuentas de marcas distintas → registro por cada variante → conversación por el número del evento →
   atribución por marca y cuenta.
6. **E2E Playwright** (`e2e/playwright`): crear marca, sincronizar y asignar cuentas (Meta simulado), crear un evento de
   pago y uno gratuito en la marca, ver la campaña con dos cuentas y el reporte por marca; archivar una marca vacía y
   comprobar que una con eventos no se elimina.
7. **Pruebas juntas antes de fusionar:** si se fusiona junto a otros PR, se prueban todos combinados en una rama de
   integración (CRM, consola, bot, agentes y todas las e2e) como en la spec 027.

## Pendiente de Ricardo

- A qué marca pasan los eventos actuales (por defecto, Paraíso Renaser).
- Pedir en la revisión de la app de Meta los permisos de la regla 12 (junto con los de la coexistencia de Kelin).
