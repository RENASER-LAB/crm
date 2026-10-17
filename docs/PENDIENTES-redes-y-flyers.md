# Traspaso: flyers y redes sociales (Andy, 13/10/2026)

Andy (CRM y flyers) deja el proyecto el 13/10/2026. Esto es lo que quedó en producción, lo que falta y
cómo seguir. El detalle de cada parte está en su spec: `specs/Draft/005-editor-flyer`,
`specs/Draft/008-fichas-publicacion` y `specs/Draft/007-redes-tiktok` (spec, plan, research, tasks y quickstart).

## 1. En producción y funcionando (https://crm.23-21-173-90.sslip.io)

| Parte | PR | Migración | Estado |
|---|---|---|---|
| Editor del flyer tipo Canva (005) | #5 | V24, V25 | Funciona |
| Fichas por publicación de Instagram y Facebook, y Resumen de páginas (008) | #6 | V26 | Funciona con la clave nueva de Meta |
| Chatbot nuevo (new-chatbot, de Kuchao) | #7 | V27–V32 | Desplegado por su equipo |
| TikTok en Redes sociales (007) | #9 | V33 | Desplegado **apagado** |

Respaldos de la base en la instancia (`/home/ec2-user/renaser/respaldos/`), por orden:
- `antes-de-v24-v26-…`
- `antes-de-v26-redes-…`
- `antes-de-v33-tiktok-…`

## 2. Pendiente: encender TikTok (spec 007)

**Bloqueo**: hace falta quien administre la cuenta **@centrorenaser_oficial**. Solo el dueño de la cuenta
puede dar el permiso; Andy no tiene acceso a ella.

La app de TikTok ya existe: «Renaser CRM», con el Sandbox «Renaser CRM Sandbox».
- Producto: Login Kit, con los permisos `user.info.basic`, `user.info.profile`, `user.info.stats` y `video.list`.
- Redirect URI: `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback`.
- Términos y privacidad: `/terminos` y `/privacidad` del CRM.
- **Está en la cuenta de desarrollador de TikTok de Andy.** Antes de que se vaya, hay que añadir a alguien
  del equipo a esa cuenta o a una organización, o crear la app de nuevo con otra cuenta (ver el punto 4).

Pasos, en orden:
1. **La persona que administra @centrorenaser_oficial** entra en developers.tiktok.com → la app →
   Sandbox → **Target Users → Add account**, inicia sesión con la cuenta y acepta los términos de
   desarrollador. Mejor con el código QR de la app del celular: por contraseña, TikTok bloquea tras
   varios intentos.
2. **Prueba real** (`specs/Draft/007-redes-tiktok/quickstart.md`, §1, tareas T003–T009):
   - autorizar;
   - canjear el código;
   - leer el perfil y los vídeos;
   - apuntar los resultados en la tabla «Resultados de las llamadas reales» de `research.md`.

   Lo más importante es comprobar **si el Sandbox devuelve los datos reales** de la cuenta (unos 67 500
   seguidores). Si no los devuelve, hay que pedir la revisión de TikTok (research R11), con riesgo de que
   la rechacen.
3. **T017**: el traductor real de las respuestas de TikTok (`TiktokApi`), hecho con lo visto en la prueba.
   Hasta entonces, con `modo=tiktok` todo responde «no disponible todavía».
4. **T057**: las variables en el `.env` de la instancia.
   - `RENASER_REDES_TIKTOK_MODO=tiktok`.
   - `RENASER_REDES_TIKTOK_CLIENT_KEY` y `RENASER_REDES_TIKTOK_CLIENT_SECRET`, sacadas del portal de TikTok.
   - `RENASER_REDES_TIKTOK_REDIRECT_URI`, con la URI de arriba.
   - `RENASER_REDES_TIKTOK_CLAVE_CIFRADO`, generada en la instancia con `openssl rand -base64 32` sin
     imprimirla.

   Se ponen con `read -rs`, **nunca en el chat ni en el repositorio**. Después:
   `docker compose up -d --force-recreate app` (sin `--force-recreate` el contenedor no lee el `.env` nuevo).
5. En el CRM de producción: Redes sociales → TikTok → **Conectar TikTok**. Si la persona con la cuenta
   está en otro sitio, se le manda el enlace de autorización que genera el CRM. Caduca a los 10 minutos,
   así que conviene coordinarlo por llamada.
6. Lo que queda de la spec:
   - T047: pruebas de que no se filtran secretos;
   - T048: e2e `11-redes-tiktok`;
   - T049: documentación;
   - T052: revisión visual;
   - T058: validación real.

   Las páginas legales ya tienen un apartado de TikTok que **conviene que revise el dueño**.

## 3. Pendiente: flyers (spec 005)

- **T042**: prueba con 3 personas del equipo. Que generen un flyer, lo editen y lo descarguen sin ayuda,
  y apuntar dónde se atascan.
- Abierto de la 003: el resto del chat del flyer (SC-012, ver su tasks.md).

## 4. Credenciales y accesos que dependen de Andy

| Qué | Dónde está | Qué hacer |
|---|---|---|
| Clave del usuario del sistema de Meta («Renaser Lab Backend», app «Renaser Command Center») | `.env` de la instancia (`RENASER_REDES_META_TOKEN`) | No vence. Se genera en Business Manager → Usuarios del sistema. Lleva también permisos para publicar y `ads_read`, que el CRM no usa (solo lee) |
| App de TikTok y sus claves | Cuenta de desarrollador de TikTok de Andy | Pasarla a una cuenta del equipo o crearla de nuevo |
| AWS (perfil `andy`) | Portátil de Andy | Cada persona usa su propio acceso. Los despliegues van por GitHub Actions con OIDC, sin claves guardadas |
| Clave de OpenAI de los fondos con IA de los flyers | `.env` de la instancia | Ya está puesta; se cambia allí si hace falta |

## 5. Incidente del 13/10: el panel de administración se apagó tras desplegar el chatbot

- **Qué pasó.** `deploy/encender-chatbot.sh` copia el `compose.yaml` del repositorio a la instancia.
  - El `compose.yaml` antiguo de la instancia tenía `RENASER_GESTION_EVENTOS: "true"` escrito a mano,
    lo que hace `activar-gestion-eventos.remoto.sh`.
  - El del repositorio trae `${RENASER_GESTION_EVENTOS:-false}`.
  - Desde las 17:48 (hora del servidor), todas las rutas `/api/admin/*` daban 404.
- **Arreglo.** Se añadió `RENASER_GESTION_EVENTOS=true` al `.env` de la instancia (con respaldo
  `.env.antes-gestion-…`) y se hizo `docker compose up -d --force-recreate app`.
- **Regla para el equipo.** Todo ajuste de producción va en el `.env` de la instancia, nunca escrito a
  mano en su `compose.yaml`: cualquier script que copie el compose del repositorio lo borra.
  Conviene que `activar-gestion-eventos.remoto.sh` escriba en el `.env` en lugar del compose.

## 6. Mejoras pequeñas apuntadas

- `LectorInstagramMeta` todavía pide `profile_views` y `website_clicks`, retiradas por Meta.
  `MetricasRetiradasTest` las deja como excepción escrita.
- «Clics en el enlace» de Facebook sale «No disponible» hasta ver una publicación con enlace (008, V3).
  El CRM registra los tipos de clic nuevos que vea.
- Dos pruebas de la consola fallan a veces: Oportunidades («dar por perdida…») y panel-flyer («con
  foto y fondo…»).
- La barra superior de la consola se desborda por debajo de 1024 px.
