# Contrato: propósito en el catálogo y en la API de la consola

Contrato **propuesto** durante el diseño; el implementado vive en `contracts/openapi-crm.yaml` y
`contracts/openapi-conversation.yaml`.

## `GET /api/integraciones/redes/v1/catalogo` (CRM → portero)

```jsonc
"cuentas": [{
  "source_id": "cuenta:instagram:1784…", "revision": 17, "estado": "ACTIVA", "activa": true,
  "proposito": {
    "tipo": "EVENTO",              // NINGUNO | EVENTO | GENERICO | SOLO_ENLACE | HUMANO (el portero tolera otros)
    "valido": true,                // false: el CRM ya sabe que no se puede cumplir
    "motivo": null,                // si valido=false: frase en llano
    "campana": {"id": "…", "codigo": "k3m9x2ab"},   // o null
    "texto": null, "boton": null,  // SOLO_ENLACE
    "guia": null, "preguntas": []  // GENERICO (P2)
  }
}],
"reglas": [{ …, "campana": {"id": "…", "codigo": "…"} | null, "campana_modo": "CUENTA|EXPLICITA|NINGUNA" }]
```

- Una regla `CUENTA` viaja con `campana: null`: el portero resuelve por cuenta (`ResolutorDeFlujo`).
- Una regla `EXPLICITA` cuya campaña está archivada viaja con `campana: null` y el portero la trata como `NINGUNA`.
- `ETag`: `W/"<desde>-<revisión>-<huella de propósitos>"`.

## API de la consola (`/api/admin/redes/automatizaciones`)

- `GET /cuentas`: cada cuenta suma `proposito: {tipo, campanaId, campanaNombre, texto, boton, guia, preguntas, valido, motivo}`.
- `PUT /cuentas/{id}/proposito`, cuerpo `RedPropositoEntrada {tipo, campanaId?, texto?, boton?, guia?, preguntas?}`,
  respuesta `RedCuenta`. 422 por campo en llano; auditado (`RED_CUENTA_PROPOSITO`).
- `RedReglaEntrada` / `RedRegla` suman `campanaModo` (`CUENTA|EXPLICITA|NINGUNA`). Si se omite: `EXPLICITA` cuando
  hay `campanaId` y `NINGUNA` cuando no (compatibilidad con clientes anteriores).
- `POST /reglas/simular`, la respuesta suma
  `porCuenta: [{cuentaId, usuario, red, propositoTipo, ofrece: {codigo, nombre, origen: REGLA|CUENTA|NINGUNA}|null, aviso?}]`
  y `mensajeDirecto: [{cuentaId, usuario, queHace, ofrece?}]` (qué pasa con un mensaje que ninguna regla atiende).

## `POST /v1/redes/eventos` (portero → bot)

`MensajeRed` / `BotonRed`: `campana_codigo?: string`. `MensajeRed`: `proposito?: {tipo, guia?, preguntas?}` (P2).
