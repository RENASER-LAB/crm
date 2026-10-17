# Investigación y decisiones

Fecha: 2026-10-02. Evidencia de código local y documentación oficial; no se comprobó producción.

## R1. Servicio nuevo sin sustituir de golpe el agente existente

**Decisión**: Crear `conversation-service/`, Python 3.12/FastAPI, como servicio operativo propio.
Conservar `agent-service/` y sus rutas consumidas por Java durante la migración.
**Motivo**: El bot actual depende de `PuenteAgente`, contexto Java, menús e inscripción determinista.
El servicio Python actual también resuelve redacción, flujos, landing y resúmenes.
**Alternativas**: Reemplazar `agent-service` entero arriesga consumidores ajenos al chatbot;
modificar solo el clasificador no elimina dependencia del canal Java.
**Evidencia**: `agent-service/src/event_agent/api/routes.py`,
`src/main/java/com/renaser/crm/renaser_crm/agentclient/application/PuenteAgente.java`.

## R2. Persistencia y sincronización

**Decisión**: PostgreSQL 16 propio, psycopg y migraciones SQL versionadas del nuevo servicio;
inbox/outbox transaccionales, workers separados por función y deduplicación en receptor.
No agregar Redis, broker ni microservicio por agente en la primera entrega.
**Motivo**: Se necesita guardar conversación y pendientes sin CRM; la outbox resuelve el fallo
entre persistir y notificar, pero no garantiza una entrega externa exactamente una vez.
**Alternativas**: RAM pierde trabajo; base CRM compartida introduce dependencia; broker inicial
no elimina las reglas de idempotencia y agrega operación.
**Fuente**: [AWS, transactional outbox](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html).

## R3. IA intercambiable y medible

**Decisión**: Puerto `MotorConversacional`, coordinador explícito y salida tipada. PydanticAI es
el primer candidato; se congela versión en lockfile después de una prueba Python 3.12,
salida estructurada, timeout, límites y proveedor elegido. Si falla, adaptar el SDK del proveedor
manteniendo el mismo puerto; LangGraph no entra en el recorrido nuevo.
**Motivo**: Las librerías permiten delegar y validar estructuras, pero no prueban exactitud
semántica, aislamiento operativo ni mejora de calidad. Empezar con coordinación simple;
solo agregar especialistas que mejoren la evaluación sin exceder presupuesto.
**Alternativas**: Ejecutar varios agentes siempre aumenta latencia/costo sin beneficio demostrado;
reescribir todos los agentes viejos no es necesario.
**Fuentes**: [Patrones PydanticAI](https://pydantic.dev/docs/ai/guides/multi-agent-applications/),
[salidas](https://pydantic.dev/docs/ai/core-concepts/output/),
[pruebas](https://pydantic.dev/docs/ai/guides/testing/).
El modelo actual documentado es DeepSeek; no se fija un modelo nuevo ni se activa facturación
por este diseño. La comparación usa modelo configurado, resultados y costo registrados.

## R4. Propiedad del canal y rutas existentes

**Decisión**: Adaptador de Meta en el servicio de conversación. Para números migrados,
`MensajeriaSalienteImpl` delega solicitudes al nuevo despachador, sin llamar a Meta por su cuenta.
El CRM conserva agenda, inscripción, ticket y máquina de estados.
**Motivo**: Hay emisores fuera de `PuenteAgente`: `MenuDelBot`, `EnvioEjecutor`, `RespuestaConsola`
y `RecordatorioInscripcion`. Mover solo el webhook o agente dejaría salidas duplicadas.
**Alternativas**: Dos gates editables por número divergen; dejar WhatsApp obligatorio en Java
incumple la autonomía.
**Fuente normativa del canal**: [WhatsApp Business Messaging Policy](https://whatsappbusiness.com/policy/),
consultada el 2026-10-02: autorización, bajas, ventana de 24 horas, plantillas y escalamiento.
Los detalles de payload/webhook se contrastarán también con las pruebas existentes de Meta;
no se acreditó la habilitación del número ni una llamada real a Meta en esta revisión.

## R5. Atención humana e identidad

**Decisión**: Bandeja Angular desplegable por separado (`conversation-ui/`) y autenticación propia
del bot con usuarios individuales, roles, sesiones revocables y permisos por cuenta.
El primer backend admite usuarios provisionados por administración, contraseña Argon2id,
sesión opaca HttpOnly/Secure/SameSite y protección CSRF; no depende del proceso Java.
La consola CRM enlaza o integra la bandeja, pero su disponibilidad no es requisito.
**Motivo**: El panel actual usa basic_auth en Caddy. Eso no aporta por sí mismo identidad
individual verificable para asignación, auditoría y autorización del nuevo servicio.
**Alternativas**: Reutilizar la contraseña compartida impide atribución; exigir OIDC externo
agrega una dependencia no configurada. OIDC queda como adaptador futuro.
**Evidencia**: `deploy/Caddyfile`, `crm-ui/src/app/core/auth/sesion.ts`,
`src/main/java/com/renaser/crm/renaser_crm/api/ConversacionesController.java`.

## R6. Alcance, datos y costos

**Decisión**: Paridad antes de corte, texto como primer incremento y audio acotado antes del
reemplazo completo. Imágenes/documentos/stickers derivan; no prometen interpretación.
Capturas se distinguen de ficha comercial; el CRM decide merge/conflicto.
Sin presupuesto/modelo/STT configurados se usa fake o derivación, sin consumo real implícito.
**Motivo**: «Todo CRM moderno» no es un criterio finito. Las seis historias acotan una entrega
útil para RENASER y dejan pagos/otros canales fuera. No se elimina información real aplicando
retención de pruebas.
**Alternativas**: OCR, voz en tiempo real, pagos y un motor comercial general amplían alcance
sin un requisito de negocio validado para esta sustitución.

## R7. Reproducibilidad de Spec Kit

**Decisión**: Reutilizar CLI 1.0.14.dev0 ya instalado desde `github/spec-kit`, commit
`d2ddd910266ad14afe79c5414c88ee316aca6e9a`; instalar integración Codex y hacerla predeterminada.
Mantener integración Claude y documentos de la característica 001.
**Motivo**: Evita reinstalar o actualizar una herramienta global que ya funciona. La procedencia
se comprobó en `direct_url.json` y `uv-receipt.toml`; el estado del proyecto verifica manifiestos.
**Fuente**: [Instalación oficial](https://github.github.io/spec-kit/installation.html).
No se afirma que esta compilación de desarrollo sea la última versión estable.

## R8. Transcripción de audio y presupuesto (T039/T041)

**Decisión**: Puerto `MotorTranscripcion` con doble `TranscriptorFake` y un adaptador real candidato,
`TranscriptorOpenAI`: API compatible con OpenAI `/audio/transcriptions` (SDK `openai`, ya incluido por
`pydantic-ai-slim[openai]`), `language=es`, `temperature=0` y `verbose_json` para obtener confianza por
segmento. Modelo, origen y tarifa se configuran; sin `CONVERSATION_STT_MODE=openai`, credencial,
modelo, tarifa y presupuesto vigente no se construye ni se llama. Descarga solo por `media_id` mediante
el puerto del canal; audio OGG/Opus, MP3 o WAV, ≤60 s y ≤10 MiB medido en los bytes.
**Motivo**: DeepSeek, el proveedor de texto documentado, no ofrece STT; un endpoint compatible evita
otra dependencia y permite cambiar de proveedor. La confianza por segmento habilita pedir aclaración.
**Pendiente**: el adaptador **no está fijado**: falta la prueba en español con audios reales autorizados,
la tarifa vigente y la autorización de gasto. Hasta entonces el audio se deriva a una persona.
**Presupuesto**: reserva atómica en PostgreSQL por recurso (`modelo`, `transcripcion`), alertas 80/100 %,
detención y circuito por fallos; un costo real desconocido imputa la reserva completa.

## Condiciones operativas externas

Número piloto habilitado, credenciales, presupuesto y política real de retención se incorporan
antes del piloto. No bloquean construir contratos, fakes y pruebas locales. La topología del
piloto debe declarar si comparte servidor con CRM; una base separada no elimina ese fallo común.
No hay decisiones de arquitectura sin ruta definida; compatibilidad/modelo y capacidad se
resuelven mediante tareas de medición antes de habilitar uso real.
