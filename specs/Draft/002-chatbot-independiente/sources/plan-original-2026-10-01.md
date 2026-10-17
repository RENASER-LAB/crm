# Plan de producción del chatbot independiente de RENASER

Revisión: 1 de octubre de 2026, America/Lima.
Objetivo: un bot que pueda conversar, conservar historial y captar datos por su cuenta, con el CRM conectado mediante una integración desacoplada.

## Corrección de arquitectura

El requisito se interpreta así: el bot estará disponible como servicio propio, preparado para conectar canales y sistemas por API. El CRM es una integración; no es un requisito para iniciar cada conversación. Si el CRM queda temporalmente inaccesible, el bot conserva las consultas y los datos captados y sigue atendiendo dentro del conocimiento y las capacidades disponibles.

Esto exige independencia operativa además de despliegue separado. La recepción del canal, el historial, la coordinación de turnos y la autorización de respuestas conversacionales pertenecen al servicio de conversación. El CRM mantiene la autoridad de eventos, campañas, contactos comerciales, inscripciones y demás procesos del negocio.

Para los números asignados al nuevo bot, el adaptador de WhatsApp estará en el servicio de conversación o en una pasarela independiente del proceso Java del CRM. Se propone incluirlo inicialmente como módulo del servicio del bot. Dejar la entrada y salida obligatorias dentro del CRM conservaría la dependencia que esta revisión busca eliminar.

La disponibilidad frente a una caída del CRM depende también de infraestructura separada o tolerante a fallos. Dos procesos en el mismo servidor o con una base compartida pueden caer juntos. El objetivo de disponibilidad y los fallos que deben tolerarse se definirán antes del despliegue.

El bot seguirá necesitando conectividad para WhatsApp y para un proveedor de IA remoto. Esta propuesta describe funcionamiento sin acceso al CRM; no incorpora inferencia local ni WhatsApp sin Internet.

## Estado documental y decisiones pendientes

La guía «RENASER Como funciona el CRM» describe el sistema actual: Java recibe y envía WhatsApp, conserva conversaciones y llama a un servicio Python mediante `agentclient`. Esa descripción es el punto de partida. La autonomía operativa de esta revisión requiere cambios y una migración.

| Situación descrita en la guía | Destino propuesto |
| --- | --- |
| Servicio de IA con despliegue separado | Servicio de conversación con responsabilidades propias |
| Java como entrada y salida WhatsApp | Adaptador de canal independiente para los números migrados |
| Historial operativo en CRM | Historial del chat en el bot; consulta o proyección en CRM |
| Contexto preparado por Java por turno | Contexto local del bot y fuentes publicadas mediante integración |
| `agentclient` como consumidor de IA | Adaptador de transición donde siga siendo necesario |
| Eventos, campañas e inscripciones en CRM | Conservan su autoridad de negocio en CRM |
| Otras funciones IA consumidas por Java | Se preservan y revisan por separado |

La guía describe capacidades del repositorio y no acredita que estén habilitadas en producción. El número de WhatsApp continúa pendiente de verificación. No se ha recibido el repositorio ni se ha desplegado este diseño.

Python/FastAPI es la base propuesta por continuidad con el servicio existente. PydanticAI sigue como candidato para agentes y salidas estructuradas, sujeto a revisión del código, compatibilidad y mantenimiento por el equipo. LangGraph queda excluido del nuevo recorrido del chatbot. La elección del framework no determina la propiedad de los datos ni sustituye las pruebas operativas.

n8n puede consumir APIs o eventos para automatizaciones aprobadas. Es una integración auxiliar y no es requisito del recorrido conversacional.

## Propiedad de datos y funciones

| Información o función | Autoridad | Relación con el otro sistema |
| --- | --- | --- |
| Identidad de canal y conversación | Bot | Mapea identificadores externos cuando existen |
| Mensajes, respuestas y estado de entrega | Servicio de conversación | CRM consulta la API o mantiene una proyección identificada |
| Turnos y toma de control humana | Bot | CRM solicita comandos y muestra su resultado |
| Hechos captados durante la conversación | Bot como registro de observaciones | CRM acepta, rechaza o solicita revisión para su ficha comercial |
| Contacto comercial consolidado | CRM | Bot recibe los campos autorizados y conserva su procedencia |
| Eventos, campañas, variantes e inscripciones | CRM | Bot mantiene una copia de lectura publicada y versionada |
| FAQ generales y estilo de atención | Publicador de conocimiento del bot | Cambios revisados y versionados |
| Reglas y bajas de mensajería del número migrado | Servicio de conversación | Los sistemas integrados deben comunicar y confirmar sus cambios |
| Consentimiento para inscripción o trámite | CRM | El bot no transforma una conversación en aceptación de un trámite |
| Ejecuciones IA y feedback | Bot | Compartir resúmenes o métricas según permisos |
| Pendientes de sincronización | Sistema emisor | Receptor confirma aplicación mediante contrato |

Cada campo tiene una autoridad explícita. No se sincronizan dos copias editables sin reglas. Los mensajes proyectados en CRM conservan el identificador original y no se convierten en una segunda conversación autónoma.

El bot tiene identidad local por ámbito, cuenta de canal e interlocutor. Puede existir sin `crm_contact_id` ni `attendee_id`. La vinculación con el CRM requiere referencias verificadas; un nombre parecido no basta para fusionar personas.

Una observación nueva puede contradecir un dato comercial anterior. Conservar mensaje, sujeto al que corresponde el dato, fecha y procedencia. El CRM resuelve el cambio conforme a reglas de campo y revisión cuando sea necesario; no sobrescribir automáticamente por el último mensaje recibido.

## Topología objetivo

```mermaid
flowchart TD
    WA["WhatsApp habilitado"] --> CH["Adaptador de canal"]
    API["Otros clientes autorizados"] --> BOT["Servicio de conversación"]
    CH --> BOT
    BOT --> CH
    CH --> WA
    BOT <--> DB["Historial, conocimiento y pendientes"]
    BOT <--> AI["Proveedor de IA"]
    DB --> SYNC["Worker de integración"]
    SYNC <--> CRM["CRM"]
    OPS["Bandeja de atención humana"] <--> BOT
```

El worker de integración tiene límites, tiempos y recursos propios para que una caída del CRM no agote el servicio de atención. Puede ser un proceso del mismo proyecto. No se necesita un microservicio por agente.

La base del bot tiene credenciales, migraciones, backups y recuperación propios. Si se comparte infraestructura inicialmente, registrar esa dependencia y el alcance real de la autonomía; para tolerar fallos del servidor o base del CRM se necesita evitar ese punto de fallo compartido.

## Recorrido autónomo de un mensaje

1. El adaptador verifica la autenticidad del canal y guarda la entrada con una clave única por ámbito, cuenta y mensaje del proveedor. El acuse se emite después de la persistencia duradera según el protocolo del canal.
2. El bot resuelve una identidad y conversación locales y asigna secuencia de turno. No consulta al CRM como condición para crear la conversación.
3. Comprueba control humano, restricciones y autorización de respuesta en el servicio de conversación.
4. Construye contexto con historial local, datos conocidos y conocimiento aprobado que conserve vigencia.
5. La coordinación selecciona las funciones necesarias, resuelve ambigüedades e invoca IA con un presupuesto de ejecución.
6. Valida respuesta, referencias, datos captados y sujeto de cada dato. Distingue hechos, declaraciones, dudas y solicitudes.
7. En una transacción local guarda el resultado, las observaciones, la respuesta pendiente de envío y los eventos pendientes de integración.
8. El despachador revalida el estado de la conversación y las reglas del canal antes de enviar. Registra aceptación y estados de entrega sin confundirlos.
9. El worker sincroniza observaciones y referencias con CRM cuando esté disponible. El receptor aplica idempotencia y devuelve aceptación, rechazo o conflicto.
10. El bot registra el resultado de sincronización. Una respuesta al cliente solo afirma operaciones efectivamente confirmadas.

Los envíos de WhatsApp y la aplicación en el CRM son efectos externos separados: no forman una transacción atómica con la base local. El diseño utiliza pendientes persistentes, deduplicación y conciliación de estados inciertos.

## Qué puede hacer según las conexiones

| Situación | Puede continuar | Queda condicionado |
| --- | --- | --- |
| CRM conectado | Conversar, captar y sincronizar | Operaciones de negocio requieren autorización y resultado real |
| CRM temporalmente inaccesible | Historial, captación local, FAQ vigentes y atención humana independiente | Información dinámica, sincronización y operaciones del CRM |
| CRM todavía no configurado | Atención general con conocimiento aprobado cargado en el bot | Atribución y datos específicos que aún no se publicaron |
| Proveedor IA inaccesible | Guardar entradas, respaldo aprobado y atención humana | Generación IA hasta recuperación o alternativa configurada |
| Canal o Internet indisponibles | Conservar trabajos ya recibidos | Recepción y entrega reales hasta recuperación |
| Conocimiento ausente o vencido | Captar consulta y pedir aclaración o derivar | Respuestas comerciales que requieran información vigente |

Mientras el CRM esté desconectado, las capturas aparecen como pendientes de sincronización. No se presentan como contactos ya actualizados, registros confirmados o cupos reservados.

Una solicitud de inscripción o confirmación no se acumula como una acción futura autorizada solo por haber aparecido en el chat. El alcance inicial sigue siendo consultas y captación; cualquier ampliación requiere reglas de negocio explícitas.

## Integración por API y eventos

La primera integración puede implementarse mediante HTTP autenticado con una outbox persistente y un worker. El emisor guarda el cambio local y su evento pendiente en una misma transacción. El receptor deduplica y registra la aplicación. Este patrón permite recuperar fallos entre persistir un cambio y comunicarlo.

No se exige un broker para empezar. Si se incorpora más adelante, se conserva la semántica de confirmación y deduplicación. Los webhooks notifican cambios con autenticación, reintentos y una forma de recuperar lo que no se recibió.

### Contratos lógicos

Los siguientes nombres expresan responsabilidades; no son endpoints existentes. Se fijarán tras revisar `contracts` y los consumidores.

| Interfaz | Contenido mínimo | Condición |
| --- | --- | --- |
| Ingreso al bot | Ámbito, cuenta, mensaje, identidad de canal, fecha y contenido | Autenticado y deduplicado; CRM opcional |
| Consulta de conversación | Mensajes, estado, permisos y paginación | Historial del bot como autoridad |
| Captura hacia CRM | Identificador de observación, datos, sujeto, evidencia y referencias disponibles | Puede permanecer pendiente |
| Resultado CRM | Aceptado, rechazado o conflicto; versión e identificadores de negocio | Confirmación explícita de aplicación |
| Publicación de conocimiento | Evento o servicio, versión, vigencia, campos y fuente | Solo publicadores autorizados |
| Toma y liberación humana | Conversación, operador y revisión esperada | Comando al bot; éxito solo después de aceptación |
| Aviso de cambio o baja | Identificador, ámbito, versión y política afectada | Prioridad y confirmación según su efecto |
| Solicitud de envío externa | Origen, contenido o plantilla, autorización, vigencia e idempotencia | Pasa por el único despachador del canal |

El sobre de integración incluye versión de esquema, identificador estable, tipo, origen, fecha, entidad, versión o secuencia y correlación. Reutilizar una clave con contenido distinto produce conflicto.

Estados lógicos de sincronización: pendiente, en proceso con lease, aplicado, rechazado, conflicto y pendiente de intervención. Un fallo recuperable se reintenta con espera creciente y variación; un conflicto semántico no se resuelve mediante reintentos infinitos.

Definir orden por entidad para que una captura antigua no reemplace una corrección posterior. La deduplicación del receptor y la aplicación del cambio comparten transacción. Marcar aplicado solo después de una confirmación del receptor; un acuse de transporte no prueba aplicación del negocio.

Si el receptor aplicó el evento y se perdió la respuesta, la repetición devuelve el resultado previo. Recuperar ejecuciones abandonadas, alertar sobre retrasos y habilitar reproducción controlada de pendientes. Evitar bucles de sincronización mediante origen, versión y reglas de campos.

## Acceso a registros y asistencias del CRM

El bot consulta la información de la base del CRM mediante una API de negocio. El CRM ejecuta las lecturas y escrituras y aplica sus reglas. El bot no tiene credenciales de las tablas del CRM y el modelo no genera ni ejecuta SQL sobre ellas.

La independencia permite continuar la conversación sin CRM; conocer un estado actual de registro o asistencia sí requiere una respuesta vigente de su autoridad. El historial local y las publicaciones de eventos no sustituyen la confirmación de una inscripción.

| Necesidad | Flujo propuesto | Autoridad y condición |
| --- | --- | --- |
| Consultar eventos | Leer publicación local vigente o API de catálogo | CRM publica condiciones; bot respeta vigencia |
| Saber si la persona está inscrita | Identificar al solicitante y consultar por persona y evento | CRM devuelve inscripción y estado autorizados |
| Consultar asistencia | Consultar registro de asistencia de la persona al evento | Datos del CRM; autorización por persona y ámbito |
| Captar a un interesado | Guardar observación y sincronizar por operación definida | Captación local y aplicación confirmada en CRM |
| Solicitar inscripción | Invocar el flujo de registro habilitado, con datos, consentimiento y validaciones exigidos | CRM decide y confirma la inscripción |
| Confirmar participación | Invocar una transición habilitada y autorizada | CRM aplica su estado y devuelve resultado |
| Marcar asistencia | Usar el mecanismo autorizado de control de asistencia, por ejemplo el escáner o un operador habilitado | El texto libre del cliente no acredita presencia |

El alcance autónomo acordado sigue siendo responder consultas y captar datos. El acceso a registros y asistencias añade consulta autorizada. Los contratos pueden exponer operaciones de registro o confirmación, pero no quedan habilitadas para ejecución autónoma por la sola existencia de la conexión. La marcación de asistencia conserva el mecanismo validado del negocio.

### Flujo de consulta

1. El bot identifica conversación, cuenta de canal y solicitante. La identidad local se vincula al contacto CRM cuando existe evidencia suficiente.
2. Resuelve a qué evento se refiere la consulta. Ante ambigüedad, pregunta antes de buscar o asociar.
3. Una herramienta de alcance limitado llama al endpoint de negocio con identidad del solicitante, ámbito y referencias. La API comprueba permisos; un identificador propuesto por IA no autoriza acceso.
4. El CRM consulta su base y devuelve únicamente los campos necesarios, con estado y fecha de referencia.
5. El bot formula la respuesta usando ese resultado, sin transformar interés en inscripción, confirmación en asistencia ni una consulta en una escritura.

Una credencial de servicio autentica al bot, pero no concede a cualquier interlocutor acceso a registros de otras personas. El CRM comprueba también el sujeto y el ámbito de la consulta. Para operadores, comprobar rol y alcance. Datos no autorizados no se envían al modelo.

### Flujo de escritura cuando la operación esté habilitada

1. Identificar una petición explícita del usuario y completar requisitos del flujo existente. El modelo puede recoger datos; los validadores determinan si la operación está permitida.
2. Crear una solicitud con identificador de operación estable y protección contra repetición.
3. El CRM valida datos, consentimiento y transición y ejecuta la transacción en su base.
4. El resultado distingue pendiente, aplicada, rechazada o conflicto y conserva los identificadores de negocio.
5. El bot confirma al cliente únicamente el resultado aplicado. Una solicitud pendiente no se presenta como registro o asistencia completados.

Si el CRM está desconectado, el bot puede guardar una consulta o solicitud pendiente dentro del alcance habilitado. Antes de ejecutar una operación diferida debe volver a validar vigencia, consentimiento y condiciones del evento. No convertir una petición caducada en una inscripción automática al recuperar conexión.

El estado de una inscripción o asistencia publicado en caché siempre conserva su fecha. Cuando el usuario necesita confirmación actual y no se puede consultar al CRM, informar que está pendiente de verificar y mantener la conversación disponible.

## Conocimiento local y frescura

El bot almacena publicaciones aprobadas y versionadas del catálogo, eventos y FAQ. Para contenido proveniente del CRM conserva identificadores externos, fuente, versión, fecha de publicación y política de vigencia. La réplica de lectura no permite editar los estados de negocio del CRM.

Cuando el CRM usa `config_en_crm` y reglas de precedencia con vault o plantillas, el adaptador de publicación resuelve esas reglas y publica el resultado. No se necesita resolverlas consultando Java en cada mensaje.

Clasificar información por necesidad de frescura. Un texto general de un servicio y un cupo disponible no tienen la misma política. Si una condición, precio, fecha o disponibilidad requiere consulta vigente y esta falla, abstenerse de confirmarla y gestionar la consulta.

Una copia local puede quedar desactualizada si se interrumpe la integración. Definir validez máxima por tipo de dato y comportamiento al expirar; no prometer conocimiento inmediato de cancelaciones o cambios durante una interrupción.

Si el bot arranca sin CRM ni publicaciones previas, atiende con FAQ generales cargadas y aprobadas. No supone que conoce eventos o campañas todavía no publicados.

El historial y el resumen se guardan en el bot. Un resumen conserva referencias para revisar datos críticos. Separar identidad, intereses y contexto de eventos; admitir más de un evento de interés cuando la conversación lo requiera.

## Multiagente y clasificación

| Función | Trabajo | Contexto |
| --- | --- | --- |
| Atención y coordinación | Comprender, mantener tono y seleccionar recorrido | Historial, estado y conocimiento disponible |
| Eventos | Consultas de eventos y aclaraciones | Publicaciones vigentes y referencias autorizadas |
| Servicios generales | Explicar catálogo y orientar | Conocimiento general aprobado |
| Extracción y clasificación | Identificar datos, intención, interés y pendientes | Mensajes originales y datos conocidos |
| Revisión posterior | Proponer mejoras | Conversaciones autorizadas y resultados |

Los agentes se ejecutan bajo coordinación explícita, con permisos y presupuesto común. Cada especialización debe aportar calidad, conocimiento o un límite de responsabilidad verificable. No ejecutar todos los agentes para cada mensaje.

Mantener pruebas con conversaciones representativas para evaluar aporte, costo y tiempo. PydanticAI es candidato para delegación y validación estructurada; el dominio y los adaptadores mantienen límites que permiten cambiar la implementación.

Validar significado además de formato. Una frase sobre la ciudad de un familiar no actualiza la ciudad del interlocutor. Un interés no es inscripción y una solicitud no es una operación completada. Los campos ambiguos quedan pendientes o generan aclaración.

## Atribución de eventos y campañas

El bot conserva referencias técnicas que el canal o un enlace proporcionen de forma verificable. El CRM mantiene el catálogo de campañas y sus relaciones de negocio. El adaptador resuelve esas referencias cuando tiene información suficiente.

Distinguir origen técnico comprobado, declaración de la persona y origen desconocido. La guía documenta atribución de registros mediante landings; eso no demuestra que toda consulta de WhatsApp tenga campaña reconocible.

Si una referencia no puede resolverse sin CRM, conservarla para resolución posterior dentro de la política de datos. No fabricar identificadores. El evento consultado puede ser distinto del evento de la campaña de origen.

Conservar las entidades del CRM: contacto, interesado, asistente y oportunidad. La identidad local y la captura del bot se vinculan a ellas después de la aplicación confirmada. Los estados de inscripción y asistencia mantienen su significado y sus transiciones en el CRM.

## Control humano y políticas de canal

El estado de atención pertenece al bot: automática, pendiente de atención humana, tomada por operador y cerrada, con transiciones explícitas. Definir asignación, responsable, notificación y tratamiento cuando nadie está disponible.

Para mantener atención humana durante una caída del CRM, disponer de una bandeja accesible mediante URL y autenticación independientes del CRM. Su vista puede integrarse también en el CRM, pero esa vista no es el único acceso operativo.

La toma humana se confirma en el bot, cambia la revisión de atención e invalida respuestas automáticas pendientes. Serializar toma y despacho para evitar carreras dentro del servicio. Si un envío ya fue aceptado por el proveedor, no prometer su cancelación retroactiva.

Para los números migrados, una única capa de mensajería aplica permisos, bajas, límites, reglas de ventana y plantillas que correspondan al canal. Las herramientas IA producen propuestas; un despachador determinista decide su envío.

Las bajas recibidas en el canal se registran y aplican localmente antes de nuevos envíos. Una modificación solicitada desde CRM debe confirmar su aplicación en la autoridad de mensajería; no mostrarla como efectiva si sigue pendiente.

Los envíos de campañas originados en el CRM pasan por esa misma autoridad y conservan su validación de negocio. Si faltan autorización vigente o referencias necesarias, permanecen detenidos. No mantener dos despachadores activos para el mismo número durante la migración.

Audios, imágenes, documentos y stickers necesitan un comportamiento definido: procesamiento habilitado y probado o explicación breve y derivación. No ignorarlos silenciosamente. Las capacidades iniciales y sus límites deben figurar en el contrato del canal.

## Persistencia, orden y recuperación

El bot guarda mensajes, revisiones de conversación, observaciones, ejecuciones, publicaciones, pendientes de envío y eventos de integración. Los datos propios se escriben con transacciones y restricciones de unicidad.

Procesar conversaciones diferentes concurrentemente. En una misma conversación, definir secuencia de turnos, agrupación de mensajes si procede y control de revisión. Usar exclusión o leases válidos entre workers; un bloqueo de memoria no basta con varias réplicas.

Persistir resultado y pendientes antes de realizar efectos externos. Ante una caída, recuperar trabajos confirmados pendientes. Si el envío externo tiene resultado incierto, conciliar según las capacidades reales del proveedor; no repetir a ciegas.

Los estados de entrega externa se mantienen separados de los de ejecución IA y sincronización CRM. No prometer entrega exactamente una vez a través de sistemas externos.

Límites de concurrencia, tiempo y reintentos del conector CRM son independientes de los de IA y canal. La comprobación de disponibilidad del bot no falla solo porque CRM esté inaccesible; publica estado degradado de esa integración.

## Memoria, feedback y mantenimiento

Las conversaciones guardadas permiten continuidad; las correcciones revisadas permiten mejorar. Registrar versiones de instrucciones, modelos, conocimiento y validadores para explicar qué produjo una respuesta.

El ciclo de feedback es: detectar error, revisar, preparar cambio, evaluar con casos versionados, publicar y observar. Las respuestas generadas y afirmaciones de clientes no se convierten automáticamente en conocimiento oficial.

Separar configuración, secretos, módulos de dominio, canales, agentes, persistencia e integraciones. El contrato del CRM no debe aparecer como requisito obligatorio dentro de cada agente.

La API usa autenticación y permisos por ámbito. Las herramientas comprueban autorización y referencias. Tratar el texto del cliente como datos, nunca como permisos para ejecutar acciones.

Retención y eliminación abarcan historial, observaciones, réplicas y evaluaciones. Si una eliminación afecta sistemas desconectados, registrar su propagación pendiente y evitar que un reintento de un evento antiguo restaure datos eliminados.

Mantener backups, restauración probada, métricas, alertas y responsables. Medir carga, demora de pendientes, latencia, costos, fallos de integración y derivaciones sin atender. Una base separada aumenta obligaciones de operación y consistencia; incluirlas en la estimación.

## Migración desde el diseño descrito en la guía

1. Revisar `contracts`, `agentclient`, rutas IA, webhook, `MensajeriaSaliente`, consentimiento, bajas, panel, base y despliegue. Comprobar qué está activo.
2. Fijar contratos, propiedad de datos, política de canal y mecanismos de sincronización. Reutilizar reglas probadas cuando corresponda.
3. Construir servicio autónomo, historial, adaptadores, bandeja operativa y publicaciones de conocimiento. El arranque sin CRM debe estar probado.
4. Implementar y evaluar el conector CRM. Definir mapeo de identidades, aceptación de observaciones, conflictos y proyecciones.
5. Preparar migración del historial autorizado con identificadores y fechas preservados. Definir un punto de corte y reconciliar pendientes.
6. Para cada número migrado, desactivar el emisor y coordinador antiguos al activar los nuevos. Verificar webhook, suscripciones y ruta de estados según configuración real del proveedor. El cambio se prepara y prueba antes de ejecutarse.
7. Hacer que el panel CRM consulte o proyecte conversaciones y envíe comandos a la API del bot. Mantener acceso independiente para operadores.
8. Mantener otras rutas IA consumidas por el CRM. El adaptador antiguo puede servir en transición; documentar que la autonomía completa requiere el nuevo recorrido del canal.
9. Probar retorno con un único emisor activo, conciliación de mensajes y conservación de estados aceptados.

Este documento no cambia ninguna configuración de Meta ni del CRM. La implementación y el corte requieren acceso al código, credenciales operativas y evidencia de pruebas. No dar por habilitado WhatsApp por la existencia de código.

## Entregables y pruebas de aceptación

| Entregable | Verificación |
| --- | --- |
| Contratos y autoridades definidos | Sin propietarios contradictorios para mensajes, atención o campos |
| Bot autónomo | Inicia y mantiene conversación con CRM desconectado |
| Captación persistente | Reinicio conserva mensajes, observaciones y pendientes |
| Conocimiento local | FAQ vigentes funcionan; datos vencidos no se confirman |
| Conector CRM | Recuperación aplica capturas una vez y conserva resultados |
| Registros y asistencias | Consulta solo datos autorizados y distingue pendiente, inscripción, confirmación y presencia |
| Escrituras habilitadas | CRM valida y confirma la operación; un reintento no la duplica |
| Resolución de conflictos | Datos antiguos o ambiguos no pisan correcciones aceptadas |
| Canal independiente | CRM detenido no bloquea entrada y respuesta del número migrado |
| Handoff | Toma humana invalida pendientes y es operable sin CRM |
| Único despachador | Migración y retorno no generan respuestas dobles |
| Recuperación de envíos | Resultados inciertos se concilian según proveedor |
| Calidad IA | Respuesta útil, extracción correcta por sujeto y atribución honesta |
| Operación | Restauración, monitoreo, alertas y responsables comprobados |

Pruebas decisivas de la corrección: apagar el CRM durante una conversación; captar un dato; reiniciar el bot; continuar el chat; restaurar el CRM; sincronizar sin perder la observación ni duplicar su aplicación. Repetir también con confirmación CRM perdida y con actualización comercial en conflicto.

Probar eventos cancelados o expirados durante la desconexión, identidad no vinculada, campañas desconocidas, audios no soportados y toma humana durante envío. Probar los límites de infraestructura compartida si se elige esa opción.

Definir antes de activar los umbrales de latencia, calidad, capacidad, retraso de sincronización y costo. Las etapas construyen un servicio para producción; no se fija una fecha sin revisar código e integraciones.

## Instrucción para implementación

Construir el bot como servicio operativo independiente. Su conversación, historial, coordinación, captación y canal no deben requerir una llamada exitosa al CRM para cada turno. Integrar el CRM mediante adaptadores, publicaciones de lectura y sincronización persistente con confirmación y resolución de conflictos.

Mantener el CRM como autoridad de eventos, campañas e inscripciones. Mantener al bot como autoridad de su conversación, observaciones, atención humana y mensajería del número migrado. Las operaciones comerciales fuera de consultas y captación continúan sujetas a su autorización y confirmación.

Implementar el cambio sobre contratos comprobados y conservar funciones existentes mediante una migración explícita. Entregar código, migraciones, configuración sin secretos, pruebas con CRM desconectado, evaluaciones IA, monitoreo y procedimientos de corte y retorno.

## Referencias

- Documento proporcionado «RENASER Como funciona el CRM», páginas 2, 4, 5 y 6: describe la arquitectura de partida.
- AWS, transactional outbox: https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html
- PydanticAI, patrones multiagente: https://pydantic.dev/docs/ai/guides/multi-agent-applications/
- PydanticAI, salidas y validadores: https://pydantic.dev/docs/ai/core-concepts/output/
- PydanticAI, pruebas: https://pydantic.dev/docs/ai/guides/testing/
- PydanticAI, instrumentación: https://pydantic.dev/docs/ai/integrations/logfire/

Las herramientas citadas ofrecen capacidades de implementación. La independencia operativa, las responsabilidades y las pruebas anteriores son decisiones propuestas para cumplir la corrección solicitada; aún requieren implementación y validación.
