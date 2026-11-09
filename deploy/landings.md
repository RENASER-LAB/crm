# Generador de landings en producción (specs/010)

El servicio `landings` está apagado por perfil: un despliegue normal no lo arranca. Para encenderlo:

## 1. Subir la instancia a t3.medium (4 GB)

El generador compila las páginas y abre un Chromium para revisarlas, y con 2 GB no cabe junto al CRM.

1. **Antes, revisa la IP.** En EC2 → Instancias → la del CRM, mira si la IP pública es una **IP elástica**. Si no lo
   es, al apagar la instancia cambia la IP y el dominio `crm.23-21-173-90.sslip.io` deja de apuntar a ella.
   - Si no es elástica: crea una IP elástica y asóciala **antes**. Si cambia la IP, cambia también `DOMINIO`.
2. **Respalda la base:** `docker compose exec db pg_dump …`, como en `docs/16-despliegue-ec2-cli.md`.
3. **Cambia el tipo:** fuera del día de un evento, EC2 → Detener → Acciones → Cambiar tipo de instancia → `t3.medium`
   → Iniciar. El CRM vuelve solo (`restart: unless-stopped`).

## 2. Abrir el puerto 8444

En el grupo de seguridad de la instancia, abre el TCP 8444. Ahí vive el panel del
generador, con la misma clave del panel del CRM (`PANEL_HASH`).

## 3. El repositorio de la imagen

En ECR, crea el repositorio `renaser-landings`, o pon otro nombre en la variable del repo `ECR_REPO_LANDINGS`. El rol
de GitHub Actions necesita poder subir ahí, como ya puede con `renaser-agent`.

## 4. El `.env` y el compose de la instancia

Todo ajuste va en el `.env`, nunca escrito a mano en el `compose.yaml` (incidente del 13/10).

```
COMPOSE_PROFILES=landings          # o chatbot,landings si el bot nuevo ya está encendido
LANDINGS_AUTH=chatgpt              # opcional: chatgpt (suscripción) o apikey (clave); vacío = chatgpt si hay sesión
OPENAI_API_KEY=…                   # opcional: modo apikey, o respaldo de las fotos con IA en modo chatgpt
LANDINGS_MODELO=gpt-6.1-sol        # opcional: modelo de OpenAI del diseño y del cuestionario
LANDINGS_ESFUERZO=medium           # opcional: razonamiento (minimal, low, medium, high, xhigh, max)
LANDINGS_MAX_PASOS=120             # opcional: tope de pasos del diseño (comandos y cambios de archivos)
LANDINGS_PRESUPUESTO_USD=2.5       # opcional: solo avisa si un diseño costó más (Codex informa el costo al final)
```

**Suscripción de ChatGPT o clave.** El diseñador (Codex) y el cuestionario pueden ir con la suscripción de ChatGPT
(como «Sign in with ChatGPT» de Codex, sin pagar por uso) o con la clave de la API. Lo elige `LANDINGS_AUTH`; vacío,
usa la suscripción si hay una sesión de ChatGPT en el volumen `landings-codex` (`/app/codex/auth.json`) y la clave si
no. Ver «Suscripción de ChatGPT» más abajo. Las **fotos con IA** también van con la suscripción (la herramienta
de imágenes de Codex) y la clave queda de respaldo: ver «Fotos con IA y la suscripción».

**La clave de OpenAI.** Sin sesión de ChatGPT, el generador usa la API de OpenAI con clave (ya no Anthropic: `ANTHROPIC_API_KEY` no hace
falta para las landings; la sigue usando solo el servicio `agent` si `AGENT_LLM_MODEL` es de Anthropic). Si
`OPENAI_API_KEY` no está en el `.env`, el compose le pasa al generador la de los fondos de flyers,
`RENASER_FLYERS_FONDOS_API_KEY` (`${OPENAI_API_KEY:-${RENASER_FLYERS_FONDOS_API_KEY:-}}`), que ya existe en
producción: no hay que agregar nada. Para separar el gasto de las landings, pon una `OPENAI_API_KEY` propia. La cuenta
necesita saldo y acceso al modelo `gpt-6.1-sol`; si no, el panel lo dice («Sin saldo en OpenAI», «La clave de OpenAI no
funciona: revisa OPENAI_API_KEY…», «El modelo … no está disponible…»).

Costo esperado: entre 1 y 2,5 USD por evento (GPT-6.1 Sol cuesta la mitad que Opus 5.5). Es una estimación con los
tokens que informa Codex; queda en `trabajo/<evento>/informe.json` (`costo_usd`) y conviene compararla con el uso real
en platform.openai.com los primeros eventos.

### Suscripción de ChatGPT

Con la sesión de ChatGPT, Codex no recibe ninguna clave (si recibiera `CODEX_API_KEY`, esa clave ganaría sobre la
suscripción) y el costo del informe queda en 0. La sesión vive en el volumen `landings-codex`, montado en
`/app/codex` (`RN_CODEX_HOME`): Codex renueva los tokens solo y reescribe `auth.json`, así que no se borra con una
imagen nueva. Si falta o vence, el panel muestra «Falta iniciar sesión con ChatGPT en el generador» y el diseño se
corta con ese mensaje; se arregla repitiendo uno de estos dos caminos y tocando «Intentar de nuevo» (no hace falta
reiniciar el contenedor).

**A. Iniciar sesión en tu PC y copiar `auth.json` (recomendado).** En tu PC, con Codex instalado
(`npm i -g @openai/codex`), haz un inicio de sesión **solo para el servidor**, en una carpeta aparte: si copias el
`~/.codex/auth.json` que usas a diario, cada lado renueva los tokens y el otro queda fuera.

```
export CODEX_HOME=$(mktemp -d)                       # carpeta aparte, solo para el servidor
codex login -c cli_auth_credentials_store='"file"'    # abre el navegador: entra con la cuenta de ChatGPT
codex login status                                   # «Logged in using ChatGPT»
cat "$CODEX_HOME/auth.json"                          # copia el contenido (es un secreto: no lo pegues en chats)
```

Luego, en la instancia, por Session Manager (no deja el secreto en el historial de SSM, a diferencia de
`send-command`):

```
AWS_PROFILE=prod aws ssm start-session --region us-east-1 --target i-07b52f26e9f7fc4cb
sudo -iu ec2-user
cd ~/renaser
docker exec -i renaser-landings-1 sh -c 'umask 077; cat > /app/codex/auth.json'
#   pega el contenido de auth.json, Enter y luego Ctrl+D
docker exec -e CODEX_HOME=/app/codex renaser-landings-1 /app/agente/node_modules/.bin/codex login status
exit; exit
```

Al final borra la carpeta temporal en tu PC (`rm -rf "$CODEX_HOME"; unset CODEX_HOME`).

**B. Iniciar sesión dentro del contenedor con un código.** Sin copiar archivos: Codex muestra un enlace y un
código que se abren en cualquier navegador. Si ChatGPT no deja usar el código, activa el inicio de sesión con
código de dispositivo para Codex en la configuración de seguridad de ChatGPT, o usa el camino A.

```
AWS_PROFILE=prod aws ssm start-session --region us-east-1 --target i-07b52f26e9f7fc4cb
sudo -iu ec2-user
docker exec -it -e CODEX_HOME=/app/codex renaser-landings-1 \
  /app/agente/node_modules/.bin/codex login --device-auth -c cli_auth_credentials_store='"file"'
docker exec -e CODEX_HOME=/app/codex renaser-landings-1 /app/agente/node_modules/.bin/codex login status
```

Para volver a la clave: `LANDINGS_AUTH=apikey` en el `.env` y `docker compose up -d landings`. Para cerrar la sesión
del servidor: `docker exec renaser-landings-1 rm /app/codex/auth.json`.

Límites de la suscripción: el uso entra en el límite de Codex del plan de ChatGPT (se renueva cada pocas horas y por
semana). Al llegar, el diseño se corta con «Se llegó al límite de uso de la suscripción de ChatGPT» y se sigue con
«Intentar de nuevo» cuando se renueve; si urge, `LANDINGS_AUTH=apikey`. El modelo (`LANDINGS_MODELO`) tiene que estar
disponible para Codex con ese plan; si no, el panel lo dice («El modelo … no está disponible…»). No se usa
`forced_login_method = "chatgpt"` de Codex: si alguna vez le llegara una clave, Codex borraría `auth.json`.

#### Fotos con IA y la suscripción

En modo `chatgpt`, «Crear 4 fotos» usa la herramienta de imágenes que trae Codex (`image_gen`, feature
`image_generation` de `@openai/codex-sdk` 0.167.0): Codex llama a su backend de imágenes con la misma sesión de
`auth.json`, sin `OPENAI_API_KEY`, y el costo queda en 0 (entra en el límite del plan). Cada foto es un `codex exec`
corto (`agente/src/imagenes.ts`): sandbox de solo lectura, sin shell, sin red ni búsqueda web, con las fotos reales del
ponente como referencias locales. Codex deja el PNG en `/app/codex/generated_images/…`; el panel lo lee, lo recorta a
1024×1536 (la herramienta no recibe tamaño) y lo borra de ahí. Las fotos quedan como siempre en
`trabajo/_borradores/<borrador>/fotos-ia/` y `fotos-ia.json` (con `via: "chatgpt"` y `costo_usd: 0`). Tarda unos
minutos por las 4.

Cuándo usa la clave (`OPENAI_API_KEY`, Images API, ≈ 0,08 USD por foto):
- En modo `apikey`, siempre.
- En modo `chatgpt`, solo de respaldo: si la suscripción falla por otra cosa (la herramienta no está disponible para
  el plan o el modelo, no devolvió la foto, OpenAI saturado) y hay clave, sigue con la clave y el panel lo avisa
  («…así que se crearon con la clave de la API»). Sin clave, muestra el motivo.
- Nunca si falta o venció la sesión de ChatGPT, ni si se llegó al límite del plan: el panel lo dice («Falta iniciar
  sesión con ChatGPT en el generador», «Se llegó al límite de uso de la suscripción de ChatGPT») y no gasta la clave
  sin que nadie lo decida. Si urge, `LANDINGS_AUTH=apikey`.

**Sin probar todavía con la cuenta real:** las pruebas simulan Codex. La primera vez, crea fotos de prueba en el
panel y revisa en `fotos-ia.json` que digan `via: "chatgpt"`; si el plan no tiene la herramienta, aparece el aviso de
respaldo (o el motivo, sin clave).

#### Molde: fotos del ponente con el estilo del molde y su movimiento

Con una referencia «Que se parezca a esta», la captura del molde guarda además los recortes de sus imágenes grandes y
el movimiento de la página (`ficha-molde.json`: `imagenes` y `animaciones`). Antes de diseñar:

- Codex mira esos recortes (solo lectura, salida estructurada) y dice cuáles son fotos de una persona y qué papel
  cumplen. Por cada una de la **portada** o del bloque de **quien dirige** (hasta `LANDINGS_FOTOS_MOLDE_MAX`, 3 por
  defecto) se crea una foto del ponente con la herramienta de imágenes y la suscripción: sus fotos de Marca y del
  evento van como referencia de identidad y el recorte del molde solo como guía de composición (encuadre, pose, luz,
  fondo —transparente si el molde la tiene recortada—, estilo de ropa). Testimonios, grupos y galerías no se recrean.
- Solo con ponentes que tengan la IA autorizada en Marca y con la sesión de ChatGPT; nunca con la clave. Si no se
  puede (sin sesión, límite del plan, sin fotos del ponente) queda un aviso y el diseño usa las fotos reales.
- Las fotos quedan en `medios/molde-<ponente>-<n>.webp` y en `trabajo/<evento>/fotos-molde/` (con
  `fotos-molde.json`); «Intentar de nuevo» y los cambios las reutilizan. `informe.json` trae `fotos_molde` (`via`,
  creadas, reutilizadas, avisos). Cuesta 0 USD pero entra en el límite del plan: ~1 llamada de visión y 1 a 3 fotos por
  landing, unos minutos más. `LANDINGS_FOTOS_MOLDE=0` lo apaga.
- El movimiento (bucles, entradas, aparecer al bajar, hover) pasa al prompt del diseño, que lo rehace con CSS propio
  e IntersectionObserver, con `prefers-reduced-motion` y sin esconder contenido sin JS (control `sin_js`, avisa).

#### QA visual al terminar el diseño

Cuando las páginas pasan la revisión automática, una pasada de QA visual las mira como lo haría una persona:

- La revisión ya trae controles visuales deterministas (avisan, no bloquean), en celular (390 px) y escritorio
  (1440 px): `imagenes_repetidas` (la misma imagen dos veces en una página), `fotos_recortadas` (foto de persona
  cortada arriba o deformada), `texto_cortado` (texto cortado por su caja y quieto: la marquesina que quedó a medias),
  `casillas` (casillas desalineadas con su texto) y `escritorio_scroll`.
- Codex con visión y la suscripción de ChatGPT (solo lectura, salida estructurada, ~1 llamada por ronda) mira las
  capturas de cada página en las dos vistas y devuelve hallazgos: imágenes recortadas, deformadas o repetidas, texto
  desbordado, elementos desalineados, contraste ilegible, secciones vacías, animaciones rotas, solapamientos, scroll
  horizontal.
- Si hay hallazgos que se ven, el agente de diseño hace una ronda de arreglos con esa lista y se vuelve a revisar,
  hasta `LANDINGS_QA_VISUAL_RONDAS` rondas (2 por defecto; 0 = solo avisa). Si una ronda rompe un control que
  bloquea, se vuelve al diseño anterior. Lo que queda va a los avisos; el detalle, en `trabajo/<evento>/qa-visual.json`
  y en `qa_visual` de `informe.json`.
- Sin la sesión de ChatGPT (o con `LANDINGS_AUTH=apikey`) la parte con IA se salta con un aviso y solo quedan los
  controles deterministas (sus hallazgos también abren la ronda de arreglos, que con la clave se paga como el diseño).
  Nunca hace fallar la generación. `LANDINGS_QA_VISUAL=0` lo apaga entero.

**El sandbox del agente (`LANDINGS_SANDBOX`).** Codex corre los comandos del diseño (compilar, revisar, leer
archivos) dentro de su sandbox (bubblewrap, `workspace-write`): solo puede escribir en `sitio/`, `trabajo/<evento>/` y
`salida/`, y al terminar el agente deshace lo que haya escrito fuera de la carpeta del evento (`agente/src/guardia.ts`).
**Sin probar todavía en la instancia:** Docker, con su perfil seccomp por defecto, suele no dejar crear los espacios de
nombres que usa bubblewrap. Si el primer diseño falla con errores de «sandbox», «bwrap» o «namespace», hay que decidir
entre dos opciones: `LANDINGS_SANDBOX=danger-full-access` en el `.env` (sin sandbox de Codex: el contenedor hace de
límite y la guardia sigue deshaciendo lo escrito fuera de la carpeta del evento, pero el agente podría escribir en otras
rutas del contenedor), o darle al contenedor un perfil seccomp que permita espacios de nombres de usuario.

Ya no hay que copiar nada a mano: el despliegue automático (spec 014) copia a la instancia el `deploy/compose.yaml`,
`deploy/crm.caddy`, `deploy/Caddyfile` y `deploy/Caddyfile.chatbot` de `main`, recrea Caddy y comprueba que la clave
siga puesta. El paso a `t3.medium` está en `deploy/subir-a-t3-medium.md`.

## 5. Primer despliegue

Un push a `main` (o «Run workflow») corre las pruebas del generador, sube la imagen y, si el servicio existe, corre
`docker compose up -d landings`. A mano:

```
docker pull <registro>/renaser-landings:<sha> && docker tag … renaser-landings:local && docker compose up -d landings
```

Comprueba que `https://<dominio>:8444/` pida la clave y abra el panel. En la consola, el menú **Landings** abre el
mismo panel dentro de la consola, sin volver a pedir la clave, y en una variante «Crear con el generador de landings»
lleva ahí. La consola deja la clave en la cookie `rn_generador` al entrar y el `:8444` la pasa a `Authorization`
(`deploy/crm.caddy`, snippet `landings`): por eso hay que copiar el `crm.caddy` de `main` y recargar Caddy.

## 6. «Preparar con IA» desde el CRM

En una campaña, «Lista para publicar» → «Preparar con IA» / «Reintentar con IA» de una landing hace que el CRM le pida
la landing al generador por la red interna, siga su avance y, al terminar, le pida publicarla como versión nueva
(pasa por la revisión y la aprobación de siempre). Para eso el servicio `app` recibe del compose:

| Variable | En el compose | Qué hace |
|---|---|---|
| `RENASER_LANDINGS_MODO` | `${RENASER_LANDINGS_MODO:-}` | `http` = habla con el generador; vacío o `apagado` = no |
| `RENASER_LANDINGS_URL` | `http://landings:8790` | el panel por la red interna, sin clave (no el `:8444` de Caddy) |

No hay que escribirlo a mano: el despliegue (`deploy/desplegar.remoto.sh`, acción `archivos`) pone
`RENASER_LANDINGS_MODO=http` en el `.env` **solo** si `COMPOSE_PROFILES` trae `landings` y la variable falta. Un valor
ya puesto no se pisa (para apagarlo sin quitar el perfil: `RENASER_LANDINGS_MODO=apagado`). Sin el perfil queda
vacío: el CRM arranca con `landings.generador modo=apagado` y el borrador falla al instante con «El diseñador de
landings no está encendido. Puedes reintentarlo más tarde o subir una landing hecha afuera.». Si el modo es `http`
pero el contenedor no corre, el CRM responde lo mismo.

Para comprobarlo: `docker compose logs app | grep landings.generador` debe decir `modo=http url=http://landings:8790`.

Plazos (opcionales, en el `.env`): `RENASER_LANDINGS_TIMEOUTMS` (cada consulta, 10 000 ms),
`RENASER_LANDINGS_PUBLICARTIMEOUTMS` (publicar: el panel compila la landing y la sube al CRM antes de responder;
300 000 ms) y `RENASER_LANDINGS_ESPERAMS` (cada cuánto se pregunta el avance, 5 000 ms). Estas tres no están en el
compose: para usarlas, añádelas también al `environment` del servicio `app`.

Para que **diseñe** hace falta una clave de OpenAI con saldo (paso 4). Sin ella, el pedido llega al generador pero el
trabajo termina en «Algo falló» con la causa.

## 7. Traer los eventos que ya se hicieron en la máquina del equipo (opcional)

Los volúmenes empiezan con lo que trae la imagen. Para traer eventos ya diseñados o las fotos de la marca:

```
docker compose cp ./sitio/src/eventos/<evento> landings:/app/sitio/src/eventos/
docker compose cp ./trabajo/<evento> landings:/app/trabajo/
docker compose cp ./marca/fotos landings:/app/marca/
```

## 8. Un subdominio propio, como en Systeme.io (opcional)

Para que cada landing se abra en `https://eventos.escuelarenaser.com/<ruta>` con su «Ruta URL»:
`deploy/landings-subdominio.md`. No depende del generador: lo sirve el CRM.

## Volver atrás

Quita `landings` de `COMPOSE_PROFILES` y corre `docker compose up -d`: el CRM sigue igual («Preparar con IA» dice
que el diseñador no está encendido; para que lo diga desde el arranque, `RENASER_LANDINGS_MODO=apagado`). Las landings ya publicadas
siguen en `/l/`, porque las sirve el CRM y no el generador.
