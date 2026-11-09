# Proyectos: Paraíso Renaser, Escuela Renaser, Renaser Consulting y Kelin Merma

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Agregar un nivel arriba de todo: el **proyecto**. Cada proyecto tiene uno o muchos eventos y cada evento una o muchas
campañas. Un evento de un proyecto se puede anunciar desde cuentas de otros proyectos, y la gente se registra igual
que hoy. Pedido por Ricardo el 09/11/2026. Diseño: «Diseño del sistema de agentes del CRM», sección Proyectos
(https://claude.ai/artifact/1f2hPrGSK3Astv6ViQyb6w).

## Reglas

1. **No se renombra nada por dentro.** `evento` y `campana` siguen igual; la consola muestra Proyecto → Evento →
   Campaña.
2. **Tabla `proyecto`** (nombre, slug, números de WhatsApp predeterminados). `evento.proyecto_id` y
   `red_cuenta.proyecto_id` (cada cuenta de Instagram o Facebook pertenece a un proyecto).
3. **Migración de datos:** los eventos actuales pasan al proyecto que Ricardo indique antes de desplegar.
4. **Anunciar desde otra cuenta:** cada cuenta que anuncia una campaña tiene su variante con código propio
   (`campana_variante.red_cuenta_id`). Misma landing, mismo intake, mismo bot.
5. **Pertenencia:** el evento y la inscripción son del proyecto organizador. El código guarda qué proyecto y qué
   cuenta trajo a la persona.
6. **Número que conversa:** el que el evento eligió (spec 025); por defecto, los del proyecto organizador.
7. **Consentimiento:** nombra al organizador del evento, no a la cuenta que anunció.
8. **Reportes:** por proyecto organizador y por proyecto que trajo a la gente.
9. **Escala por cuenta:** conectar una cuenta nueva de Facebook o Instagram es solo un dato (OAuth desde la consola y
   su proyecto); no exige código ni agentes nuevos.
10. **Métricas por cuenta:** tabla `metrica_cuenta_diaria` (alcance, interacciones, clics, visitas a la landing,
    registros atribuidos y gasto si hay anuncios), cargada cada día en cola por cuenta. Respeta los límites de Meta:
    lee `X-Business-Use-Case-Usage`/`X-App-Usage`, se detiene al tope y espera `estimated_time_to_regain_access`;
    usa webhooks donde existan. Es la única fuente de cifras de los agentes (spec 028).

## Criterios de aceptación

- AC-01 Crear un evento exige elegir su proyecto; los eventos migrados quedan en el proyecto indicado.
- AC-02 Una campaña de Paraíso con variantes desde las cuentas de Paraíso y de Escuela registra a la gente igual por
  ambas, con el mismo formulario y el mismo bot (evento de pago y gratuito).
- AC-03 El registro guarda el proyecto y la cuenta que trajeron a la persona.
- AC-04 La conversación sale por el número del evento, no por el de la cuenta que anunció.
- AC-05 El reporte de atribución muestra cuánto aporta cada cuenta a eventos de otros proyectos.
- AC-06 Nada cambia para los registros y conversaciones que ya existen.
- AC-07 Conectar una cuenta nueva la suma a la carga diaria sin tocar código; si Meta responde límite, la carga de esa
  cuenta espera y las demás siguen.

## Pendiente de Ricardo

- A qué proyecto pasan los eventos actuales.
- Qué cuentas de Instagram y Facebook son de cada proyecto, y qué número de WhatsApp usa cada uno.
