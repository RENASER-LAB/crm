# Landings con su «Ruta URL» en un subdominio propio

Lo mismo que el dominio conectado de Systeme.io: cada landing del generador se abre en
`https://<subdominio>/<ruta>`, por ejemplo `https://eventos.escuelarenaser.com/sistema-de-alto-rendimiento`.

- La ruta se pone en la consola: la landing → **Paso 4 · Compartir** → «Ruta URL». Sin tildes ni espacios: el CRM la
  normaliza (`Sistema de Alto Rendimiento` → `sistema-de-alto-rendimiento`) y no deja repetirla.
- Se abre la **versión aprobada**. Al aprobar otra, la misma dirección pasa a mostrarla en un minuto como mucho.
- El link de siempre, `https://<dominio del CRM>/l/<código>/`, sigue funcionando. Los registros, el WhatsApp y el
  recorrido de la landing cuentan igual por cualquiera de los dos.
- La ruta se puede guardar antes de tener el subdominio: queda lista y la consola avisa que todavía no está conectado.

## Cómo funciona

```
navegador ── https://eventos.escuelarenaser.com/<ruta>/… ──▶ Caddy (la misma EC2 del CRM)
                                                               │  /l/*      → app:8080 tal cual
                                                               │  lo demás  → app:8080 como /l/ruta/<ruta>/…
                                                               ▼
                                                       CRM (LandingPublicaController)
```

Por ese subdominio solo se llega a las landings aprobadas: la consola y la API del CRM no existen ahí. El
formulario registra en `https://<dominio del CRM>/api/intake`; el CRM suma solo el origen del subdominio a CORS.

## 1. La IP de la instancia tiene que ser elástica

EC2 → Instancias → la del CRM → «Dirección IP pública». Si no es una **IP elástica**, cambia al apagar la instancia y
el subdominio deja de apuntar al CRM. Créala y asóciala antes (igual que en `deploy/landings.md`, paso 1).

## 2. El registro DNS

`www.escuelarenaser.com` sigue en Systeme.io: no se toca. Se usa un subdominio nuevo, por ejemplo `eventos`.

**Ojo: el DNS de `escuelarenaser.com` está en GoDaddy, no en cPanel.** Sus servidores de nombres son
`ns63.domaincontrol.com` y `ns64.domaincontrol.com` (consultado el 20/10/2026). Un registro creado en el Zone Editor de
cPanel no tendría efecto mientras eso siga así. Hay que entrar a la cuenta de GoDaddy donde está el dominio:

1. GoDaddy → Mis productos → `escuelarenaser.com` → **DNS** → Agregar registro.
2. Tipo **A**, nombre `eventos`, valor = la IP elástica de la EC2, TTL 600 (o el menor que ofrezca).
3. Guardar. Comprobar desde cualquier máquina (puede tardar unos minutos):

   ```
   dig +short eventos.escuelarenaser.com     # tiene que dar la IP elástica
   ```

Si algún día los servidores de nombres pasan al hosting de cPanel, el mismo registro A va en cPanel → Zone Editor.

## 3. El `.env` de la instancia

Solo cuando el `dig` ya devuelva la IP: al arrancar, Caddy pide el certificado de Let's Encrypt por el puerto 80, y
si el DNS no apunta aquí la validación falla.

```
LANDINGS_DOMINIO=eventos.escuelarenaser.com
LANDINGS_RAIZ=https://www.escuelarenaser.com     # adónde lleva https://eventos.escuelarenaser.com/ sin ruta
```

```
docker compose up -d app caddy
```

El `Caddyfile`, el `Caddyfile.chatbot` y el `crm.caddy` con el sitio nuevo los copia el despliegue automático desde
`main`. Sin `LANDINGS_DOMINIO`, ese sitio queda en una dirección que no existe y no pide certificado. Los puertos 80
y 443 ya están abiertos para el CRM.

## 4. Comprobar

```
curl -sI https://eventos.escuelarenaser.com/                 # 302 a LANDINGS_RAIZ
curl -sI https://eventos.escuelarenaser.com/no-existe/       # 404 «Esta página no existe»
curl -sI https://eventos.escuelarenaser.com/api/admin/eventos  # 404: la API no está en este dominio
```

En la consola, abre una landing aprobada del generador, ponle su «Ruta URL», guarda y abre el link que muestra. En
«Lista para publicar», «Copiar enlace del anuncio» ya copia ese link.

## Volver atrás

Vacía `LANDINGS_DOMINIO` y corre `docker compose up -d app caddy`. Las rutas quedan guardadas para cuando vuelva, y
las landings siguen en `/l/<código>/`.

## Cuando se deje Systeme.io

Para usar `www.escuelarenaser.com` en vez de `eventos`: en GoDaddy, cambia el registro `www` (hoy un CNAME a
CloudFront, que es Systeme.io) por un A a la IP elástica, pon `LANDINGS_DOMINIO=www.escuelarenaser.com` y repite el
paso 3. Las rutas no cambian; los anuncios que ya tengan el link de `eventos` hay que actualizarlos, o dejar también
`eventos` apuntando aquí.
