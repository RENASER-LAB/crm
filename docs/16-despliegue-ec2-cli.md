# Despliegue del CRM en EC2, por CLI

> Decisión tomada: **una sola instancia EC2 con Caddy delante**, no App Runner ni
> RDS. El motivo es el crédito: la cuenta ya consume ~75 USD/mes y quedan ~119 de
> saldo. App Runner con RDS privada obliga a NAT Gateway —la aplicación sale a
> Internet para mandar correo— y eso se lleva el crédito en tres semanas.
>
> Se le pasa entero a la sesión de Claude que tenga el CLI de AWS ya configurado.
> Sustituye a `15-prompt-despliegue-aws.md` para la parte operativa; los avisos
> de aquel siguen valiendo y están repetidos abajo.

---

Vas a poner en línea el CRM de eventos de RENASER en una instancia EC2. Las
credenciales de AWS ya están configuradas en la máquina desde la que trabajas.

## Antes de tocar nada

Tres datos que **no puedes inventar**. Si no los tienes, párate y pídelos:

1. **El dominio** que va a apuntar a la instancia, por ejemplo `crm.renaser.pe`.
   Sin HTTPS no hay nada: el escáner no abre la cámara, y la landing —que vive en
   Systeme.io por HTTPS— no puede llamar a una API por HTTP, el navegador lo
   bloquea como contenido mixto.

   **Si no hay dominio propio, no te pares por eso.** `sslip.io` resuelve
   cualquier `<lo-que-sea>.<ip-con-guiones>.sslip.io` a esa IP, sin registrar
   nada y sin esperar propagación, y Caddy saca certificado igual. Con la IP
   `203.0.113.45` el dominio sería `crm.203-0-113-45.sslip.io`. Feo en el enlace
   del correo, pero funciona hoy; cambiar a un dominio de verdad después es
   editar `DOMINIO` en el `.env` y `docker compose up -d`.

   Si Let's Encrypt rechaza el certificado por límite de peticiones —`sslip.io`
   lo usa mucha gente—, prueba con `nip.io`, que hace lo mismo. Dilo si ninguno
   funciona: entonces sí hace falta un dominio.
2. **La hora de inicio y fin de cada día del evento** y la **dirección del local**.
   El `fin` de cada día fija cuándo caduca el QR de ese día. Las notas de
   `vault/eventos/renaser-*.md` llevan valores provisionales y lo dicen por
   escrito.
3. **Dónde se va a alojar la landing** (el origen de Systeme.io), para el CORS.

Comprueba también que puedes operar:

```bash
aws sts get-caller-identity
aws ec2 describe-vpcs --max-items 1 >/dev/null && echo "EC2 ok"
```

## Arquitectura

Una instancia con tres contenedores: Postgres, la aplicación y Caddy. Los
archivos están en `deploy/` del repositorio: `compose.yaml`, `Caddyfile`,
`env.ejemplo` y `respaldo.sh`.

Spring sirve la API, la consola, el escáner, la página de la entrada y las dos
landings desde el mismo origen; el front va dentro de la imagen.

**La instancia tiene que ser x86 (`t3.small`), no `t4g`.** La imagen ya está
construida en la máquina del equipo y es `amd64`; en Graviton no arranca, y
compilar Angular más Maven en 2 GB de RAM va muy justo.

## 1. Red y máquina

```bash
VPC=$(aws ec2 describe-vpcs --filters Name=isDefault,Values=true --query 'Vpcs[0].VpcId' --output text)

SG=$(aws ec2 create-security-group --group-name renaser-crm \
  --description "CRM RENASER" --vpc-id "$VPC" --query GroupId --output text)

# El 80 NO es opcional: por ahí valida Let's Encrypt. El 22 solo desde tu IP.
MI_IP=$(curl -s https://checkip.amazonaws.com)
aws ec2 authorize-security-group-ingress --group-id "$SG" --protocol tcp --port 22  --cidr "$MI_IP/32"
aws ec2 authorize-security-group-ingress --group-id "$SG" --protocol tcp --port 80  --cidr 0.0.0.0/0
aws ec2 authorize-security-group-ingress --group-id "$SG" --protocol tcp --port 443 --cidr 0.0.0.0/0

aws ec2 create-key-pair --key-name renaser-crm --query KeyMaterial --output text > ~/.ssh/renaser-crm.pem
chmod 400 ~/.ssh/renaser-crm.pem

# Amazon Linux 2023, x86_64
AMI=$(aws ssm get-parameters \
  --names /aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64 \
  --query 'Parameters[0].Value' --output text)

# 30 GB: el disco por defecto son 8 y no caben imagen, base y respaldos.
ID=$(aws ec2 run-instances --image-id "$AMI" --instance-type t3.small \
  --key-name renaser-crm --security-group-ids "$SG" \
  --block-device-mappings '[{"DeviceName":"/dev/xvda","Ebs":{"VolumeSize":30,"VolumeType":"gp3"}}]' \
  --tag-specifications 'ResourceType=instance,Tags=[{Key=Name,Value=renaser-crm}]' \
  --query 'Instances[0].InstanceId' --output text)

aws ec2 wait instance-running --instance-ids "$ID"

# IP elástica: si no, la IP cambia al reiniciar y el DNS deja de apuntar.
ALLOC=$(aws ec2 allocate-address --domain vpc --query AllocationId --output text)
aws ec2 associate-address --instance-id "$ID" --allocation-id "$ALLOC"
IP=$(aws ec2 describe-addresses --allocation-ids "$ALLOC" --query 'Addresses[0].PublicIp' --output text)
echo "IP: $IP"
```

## 2. El DNS, ya

Apunta el registro **A** del dominio a esa IP **antes de seguir**. Propaga
mientras haces el resto, y Caddy no puede sacar el certificado hasta que resuelva.

```bash
dig +short crm.tudominio.pe    # tiene que devolver la IP de arriba
```

## 3. Docker en la instancia

```bash
ssh -i ~/.ssh/renaser-crm.pem ec2-user@"$IP" \
  'sudo dnf install -y docker && sudo systemctl enable --now docker && sudo usermod -aG docker ec2-user'
```

## 4. Llevar la imagen, sin ECR

La imagen ya está construida en la máquina del equipo (`renaser-crm:local`, unos
600 MB). No hace falta repositorio de ECR ni usuario de IAM nuevo:

```bash
docker save renaser-crm:local | gzip | \
  ssh -i ~/.ssh/renaser-crm.pem ec2-user@"$IP" 'gunzip | docker load'
```

Si no estuviera construida: `docker build -t renaser-crm:local .` en la raíz del
repositorio, en una máquina x86.

## 5. Configuración y arranque

```bash
scp -i ~/.ssh/renaser-crm.pem -r deploy ec2-user@"$IP":~/renaser
ssh -i ~/.ssh/renaser-crm.pem ec2-user@"$IP"
cd ~/renaser && cp env.ejemplo .env && chmod 600 .env
# rellenar .env  →  ver "Variables" abajo
docker compose up -d
docker compose logs -f app
```

## Variables

Las que sin ellas no arranca:

| Variable | |
|---|---|
| `DOMINIO` | el del certificado y el de los enlaces del correo |
| `DB_USER`, `DB_PASSWORD` | uno largo y nuevo, no reutilizado |
| `TICKET_PRIVATE_KEY`, `TICKET_PUBLIC_KEY` | Ed25519, base64. Salen de `.keys/produccion-ed25519.json` en la máquina donde se generaron; **no están en el repositorio** |

Correo: `CORREO_REMITENTE`, `MAIL_USERNAME` y `MAIL_PASSWORD`. En Gmail el
remitente tiene que ser **la misma cuenta que autentica** y la contraseña es una
**de aplicación**, no la normal.

`CORS_ORIGENES`: el origen de la landing, exacto y **sin barra final**.

## Cinco trampas, cada una con su comprobación

Las cinco se descubrieron probando, no razonando.

**1. La zona horaria decide cuándo caducan los QR.** Las horas se guardan como
`LocalTime` y Hibernate convierte a UTC al escribir. Una JVM en UTC lee las 18:00
como las 23:00, y como el `exp` del ticket es el fin del día, un escaneo a las
18:30 devuelve `VENCIDO`. El `Dockerfile` fija `TZ=America/Lima` y el compose
`ZONA_HORARIA`: **van juntos siempre**.

```bash
curl -s https://$DOMINIO/api/eventos | python3 -m json.tool | grep -E "fecha|inicio|fin"
```

Tiene que coincidir con `vault/eventos/*.md`. Si no, no se abre el registro.

**2. La sonda de salud no puede ser `/actuator/health`.** El health global
incluye el indicador del correo y devuelve `DOWN` sin SMTP, con la aplicación
sana. El compose ya usa `/actuator/health/liveness` y pone
`MANAGEMENT_HEALTH_MAIL_ENABLED=false`.

**3. Las claves del ticket se fijan UNA vez.** Cambiarlas invalida todos los QR
repartidos, sin aviso: el escáner los da por firmados por otro.

**4. No existe `POST /api/eventos`.** Los eventos salen de las notas del vault:

```bash
node tools/sembrar-eventos.mjs | docker compose exec -T db psql -U renaser -d renaser
```

Es idempotente y **convierte las horas a UTC antes de escribir**. Un `INSERT` a
mano se salta la conversión de Hibernate: escribir 18:00 en crudo hace que la
aplicación lo lea como las 13:00. Ya pasó una vez.

**5. Sin CORS el registro falla en silencio.** El formulario parece funcionar,
nadie queda inscrito y no salta ningún error.

```bash
curl -si -X OPTIONS https://$DOMINIO/api/intake \
  -H "Origin: https://tu-pagina.systeme.io" \
  -H "Access-Control-Request-Method: POST" | grep -i access-control-allow-origin
```

Si no devuelve el origen, **no se lanza la campaña**.

## 6. Respaldos: aquí no hay RDS

Postgres corre en la instancia, así que **no hay copias automáticas**. El volumen
sobrevive a reiniciar la instancia, no a terminarla.

```bash
# en la instancia
sudo dnf install -y awscli
CUBO_RESPALDO=s3://tu-cubo/renaser ./respaldo.sh     # probar una vez a mano
(crontab -l 2>/dev/null; echo "0 * * * * cd ~/renaser && CUBO_RESPALDO=s3://tu-cubo/renaser ./respaldo.sh >> /var/log/respaldo.log 2>&1") | crontab -
```

Sin esto, perder la instancia es perder la lista de inscritos. La puerta seguiría
funcionando —el escáner valida sin red y encola— pero no sabrías a quién esperabas.

## 7. Cerrar el círculo

Desde la máquina del equipo, con el repositorio:

```bash
node tools/apuntar-a-produccion.mjs https://$DOMINIO https://tu-pagina.systeme.io
```

Comprueba las horas contra el vault, que `/entrada` no dé 404, el preflight de
CORS, escribe `apiBase` y `baseEntrada` y reconstruye las dos landings. Termina
diciendo si se puede lanzar la campaña, y sale distinto de cero si algo falla.

## 8. Campañas: el HTML en S3 y el CORS del HTML final

Las campañas (`specs/Draft/001-campanas-landing-html`) guardan el HTML de cada landing
fuera de la base. En la EC2 va a **S3, con el rol de la instancia**: sin claves de
AWS en el `.env`. Con `disco` (el valor por defecto) el HTML queda dentro del
contenedor y **se pierde al recrearlo**: solo vale en local.

> **Estado al 30/09/2026: bucket y permiso ya creados** en la cuenta `302277511407` (perfil
> `prod`). El bucket es `s3-crm-renaser` (`s3-crm` ya lo tenía otra cuenta de AWS), en
> `us-east-1`, con el acceso público bloqueado, SSE-S3 y ownership forzado. El rol
> `renaser-crm-instancia` tiene la política en línea `s3-landings-de-campanas`, que solo permite
> `s3:GetObject` y `s3:PutObject` sobre `s3-crm-renaser/campanas/*` (comprobado con
> `aws iam simulate-principal-policy`). Al desplegar solo falta poner en el `.env` de la instancia
> `RENASER_CAMPANAS_ALMACEN=s3` y `RENASER_CAMPANAS_S3_BUCKET=s3-crm-renaser`. Sin ellas, el CRM
> arranca con `disco` y no se rompe nada: solo perdería el HTML al recrear el contenedor.

**Bucket** (una vez, desde la máquina del equipo; ya hecho, se deja como referencia):

```bash
BUCKET=s3-crm-renaser               # nombre único en AWS
REGION=us-east-1
aws s3api create-bucket --bucket "$BUCKET" --region "$REGION"
# Nada público: el CRM entrega el HTML final como descarga, S3 nunca lo sirve.
aws s3api put-public-access-block --bucket "$BUCKET" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
# Cifrado en reposo con claves de S3 (SSE-S3). El CRM además lo pide en cada subida.
aws s3api put-bucket-encryption --bucket "$BUCKET" --server-side-encryption-configuration \
  '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"}}]}'
```

**Permiso del rol de la instancia** (el mismo rol que ya usa ECR y SSM). Lo mínimo:
leer y escribir bajo `campanas/`. Sin `DeleteObject` ni `ListBucket`: una versión
nunca se reescribe ni se borra (la única excepción son los videos de testimonio, que se explican abajo).

```bash
ROL=renaser-crm-ec2                 # el rol del perfil de instancia
aws iam put-role-policy --role-name "$ROL" --policy-name renaser-landings \
  --policy-document '{
    "Version": "2012-10-17",
    "Statement": [{
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject"],
      "Resource": "arn:aws:s3:::'"$BUCKET"'/campanas/*"
    }]
  }'
```

**Testimonios (spec 044, G7 y G8): el rol necesita también `s3:DeleteObject`.** Los videos de testimonio se guardan privados en
`marcas/<marca>/testimonios/…` y, cuando la persona retira su permiso, el CRM los **borra a los 7 días**. Sin ese permiso el borrado falla (el
CRM lo deja en el registro como error `testimonios.borrado_fallo`) y el video de quien retiró su permiso **sigue guardado**. En producción
agrega al rol de la instancia, además de lo de arriba:

```bash
aws iam put-role-policy --role-name "$ROL" --policy-name renaser-testimonios \
  --policy-document '{
    "Version": "2012-10-17",
    "Statement": [{
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::'"$BUCKET"'/marcas/*/testimonios/*"
    }]
  }'
```

**Archivos del chat (spec 053): conviene dar también `s3:DeleteObject` sobre `campanas/chat/*`.** Lo que el equipo manda desde Conversaciones se
guarda en `campanas/chat/<chat>/<archivo>`, que la política de arriba ya deja leer y escribir: no hace falta nada para que funcione. El CRM borra lo
que se subió y no se mandó a las 24 horas, y lo mandado cuando el bot ya no conserva ese chat. Sin permiso de borrar, deja el objeto vacío (0 bytes):
el contenido desaparece igual (si el cubo no guarda versiones), pero quedan objetos vacíos. Para que se borren del todo:

```bash
aws iam put-role-policy --role-name "$ROL" --policy-name renaser-archivos-del-chat \
  --policy-document '{
    "Version": "2012-10-17",
    "Statement": [{
      "Effect": "Allow",
      "Action": ["s3:DeleteObject"],
      "Resource": "arn:aws:s3:::'"$BUCKET"'/campanas/chat/*"
    }]
  }'
```

**Variables** en el `.env` de la instancia:

| Variable | |
|---|---|
| `RENASER_CAMPANAS_ALMACEN` | `s3` en la EC2. Con `s3` y sin bucket, la aplicación **no arranca** (a propósito) |
| `RENASER_CAMPANAS_S3_BUCKET` | el bucket de arriba |
| `RENASER_CAMPANAS_S3_REGION` | la región del bucket (`us-east-1` si se omite) |
| `RENASER_CAMPANAS_API_BASE` | el origen del CRM que se escribe en cada HTML final: `https://$DOMINIO`. El formulario registra en `<api-base>/api/intake`. Si se omite, vale `https://$DOMINIO` |
| `RENASER_CAMPANAS_BOT` | `false` hasta probar la ruta del bot por campaña con dos números del equipo |
| `RENASER_META_ANUNCIOS_TOKEN` | el token del usuario del sistema «Renaser Lab Backend» (`ads_read`) para comparar las landings con Meta (spec 025; ver `docs/14-despliegue.md` §2.bis y §3). Vacío: todo funciona salvo lo que registró Meta. `compose.yaml` lo pasa al contenedor `app` junto con `RENASER_META_ANUNCIOS_CUENTAS` y `RENASER_META_ANUNCIOS_CRON` |

Comprobación, después de `docker compose up -d`: en la consola, subir un HTML a una
variante. Si responde **502**, el rol no llega al bucket (`docker compose logs app |
grep -i s3`); si responde 201, el objeto está en `s3://$BUCKET/campanas/…`.

**CORS del HTML final.** El HTML que se descarga al aprobar una variante vivirá en
**otro dominio** (el de marketing, el alojamiento que sea). Antes de enlazarlo en
Meta, ese origen tiene que estar en `CORS_ORIGENES` (exacto, sin barra final, separado
por comas si hay varios) y la aplicación reiniciada:

```bash
# en la instancia: añadir el origen y reiniciar solo la app
sed -i 's|^CORS_ORIGENES=.*|CORS_ORIGENES=https://tu-pagina.systeme.io,https://landing.renaser.pe|' .env
docker compose up -d app
# y comprobarlo con el preflight de la trampa 5, con ese origen
```

Sin esto el formulario del HTML final parece funcionar y **nadie queda registrado**.

## Orden, y el punto de no retorno

1. Dominio resolviendo a la IP.
2. Instancia arriba, contenedores corriendo, certificado obtenido.
3. Comprobar zona horaria y CORS.
4. Sembrar los eventos.
5. Prueba completa: registro real desde la landing → correo con el QR → escaneo
   **con un móvil de verdad** → `VALIDO` con el nombre → segundo escaneo
   `YA_ESCANEADO`.
6. Borrar los registros de prueba y activar el cron de respaldo.
7. **Recién ahora** se reconstruyen y publican las landings.

Del 7 en adelante no se reinicia la base ni se cambian las claves: deja sin
entrada a quien ya se inscribió.

## Reglas

- **No inventes valores.** Dominio, horarios, dirección, cuenta de correo: si no
  los tienes, pídelos. Un horario inventado hace caducar los QR a deshora.
- **No publiques secretos** en el chat ni en el repositorio: ni la contraseña del
  SMTP, ni la clave privada del ticket, ni credenciales de AWS. El `.env` de la
  instancia va con permisos 600.
- **La base no se asoma a Internet.** El compose no le pone `ports` a propósito.
  No se lo añadas «para probar más rápido».
- **No borres ni reinicies la base** sin confirmación explícita, y nunca después
  del paso 7.
- Verifica con el comando que lleva cada punto al lado. «Debería funcionar» no
  cuenta: las cinco trampas de arriba pasaron todas la revisión teórica.

## Lo que no funciona, y no es tu tarea arreglarlo

- **WhatsApp no manda nada** con el canal en `fake`. El QR llega igual: se ve al
  inscribirse y viaja por correo.
- **Nadie pasa de `REGISTRADO` a `CONFIRMADO`**: eso depende de pulsar *Confirmo*
  en WhatsApp. Quien pasa por la puerta queda `ASISTIO`, y esa es la lista que
  separa a quien vino de quien no.
- **La consola no tiene autenticación** y muestra los teléfonos completos.
  Decisión consciente del equipo para operar en la puerta; es deuda pendiente. Si
  puedes ponerle una contraseña básica delante sin retrasar el despliegue, hazlo.
- **La puerta acepta una entrada de otro día**: el ticket caduca al acabar su día
  pero no tiene tope por abajo.
