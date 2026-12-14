# `POST /agent/analisis-contenido`

```json
{"explicacionId":"uuid","red":"INSTAGRAM","formato":"FLYER","cuenta":"@cuenta","desde":"2025-12-14","hasta":"2026-12-14",
 "medianas":{"interes":2.0,"alcance":150},
 "publicaciones":[{"ref":"P1","grupo":"MEJOR","fecha":"2026-11-12","texto":"…","cifras":{"interes":5.0,"vecesLoNormal":2.5,
   "alcance":200,"guardados":6,"compartidos":3,"comentarios":1},"imagen":{"tipo":"image/jpeg","base64":"…"}}]}
```

`ref` va de P1 a P6. `grupo` es `MEJOR` o `PEOR`. `imagen` puede ser nula. Texto recortado a 600 caracteres. Una cifra nula no se manda.

Siempre 200 (422 solo si la entrada no vale):

```json
{"disponible":true,"motivo":null,"mejores":[{"texto":"…","refs":["P1"]}],"peores":[{"texto":"…","refs":["P4"]}],
 "acciones":[{"texto":"…","refs":["P1"]}],"suposiciones":["…"],"imagenesVistas":6,
 "proveedor":"SUSCRIPCION","modelo":"…","esfuerzo":"…","tokensEntrada":0,"tokensSalida":0}
```

- Hasta 3 puntos por lista, de hasta 280 caracteres. Cada punto lleva al menos una `ref` que exista; `acciones` puede llevar ninguna.
- `motivo`: los de `MotivoAnalisis`. `salida_invalida` si trae un número que no está en las cifras, una `ref` que no existe, un teléfono
  o un correo.
- Proveedor: solo la suscripción (o el falso en pruebas). Nunca `CLAVE_API`.
