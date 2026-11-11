# Landings por pasos: seis pasos en orden y «Publicada» solo cuando funciona

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

Primera de tres. Las otras dos (sin escribir): **034 · Cambios después de publicar** (habilitar el dominio
desde el CRM, que el link viejo siga llevando a la landing, aviso de «aprobada pero sin pegar») y
**035 · Generador conectado** (datos del evento y medición desde el CRM, «Enviar al CRM»).

## Objetivo

Hoy una persona de marketing puede aprobar una landing y ponerla en un anuncio sin saber si de verdad
inscribe: si el dominio de Systeme.io no está habilitado, el navegador bloquea el formulario y **nadie se
entera**; si el Pixel no carga, Meta no cuenta nada. La landing se da por lista al aprobarla, no al
comprobar que funciona.

Esta spec ordena el trabajo de una landing en **seis pasos que van en orden**, y la landing solo pasa a
**«Publicada»** cuando el CRM comprobó, en la página real y en su dominio, que abre, que Meta recibe la
visita y que una inscripción de prueba llega al CRM. Es para quien arma las landings de una campaña, que no
es técnico.

## Contexto

- **Comportamiento actual:**
  - La variante ya tiene una guía de cuatro pasos (`crm-ui/src/app/features/campanas/guia-variante.ts`,
    calculada en el navegador por `guiaDe` en `core/campanas/campanas-api.ts`): Subir la página · Revisar
    fechas · Aprobar · Compartir. **Solo orienta**: no bloquea nada y no sabe si la landing funciona.
  - Aprobar (`POST /api/admin/variantes/{id}/aprobar`) ya exige revisión al día, bloqueantes cerrados y
    mapeo completo (409 con motivos). Al aprobar una landing de Systeme.io se entrega el código final
    (`html-final?formato=fragmento`).
  - El aviso de dominio es un texto fijo en `Aprobacion.CORS`: «pide al equipo técnico que habilite el sitio».
    El CRM no comprueba si el dominio está en `renaser.cors.origenes` (`CORS_ORIGENES`).
  - La medición de una landing subida vive en `crm.campana_medicion` y la sirve `/l/<código>/medicion.js`.
    La etapa «entró» de cada visita escribe dominio, ruta, Pixel activos y `ultima_visita` en
    `crm.campana_publicada` (solo landings subidas). `LecturasMeta` lee de Meta los conteos por hora de cada
    Pixel (`crm.meta_pixel_conteo`).
  - Una landing del generador trae su Pixel y sus etapas compilados (`campana_version.medicion`) y su link se
    elige con `PUT /variantes/{id}/ruta-url`.
  - `POST /api/intake` no distingue una inscripción de prueba: crea asistente y publica `AsistenteRegistrado`,
    que dispara la bienvenida y los recordatorios (`scheduling`), el seguimiento, la marca de interesado y los
    pagos. `medicion.js` manda «Se registró» al CRM y `Lead` a Meta.
  - `Variante.Estado` es solo `ACTIVA | ARCHIVADA`: no existe un estado de publicación.
- **Pantallas o procesos afectados:** detalle de variante (`variante-detalle.ts` y sus secciones),
  «Lista para publicar» de la campaña (`lista-publicar.ts`), `medicion.js`, `registro.ts` de la landing,
  el guion de registro del generador (`landing-service/sitio/src/kit/registro/motor.ts`) y `POST /api/intake`.
- **Referencias existentes:** `specs/Done/025-etapas-y-pixel-en-landings-externas`,
  `specs/Draft/001-campanas-landing-html`, `specs/Draft/010-generador-landings`, `specs/Draft/011-consola-unica-facil`,
  `src/main/java/com/renaser/crm/renaser_crm/campanas/README.md`, `deploy/landings.md`.

## Alcance

- Incluye:
  - Los seis pasos en orden para las landings **de Systeme.io (subidas)** y **del generador**, con el paso en
    que va cada una guardado en el servidor.
  - Los tres estados de una landing que se ven en la consola: **«Paso N de 6»**, **«Aprobada · falta
    comprobar»** y **«Publicada»**.
  - Comprobar en el paso 4 si el dominio de Systeme.io ya está habilitado (lectura de la configuración).
  - Las tres comprobaciones del paso 6 y la **inscripción de prueba**, que no cuenta en nada ni escribe a nadie.
  - Las landings que ya existen: cómo quedan al desplegar.
- Queda fuera:
  - Habilitar un dominio desde el CRM (034). Aquí solo se comprueba y se dice a quién pedirlo.
  - Cualquier cambio después de «Publicada»: cambiar Pixel, etapas, link o dominio, y subir otra versión (034).
    Mientras tanto se mantiene lo de hoy: una v2 no pisa la aprobada.
  - Editar Pixel o etapas de una landing del generador desde el CRM (035). En el paso 3 se ven, sin editarse.
  - Cambios dentro del generador de landings (035), salvo que su guion de registro reenvíe la marca de prueba.
  - Las landings archivadas: no muestran pasos.
  - El «Aprobar y publicar» de la campaña, que publica el **evento**: no cambia.

## Comportamiento esperado

### Los seis pasos

| # | Paso | Systeme.io | Generador | Se da por hecho cuando… |
|---|---|---|---|---|
| 1 | Página | Pegar o subir el código | La envía el generador | existe una versión |
| 2 | Revisión | El CRM compara la página con la campaña | igual | la última revisión de esa versión terminó, está al día con la campaña y no tiene bloqueantes abiertos. Confirmar a qué fecha va cada opción del formulario se hace en el paso 5, como hoy |
| 3 | Medición | Pixel y etapas, en el CRM | Pixel y etapas que trae la página, solo lectura | Systeme.io: hay medición guardada. Generador: la versión trae su medición |
| 4 | Dirección en Systeme.io / Link | Dirección completa donde vivirá la página | Final del link en el dominio del CRM | Systeme.io: la dirección es válida **y su dominio está habilitado**. Generador: el link está guardado y libre |
| 5 | Aprobar | Resumen de los pasos 1–4 y «Aprobar» | igual | la versión está aprobada |
| 6 | Comprobar | Las tres comprobaciones | igual | las tres están en verde → **Publicada** |

1. El usuario abre una landing que no está Publicada y ve, a la izquierda, los seis pasos con su número, su
   nombre y una nota corta (lo hecho dice qué se hizo, p. ej. «Landings Renaser · 4 etapas»; lo bloqueado dice
   «Después del paso N»), y a la derecha el contenido del paso elegido con «← Anterior» y el botón para seguir.
2. El sistema abre la landing en el **primer paso sin terminar**. Los pasos hechos se pueden abrir para mirar.
   Un paso posterior al primero sin terminar se ve bloqueado y su contenido dice: «Primero termina el paso N:
   «<nombre>». Los pasos van en orden para que nada salga a medias.» No hay forma de saltarlo.
3. El sistema decide qué pasos están hechos en el **servidor**, con las reglas de la tabla, y el navegador solo
   lo pinta. Si una condición de un paso anterior deja de cumplirse antes de aprobar (p. ej. se sube otra
   versión), los pasos siguientes vuelven a bloquearse.
4. En el paso 4 de una landing de Systeme.io, el sistema extrae el dominio de la dirección y comprueba si está
   en `renaser.cors.origenes`:
   - habilitado: «✓ <dominio> puede inscribir. Las inscripciones de ese dominio entran al CRM.»
   - no habilitado: «<dominio> todavía no puede inscribir. El navegador bloquearía el formulario. Pídele al
     equipo técnico que lo habilite; vale para todas las landings de ese dominio.», con el botón «Ya lo
     habilitaron · comprobar», que vuelve a mirar. El botón para seguir dice «Falta que el dominio esté
     habilitado» y no avanza.
5. En el paso 5, el usuario ve el resumen (Página, Revisión, Medición, Dirección o Link) y «Aprobar». Al
   aprobar:
   - Systeme.io: aparece «Aprobada. Ahora pégala en Systeme.io» con «Copiar código final» (el fragmento de hoy).
   - Generador: «Aprobada. El link ya abre: <link>».
   - El estado pasa a **«Aprobada · falta comprobar»** y el botón dice «Seguir al paso 6».
6. En el paso 6, el usuario ve «Abrir la página para probar ↗», que abre la dirección del paso 4 con la marca
   de prueba de esta landing, y tres comprobaciones, cada una con ✓ o «…» y una línea de detalle:
   1. **«Se abrió en <dominio>»**. Systeme.io: llegó una visita (etapa «entró») desde ese dominio después de
      aprobar. Generador: el CRM pidió el link y respondió la página de esta variante. Se marca solo.
   2. **«Meta recibió «Entró» con <Pixel>»**. La marca la persona con «Ya lo vi en Meta», porque el CRM no
      puede confirmarlo al momento. Si la lectura de Meta del CRM (`meta_pixel_conteo`) ya registra «Entró» de
      ese Pixel después de aprobar, se marca sola y dice «El CRM lo leyó en el Pixel».
   3. **«Una inscripción de prueba llegó al CRM»**. Se marca sola cuando llega una inscripción hecha desde la
      página abierta con la marca de prueba. Mientras falta dice «Falta: una inscripción de prueba · Llena el
      formulario de la página que abriste».
7. Cuando las tres están en verde, el sistema guarda la landing como **Publicada**, con quién y cuándo, y
   muestra «Publicada. Ya puedes ponerla en tus anuncios.» con «Ver la landing». Desde ahí la landing se ve
   como hoy (sus secciones) y su estado dice «Publicada».
8. El estado se ve igual en todas partes donde aparece la landing: el detalle, la «Lista para publicar» de la
   campaña y las listas de landings. La pieza de la landing en la «Lista para publicar» queda «Lista» solo
   cuando está Publicada.

### La inscripción de prueba

9. El enlace «Abrir la página para probar» añade a la dirección un parámetro con una **marca de prueba** opaca,
   ligada a esa variante y válida 24 horas.
10. Mientras la página se abre con esa marca, `registro.ts` (Systeme.io) y el guion de registro del generador la
    reenvían en un campo opcional nuevo de `POST /api/intake`.
11. El sistema trata un registro con marca válida como **prueba**:
    - no crea ni modifica asistentes, no publica `AsistenteRegistrado` ni nada que mande mensajes;
    - no cuenta en cupos, embudo, reportes ni atribución;
    - guarda solo que la prueba llegó: variante, cuándo, dominio desde el que llegó y quién la pidió. **No guarda
      nombre, teléfono ni correo.**
    - responde a la página como una inscripción correcta, para que se vea la página de gracias.
12. Con la marca de prueba, `medicion.js` manda «Entró» a Meta como siempre (es lo que se comprueba en el paso 6)
    pero **no manda `Lead` ni «Se registró»**, y las etapas de esa visita no cuentan en las cifras del CRM.

### Si ocurre un error

13. Si la marca de prueba venció o no es de esa variante, el sistema procesa el registro como uno normal, porque
    no puede saber que era de prueba, y deja rastro en la auditoría. El paso 6 avisa al abrir el enlace que vale
    24 horas.
14. Si el CRM no puede pedir el link del generador (red, error 5xx), la comprobación 1 dice «No pudimos abrir el
    link · Reintentar» y no se marca.
15. Si la lectura de Meta falla, la comprobación 2 sigue esperando la marca de la persona; no se bloquea.

## Referencia visual

- Maqueta o Artifact: lienzo «Landings y eventos · propuestas», tablero **«Por etapas · 1. Los seis pasos
  antes de salir»** (`E1-Pasos.dc.html`): https://claude.ai/artifact/JdnaPiZ15ozDj2d3Ukmqes
- Versión aprobada: aprobada por el dueño el 11 nov 2026 (versión del lienzo `1794411938-2c98`).
- Capturas locales aprobadas: la misma propuesta en la maqueta navegable del video
  (`grabador-tutoriales/proyectos/landings-propuesta/app/index.html`), ventana de 1600×900, con los textos de
  esta spec («Publicada» en vez de «En el aire», y el paso 4 sin «Habilitar este dominio»):
  - Paso bloqueado: ![](capturas/01-paso-bloqueado.png)
  - Paso 4, Systeme.io, dominio sin habilitar: ![](capturas/02-paso4-dominio-sin-habilitar.png)
  - Paso 5, resumen antes de aprobar: ![](capturas/03-paso5-aprobar.png)
  - Paso 5, aprobada, código para pegar: ![](capturas/04-paso5-aprobada-pegar.png)
  - Paso 6, falta la inscripción de prueba: ![](capturas/05-paso6-falta-prueba.png)
  - Paso 6, Publicada: ![](capturas/06-paso6-publicada.png)
  - Paso 4, generador, link: ![](capturas/07-generador-paso4-link.png)
- Pantallas y estados relevantes: cada paso en estado actual, hecho y bloqueado; paso 4 con dominio habilitado y
  sin habilitar; paso 6 con 0, 1, 2 y 3 comprobaciones; prueba vencida; error al abrir el link; un nombre de
  landing y una dirección muy largos.
- Escritorio y móvil: escritorio a 1600×900 y 1280×800 como en las capturas. Por debajo de 768 px los pasos pasan
  arriba como una línea «Paso N de 6 · <nombre>» que despliega la lista, y el contenido del paso ocupa el ancho;
  sin scroll horizontal (comprobar a 390×844). La maqueta navegable no es adaptable: para móvil manda este texto.
- Diseño existente: tokens y componentes de `crm-ui` (`shared/ui`, `Etiqueta` para los estados). Se reutiliza
  la estructura de `guia-variante.ts` (lista de pasos con bolita y «Lo que sigue»), ampliada a seis pasos.
- Fidelidad requerida: lista de pasos a la izquierda con número, nombre y nota; contenido del paso a la derecha
  con «PASO N DE 6», título, una línea de explicación, el contenido, «← Anterior» y un solo botón principal; el
  candado y su texto en los pasos bloqueados; el resumen del paso 5; las tres comprobaciones con su detalle; los
  textos exactos de esta spec. Puede adaptarse: colores y tipografía (los de `crm-ui`, no el tema oscuro de la
  maqueta), espaciados e iconos.

Los textos y reglas de esta spec prevalecen sobre la maqueta: en el tablero aparece «En el aire», el botón
«Habilitar este dominio» (es de la 034) y «Enviar una de prueba» (la prueba se hace desde la página real).

## Criterios de aceptación

- AC-01: Dado una landing nueva de Systeme.io sin código, cuando el usuario la abre, entonces ve los seis pasos,
  está en el paso 1 y los pasos 2–6 dicen «Después del paso N».
- AC-02: Dado una landing en el paso 3, cuando el usuario abre el paso 5, entonces ve «Primero termina el paso 3:
  «Medición».» y no hay botón para aprobar.
- AC-03: Dado una landing que pasó el paso 3, cuando alguien intenta aprobarla por la API sin el paso 4 hecho,
  entonces el servidor responde 409 con el motivo y la versión no queda aprobada.
- AC-04: Dado una landing de Systeme.io cuya dirección es de un dominio que no está en `renaser.cors.origenes`,
  cuando el usuario está en el paso 4, entonces ve «<dominio> todavía no puede inscribir…» y el botón «Falta que
  el dominio esté habilitado» no avanza; cuando el dominio se añade a la configuración y pulsa «Ya lo habilitaron
  · comprobar», entonces ve «✓ <dominio> puede inscribir» y puede seguir.
- AC-05: Dado una landing de Systeme.io aprobada, cuando el usuario está en el paso 5, entonces ve «Copiar código
  final» y el estado dice «Aprobada · falta comprobar».
- AC-06: Dado una landing de Systeme.io aprobada y pegada, cuando el usuario abre la página con «Abrir la página
  para probar», entonces la comprobación «Se abrió en <dominio>» se marca sola.
- AC-07: Dado la página abierta con la marca de prueba, cuando el usuario llena el formulario, entonces la página
  muestra su gracias, la comprobación «Una inscripción de prueba llegó al CRM» se marca sola, **no se crea ningún
  asistente**, no se programa ningún mensaje, y la cifra de inscritos de la campaña no cambia.
- AC-08: Dado la página abierta con la marca de prueba, cuando se envía el formulario, entonces Meta no recibe
  `Lead` y el CRM no cuenta «Se registró» de esa visita.
- AC-09: Dado las comprobaciones 1 y 3 en verde, cuando el usuario pulsa «Ya lo vi en Meta», entonces la landing
  pasa a «Publicada», queda registrado quién y cuándo, y aparece «Publicada. Ya puedes ponerla en tus anuncios.».
- AC-10: Dado que la lectura de Meta del CRM registra «Entró» del Pixel de la landing después de aprobarla, cuando
  el usuario abre el paso 6, entonces la comprobación 2 ya está en verde y dice «El CRM lo leyó en el Pixel».
- AC-11: Dado una landing del generador con link guardado, cuando se aprueba y el link responde con la página de
  esa variante, entonces la comprobación 1 se marca sola; si el link no responde, dice «No pudimos abrir el link
  · Reintentar».
- AC-12: Dado una landing que ya tenía una versión aprobada antes de desplegar, cuando se despliega, entonces dice
  «Publicada» y se ve como hoy, sin pasos.
- AC-13: Dado una marca de prueba vencida, cuando llega un registro con ella, entonces se procesa como un registro
  normal y queda en la auditoría.
- AC-14: Dado una campaña con una landing en el paso 4, cuando el usuario abre su «Lista para publicar», entonces
  la pieza de la landing dice «Paso 4 de 6» y no «Lista».
- AC-15: Dado el detalle de una landing en los pasos 4, 5 y 6, cuando se abre a 1600×900, entonces la disposición,
  los textos y los controles cumplen las capturas 02 a 07; a 390×844 los pasos se ven arriba como «Paso N de 6 ·
  <nombre>» y no hay scroll horizontal.

## Casos límite y errores

- Datos vacíos o inválidos: una dirección del paso 4 sin `https://`, con espacios o sin dominio no se guarda y
  dice por qué. El link del generador sigue las reglas de hoy de `ruta-url`.
- Usuario sin permisos: los mismos que hoy para las rutas `/api/admin` de campañas. La marca de prueba no da
  acceso a nada: solo sirve para que un registro cuente como prueba de su variante.
- Recarga, reintento o doble envío: varias inscripciones de prueba no hacen daño (la comprobación ya está en
  verde). Aprobar y marcar «Ya lo vi en Meta» son idempotentes. Pasar a Publicada ocurre una sola vez aunque
  lleguen dos señales a la vez.
- Otros casos relevantes:
  - Se sube otra versión antes de aprobar: los pasos 2–6 vuelven a calcularse sobre la nueva.
  - Se cambia la dirección del paso 4 después de aprobar y antes de Publicada: las comprobaciones 1 y 3 se
    reinician, porque las de antes eran de otro sitio.
  - La visita del paso 6 llega desde otro dominio distinto al declarado: no marca la comprobación 1 y dice «La
    página se abrió en <otro dominio>, no en <declarado>».
  - Se archiva una landing a medio camino: deja de mostrar pasos; al desarchivarla vuelve al paso en que estaba.
  - La landing no tiene Pixel: el paso 3 no se da por hecho; dice «Elige un Pixel».

## Datos y compatibilidad

- Información que debe guardarse:
  - Por variante: la dirección declarada en el paso 4 (Systeme.io), las tres comprobaciones con cuándo se
    cumplieron y cómo (sola o marcada por una persona, y quién), y cuándo y quién la dejó Publicada.
  - Las marcas de prueba emitidas (variante, quién la pidió, vencimiento) y las pruebas recibidas (variante,
    cuándo, dominio). Sin datos de la persona que llenó el formulario.
  - Cada cambio de paso, comprobación y publicación queda en la auditoría de solo inserción.
- Comportamiento para registros existentes: toda variante con una versión aprobada al desplegar queda
  **Publicada** (sin comprobaciones, marcada como «publicada antes de los pasos»). Las demás muestran el paso que
  les toca según la tabla.
- Interruptor: `renaser.campanas.pasos-obligatorios` (encendido por defecto). Apagado, aprobar no exige los pasos 3 y
  4 y las etiquetas y la «Lista para publicar» se comportan como antes; lo apagan las pruebas anteriores a esta spec.
- Restricciones de compatibilidad:
  - `POST /api/intake` solo gana un campo **opcional**; sin él se comporta exactamente igual. Lleva su test de
    contrato y se refleja en `contracts/` (principio VI).
  - Migraciones de Flyway solo aditivas, después de un respaldo.
  - El código ya pegado en Systeme.io sigue funcionando igual. La marca de prueba solo la entiende el código final
    copiado desde esta versión (el guion de registro va dentro del código pegado); las landings anteriores quedan
    Publicadas al desplegar y no pasan por el paso 6.
  - En el perfil `dev`, la petición del link del generador y la lectura de Meta tienen su versión falsa
    (`renaser.campanas.comprobar-link: falso`).
  - Una landing del generador sin dominio de landings configurado se abre en `<api-base>/l/<código>/`: su paso 4 ya
    está hecho.

## Verificación

- Actor/rol y datos de prueba necesarios: usuario de gestión de eventos; una campaña con evento y día; una landing
  de Systeme.io (HTML de prueba servido en local con un dominio declarado) y una del generador; un dominio en
  `CORS_ORIGENES` y otro fuera; el Pixel falso del perfil `dev`.
- Recorridos que deben quedar como E2E repetibles en headless:
  - Systeme.io de punta a punta: pasos 1–6, dominio no habilitado → habilitado, aprobar, abrir con la marca,
    inscripción de prueba, «Ya lo vi en Meta», Publicada. Comprobar que no hay asistente nuevo ni mensajes.
  - Generador: pasos 1–6 con link, comprobación 1 sola, Publicada.
  - Paso bloqueado no se puede saltar (UI y API).
- Riesgos que QA debe explorar con Chrome visible: la página de Systeme.io pegada en otro dominio que el declarado;
  la marca de prueba copiada a otra variante; recargar el paso 6 a mitad; aprobar desde dos pestañas.
- Comparación visual de QA: pasos 4, 5 y 6 (Systeme.io) y paso 4 (generador) a 1600×900 frente a las capturas 02–07;
  móvil a 390×844 frente al texto de «Escritorio y móvil». Diferencias en los elementos obligatorios son hallazgos.
- Resultado que quiero comprobar personalmente: crear una landing de Systeme.io de prueba, recorrer los seis pasos
  y verla pasar a «Publicada» sin que aparezca ningún inscrito ni salga ningún WhatsApp.

## Dependencias y dudas

- Requiere: que `./mvnw verify` pase en `main` (hoy lo rompe una prueba que depende de la fecha; se arregla
  aparte, antes de implementar). Espacio en disco para el harness.
- Decisiones tomadas por el dueño el 11 nov 2026: la prueba no cuenta en nada ni escribe a nadie; la comprobación
  de Meta la marca una persona (y se marca sola si el CRM ya lo leyó); el estado final se llama «Publicada»; los
  pasos no se saltan; habilitar el dominio queda para la 034; revisa solo el dueño.
- Decisiones pendientes: ninguna.
