# Quickstart: validar el rediseño del panel en local

**Fase 1 de** [plan.md](plan.md) · Contrato en [contracts/panel-api.yaml](contracts/panel-api.yaml) ·
Vistas en [data-model.md](data-model.md)

Cada sección prueba una historia de la [especificación](spec.md) con un resultado comprobable. Se
valida dos veces: con la **base vacía**, donde no puede aparecer ningún número inventado, y con
**datos de una semana**.

## Requisitos previos

- Estar en la rama `004-rediseno-panel-crm`.
- Ejecutar `npm --prefix crm-ui install`, porque el rediseño añade `@angular/aria` y `@angular/cdk`.
- Levantar el backend con el perfil `dev` y `RENASER_GESTION_EVENTOS=true`, que enciende las rutas
  `/api/admin`, y la consola con `npm --prefix crm-ui start`.
- Tener abiertas las dos capturas de referencia para comparar.
- Probar en tema claro y oscuro, y a 1366 y 1920 px de ancho. También a 1100 y a 900 px para la
  bandeja.

## 1. Armazón (historia 1)

| Paso | Resultado esperado |
|---|---|
| Abrir cada ruta de la consola | Todas aparecen dentro del lateral marino y la barra superior, con el ítem correcto activo |
| Dejar 3 conversaciones esperando a una persona | La bandeja del menú y la campana muestran «3». Al responder una, baja a «2» sin recargar |
| Pulsar «Llamadas» en el menú | No cambia de pantalla y avisa de que todavía no existe |
| Mirar «Canales conectados» con el proveedor `fake` | WhatsApp aparece «En prueba» y el resto, «Próximamente» |
| Plegar el lateral y recargar | Sigue plegado. Cada icono dice su nombre al pasar el puntero |
| Cambiar a tema oscuro y a un acento verde en Ajustes → Apariencia | Todo el armazón lo respeta y el texto mantiene el contraste |
| Cerrar sesión y abrir `/inicio` | Aparece el login con el aspecto nuevo. Sin credenciales no se entra |
| Abrir el Escáner desde «Puerta» y escanear una entrada | El resultado verde, amarillo o rojo es idéntico al de antes, también sin red |

## 2. Inicio (historia 2)

| Paso | Resultado esperado |
|---|---|
| Abrir Inicio a las 9:00 | «Buenos días», con el nombre de Ajustes y la fecha de hoy |
| Comparar cada indicador con su pantalla | Los leads con Interesados, los inscritos con Asistentes y la asistencia con las métricas del evento: mismas cifras |
| Con la base vacía | Ningún bloque muestra ceros como si fueran resultados: cada uno explica qué irá ahí |
| Semana anterior en 0 | La tarjeta muestra el valor sin porcentaje |
| Pasar el periodo a «Este mes» | El donut, la conversión y las campañas se recalculan |
| Pulsar la etapa «Inscrito» del embudo | Lleva a Contactos filtrado por esa etapa, con la misma cantidad |
| Pulsar «Ver todo» en Actividad | Lleva a la lista completa |
| Apagar el backend con Inicio abierto y recargar | Cada bloque avisa por su lado. Inicio no queda en blanco |

## 3. Bandeja (historia 3)

| Paso | Resultado esperado |
|---|---|
| Abrir Conversaciones a 1920 px | Tres columnas: lista, chat y ficha |
| Pulsar «Las atiendo yo» | Solo quedan las que el equipo respondió por última vez, y el contador cuadra |
| Abrir una conversación con un PDF adjunto | Una tarjeta con su nombre, su tamaño y la descarga |
| Responder fuera de la ventana de 24 horas | El compositor explica por qué y ofrece una plantilla aprobada |
| Añadir la etiqueta «VIP» y una nota | Aparecen en la ficha y en Contactos |
| Mirar «Tomar la conversación» y «Crear ticket» | Aparecen como «Próximamente» |
| Reducir a 1100 px y luego a 900 px | La ficha se pliega, y después se ve una columna cada vez con «Volver» |

## 4. Búsqueda global (historia 4)

| Paso | Resultado esperado |
|---|---|
| Pulsar el atajo desde tres pantallas distintas | El foco va al buscador |
| Buscar «987 654», «+51987654» y el correo del contacto | Las tres búsquedas encuentran al mismo contacto |
| Buscar algo que no existe | Dice que no encontró a nadie con ese dato |

## 5. Calidad

| Paso | Resultado esperado |
|---|---|
| `npm --prefix crm-ui test` | Las 397 pruebas anteriores y las nuevas pasan |
| `./mvnw verify` | En verde, incluido `EstructuraModulithTest` |
| Flujos de Maestro `00` a `05` | Pasan sin cambios, o con el cambio hecho en la misma tarea que movió su texto |
| Inspección de contraste | Ningún texto por debajo de 7:1 en lo secundario, ni de 14 px |

## Comandos

```bash
npm --prefix crm-ui test
```

```bash
./mvnw verify
```

```bash
curl -s "http://localhost:8080/api/admin/panel/indicadores?periodo=SEMANA"
```
