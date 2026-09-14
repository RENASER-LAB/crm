# Persona 3 — Consola del CRM y escáner

**Eres dueño de todo lo que ve un humano del equipo.** La landing ya existe; no la haces.

**Carpeta:** `crm-ui/` completa.

## Contratos

| Consumes | Provees |
|---|---|
| `contracts/openapi-crm.yaml` → `core/api/` **generado** (no se escribe a mano) | Nada hacia atrás. Si falta un campo, lo pides en `contracts/` |
| `contracts/ticket-format.md` (verificación local) | |

## Hora 0
- [ ] Proyecto Angular + generación del cliente desde el OpenAPI (`openapi-generator` o `ng-openapi-gen`)
- [ ] `ng serve` levanta contra el backend en perfil `dev`

## Día 1 — 14 sep (contra los controllers sembrados de P2)
- [ ] `features/attendees`: lista con búsqueda, filtro por estado y paginación (`GET /api/asistentes`)
- [ ] Detalle: estado, días, historial de envíos y escaneos (`GET /api/asistentes/{id}`)
- [ ] `features/metrics`: panel registrados / confirmados / dentro / no-show / respondieron, por día. Pensado para **proyectar en la demo**
- [ ] `features/checkin`: cámara + lectura de QR con `html5-qrcode` (sin verificar aún)

**CP1 18:00:** la UI lista al asistente creado por el `POST /api/intake` real.

## Día 2 — 15 sep
- [ ] **Verificación Ed25519 en el dispositivo**: clave de `GET /api/checkin/clave-publica`, Web Crypto (`Ed25519`) con fallback `@noble/ed25519`; comprobar `exp`; lista local de tokens ya escaneados
- [ ] **Tres estados legibles a 2 metros** — pantalla completa, fondo de color, sin scroll:
  - ✅ verde + **NOMBRE** + "PASA"
  - ⚠️ amarillo + "YA ENTRÓ a las HH:MM" + nombre
  - ❌ rojo + "NO VÁLIDO" (cubre `INVALIDO` y `VENCIDO`)
- [ ] **Cola offline** en IndexedDB: cada escaneo se guarda antes de enviarse; `POST /api/checkin/scan` uno a uno, y `POST /api/checkin/scan/lote` al recuperar red. Cerrar la app no pierde ingresos
- [ ] El resultado del servidor manda: si local dijo `VALIDO` y el servidor `YA_ESCANEADO` (otro dispositivo), se muestra la corrección
- [ ] Consola: botón **reenviar QR** (`POST /reenviar-qr`) y **check-in manual** con motivo obligatorio (`POST /checkin/manual`)

**CP3 19:00:** escaneo con **modo avión** valida; segundo escaneo del mismo QR → amarillo con hora.

## Trampas
El lector pide internet para validar · estados que se confunden con poca luz · no persistir antes de enviar · editar `core/api/` a mano · pedirle al usuario que confirme con un diálogo (la puerta no tiene tiempo).

## Terminado cuando
1. `core/api/` regenerado desde el OpenAPI compila sin cambios manuales · 2. El lector valida con modo avión · 3. Los tres estados se distinguen a dos metros · 4. Cerrar la app a mitad de la cola no pierde ingresos · 5. Check-in manual sin motivo es imposible desde la UI.
