# Quickstart: validar Campañas de punta a punta en local (v2)

Contratos en [contracts/](contracts/) · modelo en [data-model.md](data-model.md) · decisiones en
[research.md](research.md).

## Requisitos previos

- Postgres del repo en el **5434** (el 5433 y el 8080 son de otro proyecto).
- Perfil `dev`: almacén en disco (`target/campanas/`), agente `fake` (la revisión queda
  `NO_DISPONIBLE` con solo lo determinista). Para la capa IA: `RENASER_AGENTE_MODO=http` y
  agent-service levantado con `DEEPSEEK_API_KEY`.
- `CORS_ORIGENES=http://localhost:5500` para servir el HTML final desde otro origen.
- `RENASER_CAMPANAS_BOT=true` solo para los escenarios 5–7.
- Evento de prueba «RENASER WEEK PRUEBA» con días 16–19/09/2026 e inscripción por WhatsApp activada.

## 1. Organizar y subir (US1)

1. Crear en el evento las campañas «Riqueza · Mié 16» (día 16) y «Poder · Sáb 19» (día 19).
2. En «Riqueza», crear las variantes «Hero negro» y «Verde».
3. Subir `Landing page/RENASER_WEEK_V8_Hero_Final (1).html` a «Hero negro» y la landing verde a
   «Verde». Resultado esperado: v1, vista previa en 1280 y 390 px.
4. Volver a subir el mismo archivo: «Sin cambios».
5. En el iframe, ejecutar `localStorage.length` desde DevTools. Resultado esperado: `SecurityError`.
6. Duplicar «Verde» en «Poder · Sáb 19»: nace con v1 y se revisa de nuevo.

## 2. Revisión (US2)

1. «Hero negro» en «Riqueza» (día 16), selector con 16–19. Resultado esperado: un AVISO
   `OFRECE_OTROS_DIAS` y ningún bloqueo.
2. Cambiar el evento a 23–26/09. La revisión aparece desactualizada. Al relanzarla, aparecen
   bloqueos `DIA_SEMANA_INCORRECTO` y `FECHA_FUERA_DEL_EVENTO`. Devolver el evento a 16–19.
3. Subir un HTML con «Jueves 18». Resultado esperado: bloqueo con la sugerencia «Viernes 18».
   Descartarlo sin motivo da 400; con motivo, queda en la auditoría.
4. Subir un HTML sin `#phone`. Resultado esperado: `FORMULARIO_INCOMPLETO`.

## 3. Aprobar y descargar (US3)

1. Confirmar el mapeo y pulsar **Aprobar**; con el agente en modo fake, marcar «revisé las fechas a
   mano». Resultado esperado: la variante queda «Aprobada v1» con su endpoint.
2. Descargar el HTML final dos veces. `sha256sum` de las dos descargas: tiene que dar lo mismo.
3. `npx serve -l 5500 <carpeta>`, abrir en Chrome a 390 px y registrarse con un número del equipo
   eligiendo **Jueves 17**. Resultado esperado: el asistente queda en el día 17, atribuido a
   «Riqueza / Hero negro / v1», con el QR en pantalla.
4. Subir la v2: «Aprobada v1 · v2 sin aprobar», y la descarga sigue siendo la v1.

## 4. Atribución (US4)

1. En la ficha del asistente aparecen la campaña, la variante, la versión y las UTM.
2. Registrarse con el mismo número desde «Verde». Resultado esperado: un solo asistente, dos
   atribuciones, `primera` en «Hero negro».
3. El embudo de «Riqueza» cuadra con
   `SELECT count(*) FROM campana_atribucion WHERE campana_id='<id>'`.

## 5. Ruta del bot (US4, con `RENASER_CAMPANAS_BOT=true`)

1. En «Riqueza», pulsar **Copiar la ruta del evento**, editar la bienvenida y **activar la ruta**.
2. Desde el número registrado en el paso 3, escribir «hola». Resultado esperado: llegan la
   bienvenida y los botones de la ruta de Riqueza, no el menú general.
3. Editar un botón en la consola y volver a escribir. El cambio se ve al instante.

## 6. Enlace de campaña sin registro

1. Copiar el enlace de WhatsApp de «Verde» desde la consola y enviarlo desde un **número nuevo**.
   Resultado esperado: entra en la ruta de Riqueza y queda como interesado con la campaña y la
   variante.
2. Pulsar «Inscribirme», enviar el nombre y «SÍ, ACEPTO». Resultado esperado: queda inscrito en el
   día 16, atribuido a «Verde» con `canal=WHATSAPP`, y recibe el QR. Son 3 mensajes o menos.

## 7. Sin rastro

1. Desde un tercer número sin historia, escribir «hola». Resultado esperado: la lista de
   **próximos** eventos publicados, sin eventos pasados.
2. Con `RENASER_CAMPANAS_BOT=false`, repetir los escenarios 5–7. El bot tiene que responder
   exactamente como en `main`.

## Comandos

```bash
./mvnw verify                                  # incluye ContratoTextoBotTest e IntakeContratoCampanaTest
npm --prefix crm-ui test -- --watch=false
npm --prefix crm-ui run landing:guion
(cd agent-service && uv run pytest -q)
```

Después de probar: borrar los registros de prueba desde la consola. Nunca escanear un QR de prueba
en la puerta.
