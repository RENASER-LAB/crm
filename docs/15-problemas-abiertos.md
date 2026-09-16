# Problemas abiertos — 16/09/2026

Estado real del proyecto a día de hoy, escrito desde P1 (canal WhatsApp, agenda y puente al
agente) mientras se conectaba el Cloud API contra la cuenta de Meta de verdad.

**Todo lo que sigue está verificado**, no supuesto: cada punto dice cómo se comprueba. Lo que no
pude comprobar está marcado como tal.

Orden: primero lo que impide que algo funcione, después lo que necesita que una persona decida, y
al final las trampas conocidas y la deuda reconocida.

---

## 1. Bloqueantes

### 1.1 `main` está en rojo: el teléfono completo sale por la API

```
ContratoYRobustezIT.elTelefonoCompletoNoSaleNuncaPorLaApi

Expecting actual:
  ..."telefono":"+51999888777","telefonoEnmascarado":"+51 9** *** 777"...
not to contain: ["+51999888777", "999888777"]
```

**Qué pasó.** El commit `39e7c54` añadió deliberadamente `telefono` en E.164 completo a
`AsistenteResumen` y `AsistenteDetalle`, con su justificación escrita en el javadoc: la consola es
la herramienta del equipo en la puerta y necesita el número real.

**Por qué es un problema.** Ese mismo commit **no actualizó la prueba de P2** que afirma lo
contrario, y que sigue en el repositorio comprobando tres respuestas distintas —listado, detalle y
búsqueda filtrada— para asegurarse de que el número nunca sale.

No es un fallo técnico: son **dos intenciones enfrentadas** dentro del mismo repositorio. Alguien
escribió una regla de privacidad como prueba automatizada y alguien la rompió después por una
razón de producto. Las dos posiciones son defendibles; lo que no se sostiene es que convivan.

**Quién lo resuelve.** P2 y quien hizo `39e7c54`. Hay dos salidas y ninguna es técnica:

- Se acepta que la consola necesita el número → se actualiza la prueba y se deja constancia de
  por qué se relajó la regla.
- Se mantiene la regla → se revierte el campo y la consola resuelve el teléfono por otra vía.

**Mientras tanto** la suite completa no pasa, así que nadie puede distinguir «rojo por esto» de
«rojo por lo mío». Es lo primero que conviene cerrar.

> Verificación: `./mvnw -Djava.version=21 clean verify`. Falla 1 de 91 de integración; las 211
> unitarias pasan.

---

### 1.2 El despliegue de AWS corre con el canal simulado, y no puede cambiarse

El servicio está arriba (`db`, `app` y `caddy` sanos, certificado emitido), pero **no manda ni
recibe ningún WhatsApp**: corre con `renaser.canal.proveedor=fake`.

Y no se arregla poniéndolo en `meta`, porque hasta el commit `a765431` el arranque se caía entero:

```
Encountered invalid @Scheduled method 'refrescar':
Could not resolve placeholder 'renaser.canal.meta.plantillas-refresco-ms'
```

`MetaProperties` cuelga de `renaser.meta`, no de `renaser.canal.meta`. La ruta estaba mal escrita
en el `@Scheduled` de `PlantillasRefresco`, y un placeholder sin resolver **tumba el contexto
completo**, no sólo ese bean.

**Qué hace falta.** Desplegar una imagen que incluya `a765431` y añadir al entorno del servidor:

```
RENASER_CANAL_PROVEEDOR=meta
META_APP_SECRET=…
WHATSAPP_TOKEN=…
WHATSAPP_PHONE_NUMBER_ID=…
WHATSAPP_BUSINESS_ACCOUNT_ID=…
WEBHOOK_VERIFY_TOKEN=…
```

> La zona ciega que dejó pasar este fallo ya está cerrada: `CanalMetaArranqueIT` levanta un
> contexto con `proveedor=meta` y credenciales de mentira. Comprobada por mutación.

---

### 1.3 El webhook no está registrado: no entra absolutamente nada

Hoy el sistema **sabe hablar pero no escuchar**. Está comprobado que un WhatsApp sale y llega a un
teléfono real (`hello_world`, `message_status: accepted`, recibido). Lo que nadie ha podido hacer
todavía es responder: Meta no tiene a dónde entregar.

En cadena, esto es lo que **no existe** mientras el webhook no esté:

- Nadie puede pulsar *Confirmo* → nadie pasa de `REGISTRADO` a `CONFIRMADO`
- Nadie puede pulsar *No podré* → no se cancelan envíos ni se pregunta el motivo
- **El chatbot no existe**: no hay nada a lo que responder
- No vuelven los acuses de entrega (enviado / recibido / leído)

**Qué hace falta.** Registrar `https://<dominio>/webhooks/whatsapp` en la consola de Meta con el
mismo `WEBHOOK_VERIFY_TOKEN` del servidor y, después de guardar, **suscribir el campo `messages`**.

> ⚠️ Si falta la suscripción a `messages` **no llega nada y Meta no da ningún error**. Todo
> aparenta estar bien configurado y simplemente no pasa nada. Es la trampa más cara del proyecto.

---

### 1.4 Ninguna plantilla propia está aprobada

La cuenta tiene 5 plantillas, y las 5 son las de ejemplo que Meta regala (`hello_world`,
`jaspers_market_*`). Ninguna de las nuestras existe todavía.

```
plantillas.sync.ok vistas=5 aprobadas=5 cambiadas=5
```

**Consecuencia.** Todo mensaje que iniciemos nosotros —confirmación, recordatorios, QR, encuesta—
exige plantilla aprobada por Meta. Sin ellas **no sale ninguno**. El gate los suprime con
`PLANTILLA_NO_APROBADA`, que es el comportamiento correcto.

**Lo que sí funciona sin plantillas:** responder a quien escribió primero. Un mensaje entrante abre
una ventana de 24 h en la que se puede mandar texto libre. Es decir, **el chatbot puede
funcionar antes que los recordatorios**.

**Quién lo resuelve.** Sólo quien tenga la sesión de Meta. Y hay que contar con que la revisión
tarda lo que Meta quiera y que cerca de la mitad de las plantillas rebota a la primera.

---

### 1.5 La cuenta de Meta es de prueba: 5 destinatarios

`Test WhatsApp Business Account`. Sólo escribe a números validados a mano, hasta cinco, y cada
persona tiene que introducir un código en su propio teléfono.

```
(#131030) Recipient phone number not in allowed list
```

**Para asistentes reales** hace falta un número de producción con verificación del negocio, que es
un trámite de días. **Ningún ajuste de código cambia esto.**

---

## 2. Decisiones pendientes de una persona

### 2.1 El QR se programa para quien se registra, aunque nunca confirme

`IntakeController` emite el ticket **al registrarse** desde el commit `8148624`, no al confirmar.
Como `TicketEmitido` es el evento del que cuelga la programación del `qr_acceso`, ahora **quien se
registra y nunca responde también tiene su QR programado**.

No rompe nada —la hora del envío sale del día del evento, y `emitirSiFalta` es idempotente— pero
cambia la semántica respecto a lo que estaba planteado.

**Hay que decidir** si eso es lo deseado. Si no lo es, se corrige con una regla de supresión en
`scheduling/`, no con un cambio de contrato.

### 2.2 `contracts/templates.md` pide algo que Meta no permite

El contrato dice que los botones de `confirmacion_registro` deben llevar «exactamente los textos
`CONFIRMO` y `NO_PODRE`». **Meta elimina el guion bajo** del texto visible de un botón de respuesta
rápida: se escribe `NO_PODRE` y guarda `NOPODRE`.

Ya está resuelto por el lado del código —`BotonId` normaliza, así que el botón puede decir
«No podré» con tilde y espacio y seguir resolviendo al mismo id— pero **el contrato sigue diciendo
algo imposible**. Propuesta para P2: cambiar esa línea por «los ids que P1 reconoce son `CONFIRMO`
y `NO_PODRE`; el texto visible puede ser cualquiera que normalice a ellos».

---

## 3. Trampas conocidas

Cosas que ya costaron tiempo y volverán a costarlo si no están escritas.

### 3.1 El perfil `meta` pierde contra el `.env`

Arrancar con `-Dspring-boot.run.profiles=dev,meta` **no basta**. El arranque documentado carga el
`.env` al entorno con `set -a; . ./.env; set +a`, y **las variables de entorno ganan a cualquier
archivo de configuración**, perfiles incluidos. Con `RENASER_CANAL_PROVEEDOR=fake` en el `.env`, la
aplicación levanta tan campante con el canal simulado y el único síntoma es un silencio.

Desde `a765431`, `CanalConfig` detecta la contradicción y lo dice en el log. La salida es poner
`RENASER_CANAL_PROVEEDOR=meta` en el `.env`, o anteponerlo al comando.

### 3.2 `demo,meta` no arranca

Parece la combinación natural y no lo es:

```
Faltan TICKET_PRIVATE_KEY/TICKET_PUBLIC_KEY. Solo se generan solas en dev o test.
```

`demo` no está en esa lista. Para el canal real en local, **`dev,meta`**. Para producción, sin
perfil y con el par de claves puesto a mano — que es lo correcto: una clave generada al vuelo
invalidaría todos los QR ya repartidos en el siguiente reinicio.

### 3.3 Spring no lee `.env`

No hay dotenv en el `pom.xml`. Rellenar el archivo no exporta nada: hay que cargarlo al entorno
antes de arrancar, o las credenciales llegan vacías y `CanalConfig` se niega a levantar.

### 3.4 `/actuator/health` devuelve `DOWN`

No por nada roto: el indicador del correo reporta `no password specified`. Si alguna plataforma de
despliegue decide con ese endpoint si el servicio está sano, **rechazará el despliegue**. Conviene
resolverlo antes de que pase, no después.

### 3.5 La §6 de `docs/14-despliegue.md` está desactualizada

Dice que WhatsApp no manda nada porque falta `MessagingContextSource`. **Ya no es cierto**:
`DominioMessagingContextSource` se entregó en `8c7d711`, el mismo commit que añadió ese documento.
La razón real es la de 1.2.

---

## 4. Deuda reconocida

### 4.1 Los stand-in de P2 mandan en `dev`, `demo` y `test`

`RegistroMessagingContext` y `TicketAssetStub` pasaron de `@ConditionalOnMissingBean` a
`@Primary`, así que en esos tres perfiles ganan a la implementación real. Hay un motivo: el harness
de la demo fabrica contextos que no están en ninguna tabla, y varios IT de P1 mueven el estado de
la inscripción a mano.

**Efecto práctico que sorprende:** en `dev`, alguien dado de alta por el intake real **no** existe
para la agenda ni para el chatbot.

```
schedule.sin_contexto asistenteId=… - no se programa nada para esa persona
```

Para probar con personas reales hay que arrancar **sin** `dev`.

### 4.2 Nadie puebla `numero_whatsapp`

Es tabla de P1. `tierPermite` cae en el tope de configuración (250). Con cuenta de prueba da igual
—la lista de destinatarios frena mucho antes— pero con un número de producción real, no.

### 4.3 El agente de P4 no está corriendo

`agente.modo=http` apunta a `http://localhost:8000`. Si no hay nadie ahí, el sistema responde
igual con una plantilla fija: nunca se queda callado, pero tampoco conversa. Además necesita una
clave de LLM (`DEEPSEEK_API_KEY` o `ANTHROPIC_API_KEY`) o arranca sin poder pensar.

---

## 5. Lo que sí está comprobado que funciona

Para que el documento no dé una impresión peor que la realidad:

| | Evidencia |
|---|---|
| Sale un WhatsApp real a un teléfono | `wamid.HBgLNTE5Mzc1MjAzOTUV…`, recibido |
| Las credenciales, permisos y WABA son correctos | `GET /message_templates` responde |
| El backend lee las plantillas de Meta | `plantillas.sync.ok vistas=5 aprobadas=5` |
| El esquema y las entidades cuadran | `ddl-auto: validate` arranca sin quejarse |
| La agenda, el inbox y el gate | 211 unitarias · 90 de 91 de integración |

Lo que falta para el ciclo completo no es código: es el webhook, las plantillas aprobadas y un
número de producción.
