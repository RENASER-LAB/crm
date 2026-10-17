# Contrato: catálogo CRM→portero, sobre portero→CRM y API de la consola

Estado: **propuesto**. Mismos mecanismos de las specs 012/013 (revisión creciente, tombstone, `Idempotency-Key`).

## Catálogo (CRM → portero)

El portero consulta `GET /api/integraciones/redes/v1/catalogo?desde=<revision>` (credencial de servicio; `ETag`)
cada 60 s y guarda una copia local (`portero_cuenta`, `portero_regla`). Sin CRM sigue con la copia (VIII).

`cuentas[]`: `{source_id: "cuenta:<red>:<id_externo>", revision, red, usuario, estado, modo_prueba,
limites{privada_h, dm_h, publica_h}, capacidades{…}, kid, credencial_cifrada, vence_en, sondeo, tombstone?}`.
La `credencial_cifrada` es AES-GCM con la clave de tránsito `REDES_CLAVE_TRANSITO` (nunca en claro ni en logs).

`reglas[]`: `{source_id: "regla:<id>", revision, cuenta: <source_id>|null, alcance, publicacion, disparador,
parametros{palabras[], modo, excluir[], …}, acciones[{tipo, …}], prioridad, campana{id,codigo}, etiqueta,
variaciones[], vigencia, tombstone?}`. Solo activas y vigentes.

## Sobre (portero → CRM) — `POST /api/integraciones/redes/v1/{interacciones|vinculos}`

Con `Idempotency-Key`. `interacciones`: agregados `{fecha, cuenta, publicacion, regla, etapa, personas}` y
eventos de contacto `{red, cuenta, id_externo, usuario, campana, regla, publicacion, etiqueta, ocurrio_en}`
(el CRM guarda el hash del id). `vinculos`: `{id_externo, cuenta, telefono, metodo, evidence_hash, verificado_en}`
(lo emite el portero tras confirmar con el bot); 200 con `contacto_id`, 409 si el teléfono ya tiene otro vínculo.
Si el CRM no responde, queda en `portero_sobre` y se reintenta en orden.

## API de la consola (CRM, `/api/admin/redes/automatizaciones`, tras el `basic_auth` de Caddy)

| Método y ruta | Uso |
|---|---|
| `GET /cuentas` · `POST /cuentas/{red}/oauth/inicio` · `GET /oauth/vuelta` · `POST /cuentas/{id}/pausar|reanudar|desconectar` | conectar y gobernar cuentas |
| `GET /cuentas/{id}/salud` | estado desde el portero (lectura por contrato) |
| `GET/POST/PUT/DELETE /reglas`, `POST /reglas/{id}/activar|desactivar` | CRUD con validación y vista previa |
| `POST /reglas/simular` | `{regla|id, evento}` → `{decisiones[{paso, resultado, motivo}]}` sin enviar (el CRM llama al simulador del portero, canal falso) |
| `GET /interacciones?cuenta&publicacion&q&resultado` | registro con motivo llano |
| `GET /embudo?publicacion&desde&hasta` | etapas y porcentajes (fase 3) |
| `GET /puente?campana&red` | `{enlace, qr_png}` a WhatsApp con `(c:código)` |
| `GET /publicaciones?cuenta` | selector (usa `LectorInstagram/Facebook`) |
| `POST /vinculos/{contacto}/revocar` | con motivo |

Errores en texto llano, sin trazas ni tokens. Cada ruta nueva se refleja en `contracts/openapi-crm.yaml` y la
interna en `contracts/openapi-chatbot-integration.yaml` en el mismo cambio.
