# Guía de validación: spec 024

Cómo comprobar que la exportación funciona de punta a punta. Contratos en `contracts/`, reglas en `data-model.md`.

## Requisitos

- Postgres de tests del bot en **15434** (contenedor `renaser-conversation-dev-postgres-1`) y del CRM en **15435**, tomados
  con el candado `bases-y-puertos.lock`. **Nunca** usar 5433, 5434, 8080 ni 4200.
- Antes de levantar algo pesado, avisar a las otras sesiones (`ListAgents`) y apagar las bases al terminar.

## Datos sembrados (los dos lados)

Un evento **de pago** (E1) y uno **gratuito** (E2), con:

| Teléfono | Qué tiene | Nombre esperado |
|---|---|---|
| +51900000001 | inscrita en E1 como «María Pérez», perfil «Mary 🌸» | María Pérez |
| +51900000002 | llegó con el código de una campaña de E1 sin inscribirse, perfil «Juan» | Juan |
| +51900000003 | recorrido abierto de una campaña de E2, dijo «me llamo Rosa» en el chat | Rosa |
| +51900000004 | escribió por dos números de RENASER, sin nombre | (vacío) |
| +51900000005 | postulante | no aparece |
| ig:123 | chat de Instagram | no aparece |
| +51900000006 | perfil «=SUMA(1;2)» | '=SUMA(1;2) (texto) |

## Escenarios

1. **Bot, nombre de perfil** (`uv run pytest tests/integration/test_contactos.py`):
   - un webhook con `contacts[].profile.name` deja `evidencia.nombre`;
   - si llega un nombre distinto, se reemplaza;
   - un nombre con forma de correo se descarta;
   - un `contacts` mal formado no rompe el ingreso.
2. **Bot, `GET /v1/contactos`:**
   - devuelve los números 1, 2, 3, 4 y 6, con el 4 una sola vez;
   - no devuelve el postulante ni el de Instagram;
   - pagina con `limit=2` sin repetir ni perder filas;
   - sin `chat:read` → 403.
3. **CRM** (`./mvnw verify`, **en H2**, sin `TEST_CRM_JDBC_URL`):
   - `GET /api/bandeja/contactos/excel` → 200, con un `.xlsx` de 5 filas y encabezados Número y Nombre;
   - `?eventoId=E1` → 1 y 2;
   - `?eventoId=E2` → 3;
   - evento sin nadie → 204;
   - evento inexistente → 404;
   - bot caído → 503;
   - leer el archivo y comprobar que el número es texto `+51…`, el nombre 6 empieza con apóstrofo y hay una fila en
     `auditoria` sin teléfonos.
4. **Consola** (`ng test` y Playwright headless):
   - botón «Exportar a Excel» → panel con «Todos los chats» y la lista de eventos → «Descargar» guarda
     `contactos-bot-…-AAAA-MM-DD.xlsx`;
   - con 204 aparece el aviso de lista vacía;
   - con 503 aparece el aviso de error;
   - el panel a 390 × 844 se ve sin desplazamiento horizontal.
5. **E2E HTTP bot↔CRM:** se siembra con webhooks firmados y se exporta E1 (pago) y E2 (gratis) por la consola.
   - Se compara con la tabla de arriba.
6. **Rendimiento:**
   - con 5000 identidades sembradas, `GET /api/bandeja/contactos/excel` responde en menos de 10 s.

## Revisión manual (dueño)

- Abrir el `.xlsx` en Excel y en Google Sheets: el `+51…`, las tildes y los emojis se ven bien.
- Exportar un evento real después del despliegue y comparar algunos números con los chats de la Bandeja.
