# Agentes con la suscripción de ChatGPT (spec 028)

El Analista de Proyecto (`POST /agent/analisis-proyecto` del servicio `agent`) piensa con la **suscripción de ChatGPT**,
igual que el generador de landings: ejecuta el CLI de Codex (`@openai/codex@0.167.0`, el mismo del generador) con
`AGENTES_MODELO=gpt-6.1-sol` y `AGENTES_ESFUERZO=xhigh`. No paga por uso. Si el plan llega a su límite, la sesión vence o
no hay sesión, **reintenta una sola vez con la clave de API** (DeepSeek) si hay una, y el resultado lo dice
(`proveedor=CLAVE_API`, `motivo=limite_plan|sesion_vencida|sin_sesion`). Sin clave, la tarea queda fallida con ese motivo
y se reintenta desde la consola.

## Cómo funciona (lo que hay que saber para no romperlo)

- La sesión vive en el volumen **`agentes-codex`**, montado en `/app/codex` (`AGENTES_CODEX_HOME`): Codex renueva los
  tokens y reescribe `auth.json`, así que el volumen es persistente y con escritura. Sobrevive a una imagen nueva.
- Es una sesión **propia del servidor**: aparte de la del generador de landings (`landings-codex`) y de la de tu PC. Si
  dos lugares comparten un mismo `auth.json`, cada uno renueva los tokens y el otro queda fuera.
- En modo suscripción, a Codex **nunca** le llega una clave: si le llegara `CODEX_API_KEY`, Codex la usaría en vez de la
  suscripción. El agente filtra el entorno de Codex (nada que parezca clave, contraseña o cadena de conexión). Tampoco se
  usa `forced_login_method`: con una clave a la vista, Codex «cerraría la sesión» y borraría `auth.json`.
- Una sola ejecución de Codex a la vez (candado dentro del servicio): dos a la vez pisarían la renovación de tokens.
  Una tarea que llega mientras otra corre espera su turno, dentro del tope `AGENTES_TIMEOUT_S` (900 s).
- Codex corre en solo lectura, sin red, sin aprobaciones y en un directorio vacío que se borra al terminar.
- `/health` del agente dice `agentes: {modo, listo, sesion_chatgpt, respaldo_clave}` (sin secretos).

Variables (`deploy/env.ejemplo`): `AGENTES_AUTH` (`chatgpt`, `apikey` o `falso`; vacío = `chatgpt` si hay sesión, si no
`apikey`), `AGENTES_MODELO`, `AGENTES_ESFUERZO` (`minimal|low|medium|high|xhigh|max`), `AGENTES_TIMEOUT_S`.

## Iniciar sesión (solo para el servidor)

Si falta o vence, `/health` y las tareas dicen «sin sesión» o «sesión vencida». Se arregla con uno de estos dos caminos; no
hace falta reiniciar el contenedor. El contenedor se llama `renaser-agent-1`.

**A. Iniciar sesión en tu PC y copiar `auth.json` (recomendado).** En tu PC, con Codex instalado
(`npm i -g @openai/codex`), haz un inicio de sesión **solo para el servidor**, en una carpeta aparte: si copias el
`~/.codex/auth.json` que usas a diario, cada lado renueva los tokens y el otro queda fuera.

```
export CODEX_HOME=$(mktemp -d)                       # carpeta aparte, solo para el servidor de agentes
codex login -c cli_auth_credentials_store='"file"'    # abre el navegador: entra con la cuenta de ChatGPT
codex login status                                   # «Logged in using ChatGPT»
cat "$CODEX_HOME/auth.json"                          # copia el contenido (es un secreto: no lo pegues en chats)
```

Luego, en la instancia, por Session Manager (no deja el secreto en el historial de SSM, a diferencia de `send-command`):

```
AWS_PROFILE=prod aws ssm start-session --region us-east-1 --target i-07b52f26e9f7fc4cb
sudo -iu ec2-user
cd ~/renaser
docker exec -i renaser-agent-1 sh -c 'umask 077; cat > /app/codex/auth.json'
#   pega el contenido de auth.json, Enter y luego Ctrl+D
docker exec -e CODEX_HOME=/app/codex renaser-agent-1 codex login status
exit; exit
```

Al final borra la carpeta temporal en tu PC (`rm -rf "$CODEX_HOME"; unset CODEX_HOME`).

**B. Iniciar sesión dentro del contenedor con un código.** Sin copiar archivos: Codex muestra un enlace y un código que se
abren en cualquier navegador. Si ChatGPT no deja usar el código, activa el inicio de sesión con código de dispositivo para
Codex en la configuración de seguridad de ChatGPT, o usa el camino A.

```
AWS_PROFILE=prod aws ssm start-session --region us-east-1 --target i-07b52f26e9f7fc4cb
sudo -iu ec2-user
docker exec -it -e CODEX_HOME=/app/codex renaser-agent-1 \
  codex login --device-auth -c cli_auth_credentials_store='"file"'
docker exec -e CODEX_HOME=/app/codex renaser-agent-1 codex login status
```

Para volver a la clave de API: `AGENTES_AUTH=apikey` en el `.env` y `docker compose up -d agent`. Para cerrar la sesión del
servidor: `docker exec renaser-agent-1 rm /app/codex/auth.json`.

## Límite del plan: la cuenta compartida

Con la suscripción, el uso entra en el límite de Codex del plan de ChatGPT (se renueva cada pocas horas y por semana).
**Si el agente usa la misma cuenta de ChatGPT que el generador de landings, comparten ese límite**: un diseño largo de
landing puede dejar sin cupo al reporte, y al revés, con `xhigh` cada reporte consume bastante. Recomendaciones:

- Usar, si se puede, una cuenta distinta para el agente.
- Si es la misma, programar los agentes **de madrugada** (fuera del horario en que se diseñan landings) y no encadenar
  muchos proyectos seguidos.
- Dejar `DEEPSEEK_API_KEY` puesta: es el respaldo cuando el plan llega a su límite (cuesta centavos por reporte).
- Si urge y el plan no alcanza: `AGENTES_ESFUERZO=high` baja el consumo.

## Sin probar todavía con la cuenta real

Las pruebas simulan Codex (un ejecutable falso que habla JSONL). La imagen se probó con el Codex real y una sesión falsa: acepta todas las banderas, llega a la API y el agente clasifica el 401 como `sesion_vencida` (y pasa al respaldo). Falta probarlo con una sesión de verdad. La primera vez, con la sesión puesta: genera un reporte
desde la consola y revisa en los registros del agente (`docker logs renaser-agent-1`) que diga `proveedor=SUSCRIPCION`; si
el modelo `gpt-6.1-sol` no está disponible para el plan, el motivo es `modelo_no_disponible` y se usa el respaldo con la clave (el detalle queda en el log, sin secretos).
El sandbox de Codex (solo lectura) puede quejarse dentro de Docker si el contenedor no deja crear espacios de nombres: el
agente no le pide ejecutar comandos, así que no debería afectar; si afecta, es el mismo caso de `LANDINGS_SANDBOX`
(`deploy/landings.md`).

## Chat de ventas (spec 041)

`POST /agent/conversacion/responder` (el agente que conversa por WhatsApp; lo llama solo el bot, con `X-Agente-Token`) usa el
**mismo proveedor** (`suscripcion_chatgpt.py` + `seleccion.py`), pero con lo suyo para que un reporte largo no haga esperar a un lead:

- **Sesión aparte**: volumen **`agentes-codex-chat`**, montado en `/app/codex-chat` (`AGENTES_CHAT_CODEX_HOME`), con **su propio**
  inicio de sesión (mismo procedimiento A o B de arriba, cambiando `CODEX_HOME=/app/codex-chat`). **No** se copia el `auth.json`
  del analista: dos lugares con el mismo archivo se quitan los tokens. Candado propio: un reporte de 15 minutos no bloquea al chat.
  El compose ya monta `agentes-codex-chat` en `/app/codex-chat` del servicio `agent`; el contenedor es `renaser-agent-1`.
- **Esfuerzo `low`** por defecto (`AGENTES_CHAT_ESFUERZO`; el `xhigh` del analista tarda minutos) y modelo `AGENTES_CHAT_MODELO`
  (vacío = `AGENTES_MODELO`). La medición decide el valor: ver abajo.
- **Tope de 18 s** (`AGENTE_CHAT_TIMEOUT_S`): responde el servicio (`timeout`) antes de que el bot corte a los 20 s.
- **Cola de admisión**: una ejecución por sesión; cola máxima `AGENTE_CHAT_COLA_MAX=3`, FIFO. Si la espera estimada no cabe en el
  tope, responde `saturado` en menos de 100 ms y el bot cae a sus botones y al pase a humano.
- **Clave de API: apagada por defecto** (`AGENTE_CHAT_RESPALDO_CLAVE=false`). Aunque haya una `DEEPSEEK_API_KEY` en el `.env`, el
  chat **no** la usa: sin sesión, sesión vencida, límite del plan o exceso (`saturado`) el servicio responde `disponible=false` con
  su motivo y el bot cae a sus botones y al pase a humano. Con `AGENTE_CHAT_RESPALDO_CLAVE=true` (solo si Ricardo lo activa) y una
  clave configurada, reintenta **una vez** con la clave **con el tiempo que queda**, y el exceso va a ella con
  `AGENTE_CHAT_RESPALDO_SATURACION=clave` (por defecto `botones`). A Codex nunca le llega una clave ni `AGENTE_TOKEN`.
- `/health` dice `agente_chat: {modo, listo, sesion_chatgpt, respaldo_clave, esfuerzo, cola, en_curso, s_promedio_ms, pausado_por_limite,
  pausa_limite_segundos}` (sin secretos ni textos). Ninguna ruta del chat escribe el texto de los mensajes en los logs.

Variables: `AGENTE_TOKEN` (secreto compartido con el bot; vacío = la ruta responde 401 siempre), `AGENTES_CHAT_CODEX_HOME`,
`AGENTES_CHAT_MODELO`, `AGENTES_CHAT_ESFUERZO`, `AGENTE_CHAT_TIMEOUT_S` (18), `AGENTE_CHAT_MARGEN_S` (1,5), `AGENTE_CHAT_COLA_MAX` (3),
`AGENTE_CHAT_S_INICIAL_S` (8), `AGENTE_CHAT_PAUSA_LIMITE_MIN` (30), `AGENTE_CHAT_RESPALDO_SATURACION` (`botones|clave`), `AGENTE_CHAT_RESPALDO_CLAVE` (`false`).
`AGENTES_FALSO_ESCALA` es solo de pruebas (`AGENTES_AUTH=falso`).

### Si llega al límite del plan

El servicio marca la sesión **agotada** `AGENTE_CHAT_PAUSA_LIMITE_MIN` minutos: las peticiones siguientes responden `limite_plan` al
instante (el bot cae a sus botones sin gastar tiempo; con clave configurada, atiende con ella) y `/health` lo informa. Pasada la pausa
entra **una** petición de prueba; si el plan volvió, se reanuda. Qué hacer: esperar la ventana de renovación, bajar el esfuerzo
(`minimal`), o decidir (Ricardo) una segunda sesión o activar la clave de API para los excedentes (`AGENTE_CHAT_RESPALDO_CLAVE=true`). No se activa nada de eso solo.

### Medir la latencia antes de encender un número

```
cd agent-service
uv run python tools/medir_latencia_chat.py            # con el falso: esperas simuladas de 3, 8 y 25 s, sin cuota
```

Informa p50/p95/máximo, % `saturado` y % `timeout` con C = 1, 2, 3, 5 y 10, y sale distinto de cero si el p95 con C = 3 pasa de 20 s. Con la
cuenta **real** (`--real --confirmo-costo`) gasta cupo: solo con permiso de Ricardo; su salida (solo números) se pega en el PR y no se
commitea. Criterio de encendido: p95 con C = 3 menor de 20 s; si no, Ricardo decide entre más sesiones, esfuerzo `minimal` o clave de API.
`codex exec --help` (0.164) trae `--output-schema <FILE>`: hoy el JSON se pide en el prompt y se valida; usarlo no cambia el contrato.
