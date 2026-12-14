# Plan · 050

## Forma

Todo vive en `redes/analisis/` (`dominio`, `aplicacion`, `infraestructura`, `web`), igual que `redes/automatizacion/`. No cambia lo
que hoy sirve «Redes sociales». Interruptor: `renaser.redes.analisis.habilitado` (`RENASER_REDES_ANALISIS`), `false` por defecto.

```
Meta ──(1 vez al día, o «Actualizar ahora»)──▶ LeerCuentas ──▶ tablas analisis_* (V79)
                                                                   │
consola ◀── GET tablero / detalle ◀── CalcularAnalisis (puro) ◀────┘
consola ──▶ POST explicación ──▶ cola analisis_explicacion ──▶ agent-service ──▶ Validador ──▶ guardada
```

## Lectura

- Puerto nuevo `LectorDeContenido` con `cuentas()` y `publicaciones(cuenta, desde)`, real y falso según `renaser.redes.modo`. El real
  usa `ClienteGraphMeta` (único cliente de Meta; `SoloLecturaMetaTest` lo vigila) y pasa de página con `after` hasta llegar a 12
  meses. No toca `LectorInstagram.publicaciones` ni `LectorFacebook.publicaciones`.
- Instagram, por publicación: `reach, views, saved, shares, likes, comments, total_interactions` y, en reels,
  `ig_reels_avg_watch_time` y `reels_skip_rate`. Facebook: `post_total_media_view_unique`, `post_media_view`, reacciones,
  comentarios y compartidos. `shares` ausente en Facebook es 0 (sondeo V8); todo lo demás ausente es nulo.
- Cada cuenta se guarda en una transacción **solo si se leyó entera**. Si una falla, conserva su última lectura y la pantalla lo dice.
- Una sola lectura a la vez: `analisis_lectura.en_curso` con `UNIQUE` (true o nulo), como `redes_tiktok_conexion.vigente`. Una
  lectura en curso de más de 60 minutos se da por interrumpida.
- Cron: cada hora de 06:00 a 23:00 (Lima), solo si hoy no hay una lectura completa. Si Meta limita las consultas, se detiene y sigue
  en la próxima pasada con las cuentas que faltan.

## Tablas (V79, válidas en PostgreSQL y en H2)

| Tabla | Clave | Guarda |
|---|---|---|
| `analisis_lectura` | `id` | inicio, fin, estado (`EN_CURSO`, `COMPLETA`, `PARCIAL`, `FALLIDA`), origen |
| `analisis_cuenta` | `red, cuenta_id` | nombre, última lectura completa, último fallo y su motivo |
| `analisis_publicacion` | `red, cuenta_id, publicacion_id` | formato, fecha, texto completo, enlace, URL de la imagen, vista por última vez |
| `analisis_foto_publicacion` | la anterior + `dia` | las cifras de ese día; nulo es «Meta no la dio» |
| `analisis_foto_cuenta` | `red, cuenta_id, dia` | seguidores |
| `analisis_explicacion` | `id` | cuenta, formato, días, estado, huella de las cifras, texto en JSON, motivo, si vio imágenes |

La marca no se copia: se lee de `red_cuenta.marca_id` al responder.

## Cálculo (`dominio`, Java puro)

- Interés = (guardados + compartidos + comentarios) ÷ alcance × 100; en Facebook, (compartidos + comentarios) ÷ espectadores × 100.
  Si falta cualquiera de sus partes, el interés es nulo.
- Mediana con muestra; «muestra chica» con menos de 5. Veces lo normal = interés ÷ mediana del interés de su formato. Mediana 0: nulo.
- Fuera de mejores y peores: menos de 3 días, o menos de 100 personas alcanzadas. Con menos de 6 publicaciones válidas, ninguna sale
  a la vez en mejores y en peores.
- Formato: `VIDEO` (reel o video) y `FLYER` (imagen, foto o carrusel).

## API (detrás de la clave del panel; con el módulo apagado, 404 salvo `estado`)

| Ruta bajo `/api/admin/redes/analisis` | Qué hace |
|---|---|
| `GET /estado` | `{habilitado}` |
| `GET ?dias=365\|90\|30&marcaId=` | tablero |
| `GET /cuentas/{red}/{cuentaId}?dias=` | detalle |
| `POST /lecturas` | 202 la lanza; 409 `lectura_en_curso` |
| `POST /cuentas/{red}/{cuentaId}/explicaciones` `{formato, dias, regenerar}` | 202; 422 `pocas_publicaciones` (menos de 8) |
| `GET /cuentas/{red}/{cuentaId}/explicaciones?formato=&dias=` | la última, o 204 |

Las formas exactas están en `contracts/consola.ts` y `contracts/agente.md` de esta carpeta.

## IA

- Ruta nueva `POST /agent/analisis-contenido` en `agent-service`, con su grafo propio. Usa la sesión de ChatGPT de los reportes y
  **nunca** el respaldo con clave: se construye con la suscripción sola. Con `AGENTES_AUTH=apikey` responde `sin_sesion`.
- Las imágenes las descarga el CRM, no la IA: solo HTTPS, solo `*.fbcdn.net` y `*.cdninstagram.com`, sin redirecciones, 10 s, hasta
  5 MB, JPEG, PNG o WebP comprobados por sus bytes. Van en base64; el servicio las deja en la carpeta desechable de Codex y las pasa
  con `--image`.
- El texto de las publicaciones es contenido de afuera: va delimitado como dato y la IA no tiene herramientas ni red.
- La salida es JSON. Números inventados, teléfonos o correos la bloquean dos veces: en el servicio y en el CRM.

## Alternativas descartadas

- **Reutilizar `agente_tarea`:** su clave es evento o marca por semana, y su Validador exige nombrar la semana. Forzarla
  complicaría los reportes que ya funcionan. Se reutilizan el proveedor de IA y la revisión de números.
- **Ampliar `redes_copia`:** guarda un JSON que se pisa; no da historial ni permite comparar.
