# Quickstart: validar Campañas de punta a punta en local

Contratos en [contracts/](contracts/) · modelo en [data-model.md](data-model.md).

## Requisitos previos

- Postgres del repo en el **5434** (el 5433 y el 8080 son de otro proyecto).
- Perfil `dev`: el almacén es `AlmacenLandingsEnDisco` (`target/campanas/`) y no hace falta AWS.
- `agent-service` levantado con `DEEPSEEK_API_KEY` si se quiere la capa de IA. Sin él, la revisión
  queda en `NO_DISPONIBLE` con solo los hallazgos deterministas, y eso también es un caso a
  probar.

## Escenario 1: subir, ver, versionar (US1)

1. En la consola, abrir **Eventos → (evento) → Campañas → Nueva** con el nombre «Meta A».
2. Subir `Landing page/RENASER_WEEK_V8_Hero_Final (1).html`. Se espera v1 y vista previa en
   escritorio y en móvil.
3. Volver a subir el mismo archivo. Se espera «Sin cambios» y que no aparezca v2.
4. Subir `RENASER_WEEK_VERDE_INCONGRUENCIA_V2.html`. Se espera v2, con v1 en el historial.
5. Seguridad: en la consola de DevTools del iframe de vista previa, ejecutar
   `localStorage.length`. Debe lanzar `SecurityError` (origen opaco).

## Escenario 2: revisión que bloquea (US2)

1. Crear un evento de prueba cuyos días sean 2026-09-17 y 2026-09-18 (jueves y viernes).
2. Subir un HTML que diga «Jueves 18». Se espera un hallazgo `DIA_SEMANA_INCORRECTO` bloqueante
   con la sugerencia «Viernes 18», y el botón Publicar deshabilitado.
3. Descartar el hallazgo sin motivo: 400. Con motivo: se habilita y aparece en la auditoría.
4. Cambiar la hora de un día del evento. Se espera la revisión `DESACTUALIZADA` y Publicar vuelve
   a bloquearse hasta relanzar.

## Escenario 3: publicar y registrarse (US3)

1. Confirmar el mapeo de opciones del selector y **Publicar**. Se reciben `urlPublica` y
   `endpointRegistro`.
2. Abrir `http://localhost:8080/c/<codigo>?utm_source=meta&utm_campaign=prueba` en móvil
   (DevTools, 390 px) y registrarse con un número del equipo.
3. Se espera el QR en pantalla, el asistente en el evento y, en su ficha, «Campaña: Meta A · v2 ·
   utm_source=meta».
4. Pausar la campaña y recargar la URL. Se espera 410 con la página «registro no disponible».

## Escenario 4: bot (US4)

1. Desde el mismo número, pulsar «Recibir por WhatsApp» (texto contrato).
2. Se espera en la auditoría `CAMPANA_TOQUE_WHATSAPP` con el código, y la conversación mostrando
   la campaña.
3. El embudo de la campaña cuadra con:
   `SELECT count(*) FROM campana_atribucion WHERE campana_id = '<id>';`

## Comandos

```bash
./mvnw verify                                   # incluye el test de contrato de intake y del texto del bot
npm --prefix crm-ui test -- --watch=false
npm --prefix crm-ui run landing:guion           # genera public/landing/registro.{js,css}
(cd agent-service && uv run pytest tests/test_revisar_landing.py)
```
