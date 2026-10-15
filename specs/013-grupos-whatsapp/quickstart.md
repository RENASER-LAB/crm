# Quickstart: Grupos de WhatsApp por zona, campaña y evento (spec 013)

Dos partes: la **prueba piloto en producción con el número del dueño** (paso a paso, en llano) y cómo verificar todo
en local sin gastar nada.

---

## Parte 1 · Prueba piloto en producción con el número del dueño

**Qué vas a comprobar:** que el bot le da a cada persona el grupo de **su ciudad**, que no vuelve a preguntárselo, que
sabe qué hacer si se muda o si va a un evento de otra ciudad, y que nunca manda el mismo enlace dos veces sin que lo pidas.

**Antes de empezar:** esta versión ya está en producción (migraciones V39 del CRM y 020 del bot, solo aditivas) y
puedes entrar a la consola. Necesitas tu celular con el número del dueño y los tres enlaces de los grupos reales:

| Grupo | Enlace | Ciudades que cubre |
|---|---|---|
| Arequipa | `https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX` | Arequipa |
| Cusco | `https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7` | Cusco, Cuzco |
| Fuera del Perú | `https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj` | (ninguna: marcar «Es el grupo de quienes viven fuera del Perú») |

> Los grupos reales **no vienen cargados** en ninguna migración: los creas tú, desde la consola, en el paso 1. Si el
> enlace trae cosas al final (`?mode=…`), pégalo igual: la consola lo guarda limpio.
> El grupo **general** de siempre (el que el bot daba antes a todos) sigue como respaldo: es el de
> `CONVERSATION_GRUPO_WHATSAPP_URL` (`deploy/encender-chatbot.sh grupo`). No hay que tocarlo.

### Paso 1 · Crear los grupos en la consola

1. Entra a la consola y abre **Ajustes**. Baja hasta **Grupos de WhatsApp**.
2. Pulsa **Agregar un grupo**. Escribe el nombre (**Arequipa**), pega el enlace y, en **Ciudades que cubre**, escribe
   `Arequipa`. Pulsa **Guardar**. Debe salir «Guardado. El bot lo usa en un minuto.» y el grupo aparece como **Activo**.
3. Repite con **Cusco** (ciudades: `Cusco, Cuzco`).
4. Repite con **Fuera del Perú**: deja las ciudades vacías y marca **Es el grupo de quienes viven fuera del Perú**.

Si algo está mal, la consola lo dice junto al campo (por ejemplo, un enlace que no es de `chat.whatsapp.com`, o una ciudad
que ya cubre otro grupo).

### Paso 2 · Darle un grupo a una campaña

1. Abre el evento de prueba → **Campañas** y busca la campaña con la que vas a probar (o crea una nueva).
2. En su tarjeta, en **Grupo de WhatsApp**, elige **Arequipa**. Se guarda al instante.
3. Mira **Lista para publicar**: el renglón **Grupo de WhatsApp** debe decir «El bot da el grupo «Arequipa» a quien sea
   de esa zona». (Si la campaña no tiene grupo, ese renglón avisa «Esta campaña no tiene grupo de WhatsApp: el bot dará
   el grupo general», con el botón **Elegir grupo**; no impide publicar.)
4. La campaña tiene que estar **publicada** (el evento publicado y con fechas por delante): el bot solo conoce lo
   publicado. Espera **un minuto** desde que guardaste: el bot lee el CRM cada 60 segundos.

### Paso 3 · Copiar el enlace de WhatsApp de la campaña

1. En la misma tarjeta, en **Lista para publicar**, abre **Enlace de WhatsApp y QR → Ver enlace y QR**.
2. Copia el enlace (empieza con `https://wa.me/…`) y mándalo a tu celular (a ti mismo por otro chat), o escanea el QR.
   El texto que viene ya lleva el código de la campaña al final, como `(c:abcd2345)`. **No lo borres:** con ese código
   el bot sabe de qué campaña vienes.

### Paso 4 · Escribir desde el celular del dueño y ver qué responde el bot

Abre el enlace en tu celular; se abre WhatsApp con el mensaje escrito. Envíalo tal cual (por ejemplo,
«Hola, quiero info de … (c:abcd2345)»). Haz estas pruebas en orden, **cada una con lo que debe responder**:

| # | Tú escribes | El bot debe responder |
|---|---|---|
| 1 | El mensaje del enlace de la campaña de **Arequipa** | «Para pasarte el grupo que te corresponde, ¿de qué ciudad eres?» con la lista **Arequipa · Cusco · Otra ciudad · Fuera del Perú** |
| 2 | Tocas **Arequipa** | «¡Claro! 🙌 Este es el enlace del grupo de Arequipa:» y **solo** el enlace de Arequipa |
| 3 | `quiero unirme al grupo` | «Ya te pasé el enlace del grupo de Arequipa 😊…» (**no** pregunta tu ciudad otra vez y **no** reenvía el enlace) |
| 4 | `reenvíame el enlace` | El enlace de Arequipa otra vez (porque lo pediste) |
| 5 | Una campaña de **Cusco** (otra tarjeta con grupo Cusco) y su enlace | Como ya sabe que eres de Arequipa, **no supone**: «Tu ciudad es Arequipa y este evento es en Cusco. ¿Qué grupo te paso?» con **Cusco (el evento)** y **Arequipa (tu ciudad)** |
| 6 | Tocas **Cusco (el evento)** | El enlace de Cusco. Tu ciudad guardada sigue siendo Arequipa |
| 7 | `me mudé a Cusco` | «¡Gracias por avisar! 🙌 Actualicé tu ciudad a Cusco.» y **solo** el enlace de Cusco |
| 8 | Desde otro número (o tras limpiar la conversación): `soy de Chile` cuando pregunte la ciudad | El enlace de **Fuera del Perú** |
| 9 | Desde otro número: `soy de Tacna` (sin grupo de Tacna) | El grupo de la campaña (o el general si no hay campaña) |

**Tacna en vivo.** En **Ajustes → Grupos de WhatsApp → Agregar un grupo** crea **Tacna** con su enlace y las ciudades
`Tacna, Ilo`. Espera un minuto y repite la prueba 9: ahora el bot ofrece **Tacna** en la lista de ciudades y, al tocarla,
manda el enlace de Tacna. No se pidió nada a un desarrollador.

### Paso 5 · Verificar en la Bandeja

1. En la consola, abre **Conversaciones → Bandeja** y busca tu número.
2. Abre la conversación. Debes ver cada mensaje de arriba, con **un solo enlace por respuesta** y solo enlaces de los
   grupos que creaste (o el general). Si el bot preguntó con botones, los verás en la respuesta.
3. La ciudad que dijiste queda registrada como dato captado por el bot (viaja al CRM como una observación de tu
   conversación). Si te mudaste, quedan las dos, cada una con su fecha: la anterior no se borra.

### Si algo no sale como dice la tabla

| Qué pasa | Qué hacer |
|---|---|
| El bot manda el grupo general en vez del de tu ciudad | Aún no leyó los grupos (espera 1 minuto), o la ciudad no está en la lista del grupo (Ajustes → **Cambiar**), o el grupo está **Apagado** |
| El bot nunca pregunta la ciudad | Ya la conoce de una conversación anterior de ese número. Prueba con otro número |
| No hay renglón «Grupo de WhatsApp» | La campaña no cargó: recarga la página |
| El bot dice «el equipo te lo comparte» | No hay grupo para esa persona y tampoco general; crea el grupo en Ajustes |
| Quieres apagar un grupo | Ajustes → **Quitar**: si una campaña lo usa se **apaga** (no se borra) y el bot deja de mandarlo en un minuto |

**BAJA y ventana de 24 h:** el bot solo responde a quien le escribió, dentro de las 24 h, y nunca manda un grupo a quien
escribió BAJA.

---

## Parte 2 · Verificación en local (sin gastar nada)

Todo con el motor falso y el canal falso; nada contra 5433/5434; bases de ensayo 15434 (bot) y 15435 (CRM) y el candado
`flock …/scratchpad/locks/bases-y-puertos.lock`.

```bash
# CRM
docker exec renaser-conversation-dev-crm-postgres-1 psql -U conversation_crm -d renaser_conversation_crm \
  -c "DROP SCHEMA IF EXISTS crm CASCADE"
TEST_CRM_JDBC_URL='jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm' \
  ./mvnw -Dspring.test.context.cache.maxSize=4 -Dspring.datasource.hikari.maximum-pool-size=4 clean verify
# Consola
npm --prefix crm-ui test -- --watch=false && npm --prefix crm-ui run build
# Bot
(cd conversation-service && TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation \
  uv run pytest && uv run ruff check .)
# Escenarios con motor falso: los 112, la suite de recorridos y la de grupos
(cd conversation-service && uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \
  --llaves ../.keys/dev-ed25519.json [--archivo evals/escenarios-recorridos.json --rubrica | --archivo evals/escenarios-grupos.json])
# Playwright de punta a punta (levanta CRM dev, bot y consola en puertos libres y los apaga)
flock <candado> e2e/playwright/correr-grupos.sh <carpeta-de-salida>
```

Cifras de esta rama: ver [tasks.md](tasks.md) y la sección «Resultados» más abajo.

## Resultados

Corrida del 15/10/2026 sobre la rama `013-grupos-whatsapp`:

| Qué | Resultado |
|---|---|
| `./mvnw clean verify` (IT contra 15435) | BUILD SUCCESS: 870 unitarias + 628 de integración, 0 fallos |
| `npm --prefix crm-ui test` / `ng build` | 1658 pruebas en 132 archivos, 0 fallos / compila |
| `uv run pytest` (15434) / `ruff check` | 850 aprobadas / sin hallazgos |
| 112 escenarios con motor falso | 112/112 sin fallas |
| Suite de recorridos con motor falso y rúbrica | 28/28 (9 omitidos por capacidades que el arnés no tiene, igual que antes) |
| Escenarios de grupos (`evals/escenarios-grupos.json`), motor falso | 14/14 |
| Los mismos con `--real --max 10` (única corrida con modelo) | 10/10, 0 tokens: todo es determinista |
| Playwright (`correr-grupos.sh`) | 1/1 en 2,9 min; 7 capturas |

La prueba e2e encontró un fallo real que las demás no veían: el bot rechazaba el catálogo `grupos:catalogo` por
exigirle caducidad (`publicacion_invalida`); ya no (`contratos.py`, con su prueba). El arnés de escenarios inserta
las publicaciones directo en la base y por eso no lo había visto.

Pendiente a propósito (supuestos del spec): una ciudad que el equipo escriba a mano en la ficha del CRM no llega al
bot (solo lo que el propio bot captó); inscribirse en un evento de otra ciudad por el chat no dispara la pregunta
«¿Qué grupo te paso?» (solo entrar con el código de la campaña).
