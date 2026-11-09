# Landings con su «Ruta URL» en un subdominio propio

Lo mismo que el dominio conectado de Systeme.io: cada landing se abre en `https://<subdominio>/<ruta>`, por ejemplo
`https://eventos.escuelarenaser.com/sistema-de-alto-rendimiento`. Vale para las del generador y también para las
hechas afuera, pegadas con «Pegar código» o subidas con «Subir landing hecha afuera» (por ejemplo, el código copiado de
Systeme.io).

- La ruta se pone en la consola: la landing → **Paso 4 · Compartir** → «Ruta URL». Sin tildes ni espacios: el CRM la
  normaliza (`Sistema de Alto Rendimiento` → `sistema-de-alto-rendimiento`) y no deja repetirla.
- Se abre la **versión aprobada**. Al aprobar otra, la misma dirección pasa a mostrarla en un minuto como mucho.
- El link de siempre, `https://<dominio del CRM>/l/<código>/`, sigue funcionando. Los registros, el WhatsApp y el
  recorrido de la landing cuentan igual por cualquiera de los dos.
- La ruta se puede guardar antes de tener el subdominio: queda lista y la consola avisa que todavía no está conectado.

## Landings pegadas o subidas como un solo archivo

En la ruta (y en `/l/<código>/`) se abre su **página final**: la misma que se copia para Systeme.io, como documento
completo, con el formulario de registro del CRM (que también copia a la hoja de Google del diseño) y `medicion.js`.
Solo existe esa página: cualquier otra dirección debajo de la ruta da «Esta página no existe». Las imágenes, estilos y
guiones a los que apunte el código se siguen cargando desde donde estén (normalmente, los servidores de Systeme.io).

- El CRM guarda la página ya armada un minuto como mucho: aprobar otra versión se ve en la siguiente visita, y un
  cambio en las fechas, el mapeo o el enlace de pago de la campaña, en un minuto. El Pixel y las etapas de la medición
  no van en la página (los lee `medicion.js` en cada visita), así que se aplican igual que en Systeme.io.
- Una versión no aprobada se puede abrir por su número (`/l/<código>/v<n>/`) para revisarla: sale como vista previa,
  sin registrar ni medir y con `noindex`.
- **Ojo:** lo que depende de Systeme.io puede no funcionar fuera de Systeme.io: su carrito o pago integrado, sus
  ventanas emergentes, sus formularios propios, los contadores o temporizadores que usan su dominio, y cualquier
  guion que solo responda en `escuelarenaser.com` o en `systeme.io`. Antes de poner el link en un anuncio, ábrelo,
  recórrelo en el móvil y haz un registro de prueba.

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

En la consola, abre una landing aprobada (del generador o pegada), ponle su «Ruta URL», guarda y abre el link que muestra. En
«Lista para publicar», «Copiar enlace del anuncio» ya copia ese link.

## Varios dominios

Además del principal se pueden conectar otros dominios. Cada landing elige el suyo en «Ruta URL» (el prefijo pasa a
ser un selector) y solo se abre en ese: la misma ruta puede repetirse en dominios distintos (V55). Las rutas guardadas
antes de esto siguen en el principal.

1. DNS de cada dominio: un registro A a la IP elástica. Usa el dominio directo solo si su raíz no sirve nada (ni web,
   ni correo, ni registros SRV que apunten a ella); si no, un subdominio. El 09/11/2026 se crearon
   `eventos.renaser.pe`, `eventos.paraisorenaser.com` y `eventos.versointernational.org`: la raíz de `renaser.pe` es
   el dominio principal de su cPanel (calendarios, subdominios), así que no se tocó.
   Los dominios de AQPHost (`renaser.pe`, `paraisorenaser.com`, `versointernational.org`) tienen el DNS en los
   servidores de nombres `h*-ns*.hostinga1.com` de AQPHost: el registro va en su cPanel → Zone Editor (o en «Administrar
   DNS» del área de clientes), no en GoDaddy. Comprobar con `dig +short <dominio>`.
2. `.env`, solo con los que ya resuelven a la IP (Caddy pide un certificado por cada uno):

   ```
   LANDINGS_OTROS_DOMINIOS=eventos.renaser.pe, eventos.paraisorenaser.com, eventos.versointernational.org
   LANDINGS_RAICES=eventos.renaser.pe=https://www.renaser.pe, eventos.paraisorenaser.com=https://paraisorenaser.com, eventos.versointernational.org=https://versointernational.org
   ```

3. `docker compose up -d app caddy` y comprobar como en el paso 4 con cada dominio.

## Volver atrás

Vacía `LANDINGS_DOMINIO` y corre `docker compose up -d app caddy`. Las rutas quedan guardadas para cuando vuelva, y
las landings siguen en `/l/<código>/`.

## Cuando se deje Systeme.io

Para usar `www.escuelarenaser.com` en vez de `eventos`: en GoDaddy, cambia el registro `www` (hoy un CNAME a
CloudFront, que es Systeme.io) por un A a la IP elástica, pon `LANDINGS_DOMINIO=www.escuelarenaser.com` y repite el
paso 3. Las rutas no cambian; los anuncios que ya tengan el link de `eventos` hay que actualizarlos, o dejar también
`eventos` apuntando aquí.
