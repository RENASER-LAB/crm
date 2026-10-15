# Subir la instancia a t3.medium (paso del dueño)

Es el **único paso de infraestructura que no hace el despliegue automático**, porque cambia la máquina y no el
software. Todo lo demás de la fase 0 (compose, Caddy, bot, portero, alertas, respaldos) lo hace el flujo de GitHub al
fusionar a `main`.

**Por qué:** el CRM, la base, el bot, el portero y (con el perfil `landings`) el generador de landings con su Chromium
no caben cómodos en 2 GB. La `t3.medium` tiene 4 GB y los mismos 2 vCPU. El costo sube unos USD 15 al mes. Detalle de
memoria en `deploy/landings.md` §1.

**Cuándo:** fuera de un día de evento y de una campaña activa. Detener y arrancar la instancia deja todo apagado
entre 3 y 6 minutos. El escáner de la puerta sigue validando sin red y encola, pero el registro y la consola no
responden mientras tanto. Avisa al equipo.

**Tiempo:** 15 minutos. **Reversible:** sí (al final).

## 0. Antes de tocar nada: la IP elástica

Si la IP pública **no es elástica**, al detener la instancia cambia, y con ella:

- el dominio `crm.23-21-173-90.sslip.io` (es la IP escrita en el nombre) deja de apuntar a la máquina;
- las URL de webhook que ya registraste en Meta (WhatsApp, y las de Instagram/Messenger) dejan de funcionar.

Compruébalo: consola de AWS → EC2 → Instancias → tu instancia → pestaña *Detalles*. Si junto a «Dirección IPv4
pública» aparece «Dirección IP elástica», estás bien. Si no:

1. EC2 → *Direcciones IP elásticas* → **Asignar dirección IP elástica** → Asignar.
2. Márcala → *Acciones* → **Asociar dirección IP elástica** → elige tu instancia → Asociar.
3. Si la IP elástica es **distinta** de la que usaba el dominio, hay que cambiar `DOMINIO` en el `.env` de la
   instancia y todas las URL en Meta: por eso este paso va *primero* y con calma. (Una IP elástica asignada y sin
   asociar cuesta unos centavos al día; no la dejes suelta.)

Anota la IP elástica final y que `https://<tu dominio>/actuator/health/liveness` responde antes de seguir.

## 1. Respalda

Desde la consola de AWS → *Systems Manager* → *Run Command* (o por SSH), en la instancia:

```
cd /home/ec2-user/renaser && ./respaldo.sh && ./respaldo-bot.sh
```

Los dos suben a S3 (`CUBO_RESPALDO` del `.env`). Si el segundo dice «falta CUBO_RESPALDO», ponlo en el `.env` antes
de seguir. Opcional y recomendable: EC2 → Volúmenes → tu volumen → *Crear instantánea*.

## 2. Cambiar el tipo

Consola: EC2 → Instancias → tu instancia →

1. **Estado de la instancia** → *Detener instancia* (espera a «Detenida»).
2. **Acciones** → *Configuración de la instancia* → **Cambiar el tipo de instancia** → `t3.medium` → Cambiar.
3. **Estado de la instancia** → *Iniciar instancia*.

Con AWS CLI es lo mismo:

```
aws ec2 stop-instances --instance-ids i-… && aws ec2 wait instance-stopped --instance-ids i-…
aws ec2 modify-instance-attribute --instance-id i-… --instance-type '{"Value":"t3.medium"}'
aws ec2 start-instances --instance-ids i-…
```

El disco, los volúmenes de Docker (base, certificados) y el `.env` no se tocan. Los contenedores tienen
`restart: unless-stopped` y arrancan solos.

## 3. Comprobar (todo debe responder en 3 minutos)

```
cd /home/ec2-user/renaser
docker compose ps                      # todo «running», app / bot / portero «healthy»
free -m                                # «total» cerca de 3 900 MB
curl -s -o /dev/null -w '%{http_code}\n' https://<dominio>/actuator/health/liveness     # 200
curl -s -o /dev/null -w '%{http_code}\n' https://<dominio>/api/bandeja/estado           # 401
./alertas.sh                           # sin líneas nuevas = nada que avisar
```

Si algo no arranca: `docker compose logs --tail 50 <servicio>`.

## 4. Después

- **Nada más que hacer en el flujo de GitHub**: el siguiente despliegue a `main` ya cuenta con la memoria nueva.
- Los topes `mem_limit` del compose (bot 256 MB, portero 256 MB) **no cambian**: son techos de seguridad, no de
  reparto. Si el generador de landings se enciende, usa su propio tope (`LANDINGS_MEMORIA`, 1 600 MB).
- Anota la fecha del cambio en `docs/bitacora.md`.

## Volver atrás

Mismo procedimiento con `t3.small`. Antes, apaga lo que pidió la memoria: quita `landings` de `COMPOSE_PROFILES` en el
`.env` y `docker compose up -d`. El bot y el portero caben en 2 GB, justos: vigila `free -m` y las alertas.

## Lista corta

- [ ] La IP es elástica y anotada.
- [ ] No es día de evento ni hay campaña activa; el equipo está avisado.
- [ ] Respaldos del CRM y del bot subidos a S3.
- [ ] Tipo cambiado a `t3.medium` y la instancia iniciada.
- [ ] `docker compose ps` sano y las dos comprobaciones de arriba (200 y 401).
