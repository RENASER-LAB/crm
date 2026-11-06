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
ANTHROPIC_API_KEY=…                # el agente diseñador (Opus); sin saldo, el panel avisa «Sin saldo en Anthropic»
OPENAI_API_KEY=…                   # opcional: fotos con IA
LANDINGS_PRESUPUESTO_USD=2.5       # tope por diseño
```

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

## 6. Traer los eventos que ya se hicieron en la máquina del equipo (opcional)

Los volúmenes empiezan con lo que trae la imagen. Para traer eventos ya diseñados o las fotos de la marca:

```
docker compose cp ./sitio/src/eventos/<evento> landings:/app/sitio/src/eventos/
docker compose cp ./trabajo/<evento> landings:/app/trabajo/
docker compose cp ./marca/fotos landings:/app/marca/
```

## 7. Un subdominio propio, como en Systeme.io (opcional)

Para que cada landing se abra en `https://eventos.escuelarenaser.com/<ruta>` con su «Ruta URL»:
`deploy/landings-subdominio.md`. No depende del generador: lo sirve el CRM.

## Volver atrás

Quita `landings` de `COMPOSE_PROFILES` y corre `docker compose up -d`: el CRM sigue igual. Las landings ya publicadas
siguen en `/l/`, porque las sirve el CRM y no el generador.
