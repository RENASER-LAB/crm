# Quickstart: validar «Redes sociales» de punta a punta

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-10

Esta guía es para validar, no para implementar. Las rutas están en
[contracts/redes-api.yaml](contracts/redes-api.yaml) y los datos, en [data-model.md](data-model.md).

## Antes de empezar

1. **Respalda la base local** antes de correr las pruebas con `@PostgresDisponible`, porque la vacían.
   En producción, la migración solo se aplica después de un respaldo (constitución VI).
2. **Arranca el backend con el perfil `dev`.** En ese perfil, `renaser.redes.modo` es `fake` y el
   lector falso da dos cuentas de prueba, ficticias.
3. **Arranca la consola** en el puerto 4200.
4. **Para probar con Meta de verdad, en local y solo con permiso del dueño:**
   - arranca con `RENASER_REDES_MODO=meta` y `RENASER_REDES_META_TOKEN` en el entorno de tu
     terminal, sacado del `.env` del tablero aparte;
   - **nunca** la escribas en un archivo del repositorio ni en el chat.

## Pruebas automáticas

Las tres tienen que pasar antes de publicar:

```bash
DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify
```
```bash
cd crm-ui && npx ng test --watch=false
```
```bash
cd e2e/maestro && maestro test --config config.yaml .
```

Al contar las pruebas de Maven, suma solo los informes de esta ejecución.

Lo que deben cubrir:

| Suite | Qué comprueba |
|---|---|
| `LectorInstagramMetaTest` | Con un servidor de Meta simulado: <ul><li>la clave va en la cabecera y nunca en la URL;</li><li>dos reintentos con los códigos 4, 17, 32 y 613;</li><li>el 190 da `ClaveMetaInvalida`;</li><li>ningún mensaje de error ni registro lleva la clave, comprobado buscándola en la salida capturada (SC-002)</li></ul> |
| `ResumenCuentaTest` | Los cálculos de `buildDashboard` con el falso: el periodo anterior, el crecimiento nulo con menos de 100 seguidores, las conversaciones no disponibles, y los nulos que nunca pasan a cero |
| `RedesAdminIT` | <ul><li>Las rutas con MockMvc: el 400 de `igId` y de `dias`, y el 404 de una cuenta ajena;</li><li>la caché de 10 minutos y `actualizar`;</li><li>la copia guardada cuando Meta falla (`copia: true`);</li><li>el 502 o 503 sin copia;</li><li>que la respuesta no contiene la clave</li></ul> |
| `IdeasContenidoIT` | <ul><li>Crear (201 y 200 al repetir el `idPeticion`), editar, cambiar de etapa y quitar;</li><li>el 409 sobre una idea quitada;</li><li>los 422: título, guion, listas, y campaña de otro evento;</li><li>el filtro por evento y por fechas;</li><li>las cuatro acciones de auditoría</li></ul> |
| `MigracionRedesIT` | Las tablas nuevas, sus CHECK y sus FK, y que ninguna tabla anterior cambió |
| `EstructuraModulithTest` | El módulo `redes` respeta las fronteras |
| `shared/graficos/*.spec.ts` | La geometría y la accesibilidad de la línea, el donut, las barras, el embudo y las columnas |
| `core/redes/*.spec.ts` | La API de la consola, el formato en la hora de Lima con la variación en puntos, y el generador con las plantillas del tablero |
| `features/redes/*.spec.ts` | Las pestañas, los indicadores, el pipeline, el calendario y el generador |
| `navegacion.spec.ts`, `app.spec.ts` y `menu-movil.spec.ts` | «Redes sociales» en Resultados, y no en «Próximamente» |

## Recorrido a mano

Hazlo en 1366 × 768 y en 1920 × 1080, en tema claro y oscuro, con el acento cambiado en Ajustes.

1. **El menú.** «Redes sociales» está en Resultados, detrás de Métricas, y abre `/redes`. Las migas
   dicen «Resultados › Redes sociales». En el móvil sale en «Más».
2. **Resumen (historia 1).**
   - Elige cada cuenta y cada periodo.
   - Los diez indicadores tienen su variación, y la interacción y el CTR la dan en puntos.
   - La serie, el embudo («Agendas» y «Ventas» pendientes), el donut, los formatos y los reels se
     dibujan con los colores de la consola.
   - Con la cuenta de menos de 100 seguidores, la serie es de alcance y el indicador lo explica.
3. **Fallos.**
   - Con el falso en modo «Meta caída», se ve la copia guardada con su fecha y el motivo.
   - En modo «clave inválida» sin copia, el aviso es claro y no se ve ninguna cifra.
   - Pipeline, calendario y generador siguen funcionando.
4. **Contenido (historia 2).** Las 25 publicaciones están ordenadas por alcance, con la marca del
   periodo, y abren Instagram en otra pestaña. Un texto con `<b>` se ve como texto.
5. **Pipeline (historia 3).**
   - Crea una idea en dos pestañas: se ve en las dos tras volver a ellas.
   - Avánzala y retrocédela con el teclado.
   - Asóciala a una campaña y filtra por su evento.
   - Quítala. En la auditoría están las acciones `IDEA_*`, con quién y cuándo.
6. **Calendario (historia 4).** Pon fecha a tres ideas: salen en su día de Lima en la semana y en el
   mes. Una idea en Programado sin fecha sale en «Sin fecha».
7. **Generador (historia 5).** Se propone la mejor publicación. Genera un reel, un carrusel y una
   historia, compáralos con las plantillas del tablero y guarda uno como idea en Guion.
8. **La clave.** Busca en la pestaña de red del navegador y en los registros del servidor: la clave
   no aparece en ningún sitio (SC-002).
