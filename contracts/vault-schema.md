# Esquema del vault (Markdown + frontmatter)

| Carpeta | Escribe | Lee |
|---|---|---|
| `vault/eventos/<slug>.md` | marketing | Spring `EventConfigSource` (P2), agente (P4) |
| `vault/faq/<slug>/*.md` | marketing | agente `knowledge.py` (P4) |
| `vault/resumenes/<slug>/*.md` | agente `feedback.py` (P4) | marketing |

## `vault/eventos/<slug>.md`
```yaml
---
slug: congreso-ia-2026
nombre: Congreso IA Lima
sede: Centro de Convenciones
lat: -12.09
lng: -77.03
dias:
  - { fecha: 2026-10-20, inicio: "09:00", fin: "18:00" }
cierre_registro_min: 15
recordatorios_min: [120, 60]
qr_min: 30
encuesta_post_min: 60
tope_mensajes_dia: 4
plantillas:
  confirmacion: confirmacion_registro
  recordatorio: recordatorio_evento
  ubicacion: ubicacion_evento
  qr: qr_acceso
  encuesta: encuesta_post_evento
---
Texto libre opcional (no lo usa el sistema).
```

## `vault/faq/<slug>/<tema>.md`
```yaml
---
tema: ubicacion
intencion: CONSULTAR_UBICACION      # CONSULTAR_UBICACION | CONSULTAR_HORARIO
---
Texto que el agente puede usar tal cual. Nada que no esté aquí o en el contexto puede aparecer en una respuesta.
```

## `vault/resumenes/<slug>/<YYYY-MM-DD>.md`
Lo escribe el agente. Frontmatter: `{evento, fecha, respuestas, promedio}` + resumen en prosa + tabla de temas.
