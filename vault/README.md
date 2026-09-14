# vault — Markdown · Git

Estructura: P2. Contenido: marketing. Esquema en `contracts/vault-schema.md`.

- `eventos/<slug>.md` — lo lee Spring (`EventConfigSource`, P2) y el agente (P4).
  Es la **fuente de verdad de los offsets**: `cierre_registro_min`, `recordatorios_min`, `qr_min`,
  `encuesta_post_min`, `tope_mensajes_dia` y los nombres de plantilla. Editar la nota se refleja
  sin reiniciar (la caché se invalida por fecha de modificación del archivo).
- `faq/<slug>/*.md` — lo lee el agente (`knowledge.py`, P4).
- `resumenes/<slug>/*.md` — lo escribe el agente (`feedback.py`, P4).

La ruta se configura con `VAULT_PATH` (por defecto `./vault`, relativo al directorio desde el que
arranca Spring).
