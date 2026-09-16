# Prompt para desplegar el CRM en AWS

> Se le pasa entero a la sesión de Claude que trabaje sobre la consola de AWS.
> Lleva dentro todo lo que ya se aprendió a golpes: cada aviso de abajo
> corresponde a un fallo real que se detectó probando, no a una precaución
> teórica.

> **Actualización 16/09:** el equipo eligió una sola instancia EC2 con Caddy, no
> App Runner. La guía operativa está en `16-despliegue-ec2-cli.md`. Este
> documento se conserva por el análisis de alternativas y los avisos, que siguen
> valiendo.

---

Eres responsable de poner en línea el CRM de eventos de RENASER en AWS. El
repositorio está listo y probado en local; lo que falta es el despliegue.

## La cuenta con la que trabajas

- Cuenta **renaserlab**, región **us-east-1** (Norte de Virginia).
- **Quedan unos 119 USD de créditos.** Es el presupuesto real: elige la
  arquitectura contando con eso y avisa antes de levantar nada que lo consuma
  rápido.
- El usuario de la consola tiene **permisos recortados** —los paneles de coste
  salen con «Acceso denegado»—. **Antes de empezar, comprueba que puedes crear
  ECR, App Runner y RDS.** Un despliegue que se para a mitad por un permiso que
  falta cuesta más que la comprobación.

## Lo que hay

## Lo que hay

Un solo servicio. El `Dockerfile` de la raíz tiene tres etapas: Node compila las
dos landings y la aplicación de Angular, un JDK 25 empaqueta el jar con ese front
dentro, y la imagen final es un JRE. Spring sirve la API, la consola, el escáner,
la página de la entrada y las landings desde el mismo origen.

```
/api/**                REST del CRM
/webhooks/**           WhatsApp
/inscribirse/*.html    las dos landings
/entrada, /escaner, /asistentes, /metricas, /ajustes   Angular
/actuator/health/liveness   sonda
```

Necesita PostgreSQL 16. Flyway crea el esquema al arrancar contra una base vacía.

## Lo que tienes que montar

**App Runner (imagen de ECR) + RDS PostgreSQL.** La razón de App Runner no es la
comodidad: **da un dominio con HTTPS desde el primer minuto**, y el escáner no
funciona sin HTTPS —la cámara del navegador se niega a abrirse fuera de
`localhost`—. Sin dominio propio, es la única vía rápida a un certificado válido.

Coste aproximado, a confirmar en la calculadora antes de crear nada: App Runner
con 1 vCPU y 2 GB ronda las decenas de dólares al mes, y una RDS
`db.t4g.micro` con 20 GB anda por debajo de esa cifra. Con 119 USD de crédito da
holgura para el evento y algunas semanas más, pero **no es infinito: pon una
alarma de presupuesto antes de terminar.**

Alternativa más barata si el crédito aprieta: una EC2 `t4g.small` con la
aplicación y Postgres en contenedores. Cuesta bastante menos, pero **hay que
resolver TLS igualmente** —dominio propio más Caddy o Let's Encrypt, o un ALB con
certificado de ACM— y el mantenimiento corre de vuestra cuenta. No lo dejes en
HTTP: la puerta se queda sin escáner.

**Nada de capa gratuita para el día del evento.** Un servicio que se duerme tarda
cerca de un minuto en levantar la JVM, y eso en la puerta es una cola parada.

### De dónde sale la imagen

App Runner con `Dockerfile` **solo despliega desde ECR**; el modo «desde código
fuente» no usa Dockerfile. Y **CloudShell no trae demonio de Docker**, así que ahí
no se puede construir. Tres caminos, por orden de cuál acaba antes:

1. **Construir en la máquina del equipo y empujar a ECR.** La imagen ya está
   construida en local (`renaser-crm:local`, unos 600 MB). Son tres comandos:
   `aws ecr get-login-password | docker login`, `docker tag`, `docker push`.
   Requiere credenciales de AWS en esa máquina: que las cree el dueño de la
   cuenta desde IAM, **nunca le pidas una clave de acceso por el chat**.
2. **CodeBuild** contra el repositorio de GitHub, empujando a ECR. Todo se
   configura desde la consola y no hace falta Docker en ningún portátil. Más
   piezas que montar, pero deja el despliegue repetible.
3. EC2 con Docker, construyendo allí mismo. Solo si se elige la alternativa
   barata de arriba.

Hay un `render.yaml` en la raíz: no sirve en AWS, pero **la lista de variables y
los comentarios que lleva sí**. Úsalo como inventario.

## Cinco cosas que romperán el despliegue si las pasas por alto

Las cinco se descubrieron probando, no razonando. No las reinterpretes.

### 1. La zona horaria del contenedor decide cuándo caducan los QR

Las horas de cada día se guardan como `LocalTime` y `hibernate.jdbc.time_zone:
UTC` las convierte al escribir. Una JVM en UTC —el valor por defecto en casi toda
plataforma— lee las 18:00 de la base como las **23:00**. Como el `exp` del ticket
es el fin del día del evento, un escaneo a las 18:30 devuelve `VENCIDO`.

El `Dockerfile` fija `TZ=America/Lima` y `-Duser.timezone=America/Lima`. **No los
quites y no cambies `ZONA_HORARIA` sin cambiarlos también: van juntos.**

Comprobación obligatoria tras desplegar, antes de abrir el registro:

```bash
curl -s https://<dominio>/api/eventos | python3 -m json.tool | grep -A2 fecha
```

Las horas tienen que coincidir con `vault/eventos/<slug>.md`. Si no coinciden, no
se abre el registro.

### 2. La sonda de salud NO puede ser `/actuator/health`

El health global incluye el indicador del correo. Sin SMTP configurado —o con
Gmail teniendo un mal rato— devuelve `DOWN` con la aplicación perfectamente sana,
y la plataforma reinicia el servicio en bucle. Peor: con el correo ya configurado,
una caída momentánea de Gmail reiniciaría el servidor **durante el evento**.

Usa `/actuator/health/liveness` y añade `MANAGEMENT_HEALTH_MAIL_ENABLED=false`.
El correo es un respaldo del QR, no puede tumbar el servicio.

### 3. Las claves del ticket se fijan UNA vez

`TICKET_PRIVATE_KEY` (Ed25519 PKCS#8 en base64) y `TICKET_PUBLIC_KEY` (X.509).
Fuera de `dev` la aplicación **no arranca sin ellas**, que es lo que se quiere.

**Cambiarlas invalida todos los QR ya repartidos**, sin excepción y sin aviso: el
escáner los da por firmados por otro. Se fijan antes de emitir el primer ticket
real y se guardan en Secrets Manager o Parameter Store.

Si el equipo ya generó un par, úsalo; está en `.keys/produccion-ed25519.json` en
la máquina de quien lo generó, y **no está en el repositorio**. Pídelo, no generes
uno nuevo por tu cuenta.

### 4. No existe `POST /api/eventos`

Los eventos se crean desde las notas de `vault/eventos/*.md` con la herramienta
del repositorio:

```bash
node tools/sembrar-eventos.mjs | psql "$DATABASE_URL"
```

Es idempotente y conserva el id del evento, así que los tickets ya emitidos siguen
valiendo. **Convierte las horas a UTC antes de escribirlas**, porque un INSERT a
mano se salta la conversión de Hibernate: escribir 18:00 en crudo hace que la
aplicación lo lea como las 13:00. Eso ya pasó una vez; la herramienta lo arregla,
pero si escribes SQL por tu cuenta tenlo presente.

El sembrador de `dev` (`RENASER_SEED_ENABLED`) **no sirve en producción**: solo
acepta un slug por arranque e inserta tres asistentes de ejemplo.

### 5. La landing va en otro dominio: hace falta CORS

La campaña de Meta manda a una landing alojada en Systeme.io, fuera del CRM. Sin
`CORS_ORIGENES` el navegador bloquea el `POST /api/intake`: **el formulario parece
funcionar, nadie queda inscrito y no salta ningún error visible.**

```
CORS_ORIGENES=https://<dominio>.systeme.io
```

Origen exacto, sin barra final, con el esquema. Comprobación antes de lanzar la
campaña:

```bash
curl -si -X OPTIONS https://<dominio-del-crm>/api/intake \
  -H "Origin: https://<dominio>.systeme.io" \
  -H "Access-Control-Request-Method: POST" | grep -i access-control-allow-origin
```

Si no devuelve el origen, **no se lanza la campaña**.

## Variables de entorno

Obligatorias o no arranca:

| Variable | |
|---|---|
| `DATABASE_URL` | JDBC, no la cadena `postgres://` de AWS: `jdbc:postgresql://<host>:5432/renaser?currentSchema=crm` |
| `DATABASE_USER`, `DATABASE_PASSWORD` | |
| `TICKET_PRIVATE_KEY`, `TICKET_PUBLIC_KEY` | ver punto 3 |
| `PORT` | App Runner usa 8080 por defecto, que es lo que expone la imagen; si cambias el puerto del servicio, esta variable tiene que acompañarlo |

Correo de la entrada (el QR llega al correo del asistente):

```
CORREO_HABILITADO=true
CORREO_REMITENTE=<la MISMA cuenta que autentica; Gmail no deja falsear el De:>
CORREO_RESPONDER_A=<o las respuestas caen en un buzón muerto>
CORREO_BASE_ENTRADA=https://<dominio-del-crm>
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=<cuenta>
MAIL_PASSWORD=<contraseña de APLICACIÓN de Google, no la normal>
MANAGEMENT_HEALTH_MAIL_ENABLED=false
```

Gmail aguanta unos 500 destinatarios al día. Por encima de eso, proveedor
transaccional (SES es lo natural en AWS, pero sacar SES del sandbox tarda y hay
que verificar el dominio: no lo pongas en la ruta crítica de un evento de hoy).

Canal de WhatsApp: **déjalo en `RENASER_CANAL_PROVEEDOR=fake`** salvo que P1
confirme credenciales y plantillas aprobadas. Con `meta` y algo mal puesto,
`PolicyGate` suprime todos los envíos en silencio.

Los secretos van en Secrets Manager o Parameter Store, nunca en la definición del
servicio ni en el repositorio. App Runner los lee de ahí con
«Secretos y variables de entorno», y así no quedan en texto plano en la consola.

**La RDS no debe ser pública.** App Runner llega a ella por un conector de VPC;
si la dejas accesible desde Internet para «probar más rápido», queda así.

## Orden, y el punto de no retorno

1. Base de datos vacía. Flyway crea el esquema al arrancar.
2. Claves del ticket fijadas en el entorno.
3. Servicio desplegado y respondiendo por HTTPS.
4. Comprobar la zona horaria (punto 1) y CORS (punto 5).
5. Crear los eventos con `tools/sembrar-eventos.mjs`.
6. **Prueba completa**: registro real desde la landing → correo recibido con el QR
   → escaneo **con un móvil de verdad** → `VALIDO` con el nombre → segundo
   escaneo `YA_ESCANEADO`.
7. Borrar los registros de prueba.
8. **Recién ahora** se reconstruyen y publican las landings.

A partir del 8 no se puede reiniciar la base ni cambiar las claves: deja sin
entrada a quien ya se inscribió.

## Las landings, al final

Son HTML autosuficientes que se generan, no se editan a mano:

```bash
# en "Landing page/config.json"
#   apiBase:      https://<dominio-del-crm>
#   baseEntrada:  https://<dominio-del-crm>
npm --prefix crm-ui run landing
# resultado en "Landing page/publicar/"
```

Eso es lo que se sube a Systeme.io, **tal cual**. Si alguien reconstruye la página
con el editor de Systeme.io se rompe: el guion se engancha al primer `<form>` de
la página y a los campos `#fullname`, `#email`, `#phone` y `#session`. Un
formulario nativo de Systeme.io no monta la casilla de consentimiento —sin ella el
CRM responde `422`—, no normaliza el teléfono a E.164 —`400`— y no enseña el QR.

Cada sesión inscribe en **su propio evento** (`eventosPorDia` en el config), así
que los cuatro slugs tienen que existir en la base antes de publicar.

## Reglas de trabajo

- **No inventes valores.** Dominio, horarios del evento, dirección del local,
  cuenta de correo: si no los tienes, pídelos. Un horario inventado hace caducar
  los QR a la hora equivocada.
- **No publiques secretos** en el chat ni en el repositorio: ni la contraseña del
  SMTP, ni la clave privada del ticket, ni las credenciales de AWS.
- **No borres ni reinicies la base** sin confirmación explícita, y nunca después
  del paso 8.
- Verifica cada punto con el comando que lleva al lado. «Debería funcionar» no
  cuenta: los cinco avisos de arriba pasaron todos la revisión teórica.

## Lo que todavía no funciona, y no es tu tarea arreglarlo

- **WhatsApp no manda nada** mientras el canal esté en `fake`. El QR llega igual:
  se ve en la landing al inscribirse y viaja por correo.
- **Nadie pasa de `REGISTRADO` a `CONFIRMADO`**, porque eso depende de que alguien
  pulse *Confirmo* en WhatsApp. Quien pasa por la puerta queda `ASISTIO`, y esa es
  la lista que separa a quien vino de quien no.
- **La consola no tiene autenticación.** Cualquiera con la URL ve la lista de
  asistentes con sus teléfonos completos. Es una decisión consciente del equipo
  para operar en la puerta, y es deuda pendiente. Si puedes ponerle al menos una
  contraseña básica delante sin retrasar el despliegue, hazlo; si no, dilo claro.
- **La puerta acepta una entrada de otro día.** El ticket caduca al acabar su día
  pero no tiene tope por abajo, así que una entrada del sábado pasa el miércoles.
  Está identificado y pendiente.
