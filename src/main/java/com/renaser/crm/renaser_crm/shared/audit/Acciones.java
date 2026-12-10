package com.renaser.crm.renaser_crm.shared.audit;

/** Nombres de acción que se escriben en {@code auditoria.accion}. */
public final class Acciones {

    public static final String ASISTENTE_REGISTRADO = "ASISTENTE_REGISTRADO";
    public static final String ASISTENTE_REINGRESO = "ASISTENTE_REINGRESO";
    /** Borrado desde la consola: registros de prueba. La fila de auditoría es lo único que queda. */
    public static final String ASISTENTE_ELIMINADO = "ASISTENTE_ELIMINADO";
    /** Interruptor de /bot: sin respuestas automáticas, o de vuelta. */
    public static final String BOT_PAUSADO = "BOT_PAUSADO";
    public static final String BOT_REANUDADO = "BOT_REANUDADO";
    public static final String INTAKE_RECHAZADO = "INTAKE_RECHAZADO";
    public static final String TRANSICION = "TRANSICION";
    public static final String TRANSICION_RECHAZADA = "TRANSICION_RECHAZADA";
    public static final String ENVIO_AUTORIZADO = "ENVIO_AUTORIZADO";
    /** Respuesta autorizada a alguien que acaba de escribir: no gasta el tope de envíos programados. */
    public static final String RESPUESTA_AUTORIZADA = "RESPUESTA_AUTORIZADA";
    public static final String ENVIO_RECHAZADO = "ENVIO_RECHAZADO";
    public static final String ENVIO_DIFERIDO = "ENVIO_DIFERIDO";
    public static final String TICKET_EMITIDO = "TICKET_EMITIDO";
    public static final String TICKET_INVALIDADO = "TICKET_INVALIDADO";
    /** Ticket creado pero no anunciado a P1: el asistente pidió la baja. */
    public static final String TICKET_NO_ANUNCIADO = "TICKET_NO_ANUNCIADO";
    public static final String CHECKIN = "CHECKIN";
    public static final String CHECKIN_MANUAL = "CHECKIN_MANUAL";
    public static final String CHECKIN_RECHAZADO = "CHECKIN_RECHAZADO";
    public static final String SUPRESION = "SUPRESION";
    public static final String ACCION_AGENTE_RECHAZADA = "ACCION_AGENTE_RECHAZADA";
    public static final String FEEDBACK_RECIBIDO = "FEEDBACK_RECIBIDO";
    public static final String DIAS_ACTUALIZADOS = "DIAS_ACTUALIZADOS";
    public static final String DIA_CONFIRMADO = "DIA_CONFIRMADO";
    public static final String MENSAJES_ACEPTADOS = "MENSAJES_ACEPTADOS";
    public static final String EVENTO_CREADO = "EVENTO_CREADO";
    public static final String EVENTO_ACTUALIZADO = "EVENTO_ACTUALIZADO";
    /** Archivar, restaurar y eliminar un evento (spec 030): solo el id del evento, sin datos de personas. */
    public static final String EVENTO_ARCHIVADO = "EVENTO_ARCHIVADO";
    public static final String EVENTO_RESTAURADO = "EVENTO_RESTAURADO";
    public static final String EVENTO_ELIMINADO = "EVENTO_ELIMINADO";
    public static final String DIA_EVENTO_CAMBIADO = "DIA_EVENTO_CAMBIADO";
    /** Lo que contesta el bot, editado desde la consola (/bot). */
    public static final String BOT_MENU_ACTUALIZADO = "BOT_MENU_ACTUALIZADO";
    public static final String BOT_RESPUESTA_CREADA = "BOT_RESPUESTA_CREADA";
    public static final String BOT_RESPUESTA_ACTUALIZADA = "BOT_RESPUESTA_ACTUALIZADA";
    public static final String BOT_RESPUESTA_BORRADA = "BOT_RESPUESTA_BORRADA";
    public static final String BOT_RESPUESTAS_REORDENADAS = "BOT_RESPUESTAS_REORDENADAS";
    /** «Crear flujos sugeridos» en /bot: respuestas creadas como borrador, apagadas. */
    public static final String BOT_FLUJOS_SUGERIDOS = "BOT_FLUJOS_SUGERIDOS";
    /** Se encendió o apagó la respuesta con IA de un evento (V13). */
    public static final String BOT_RESPUESTA_IA = "BOT_RESPUESTA_IA";
    /**
     * Alguien del equipo escribió a una conversación desde /conversaciones. Se audita salga o no:
     * el motivo es el estado ({@code ENVIADO}, {@code RECHAZADO}…) y la entidad, la conversación.
     */
    public static final String MENSAJE_CONSOLA = "MENSAJE_CONSOLA";
    /** Un aviso de compra de Hotmart aplicado: el motivo es el estado nuevo de la compra (specs/009). */
    public static final String COMPRA_HOTMART = "COMPRA_HOTMART";
    /** Pago aprobado de un evento que no se pudo identificar (sin src y con un producto sin evento). */
    public static final String COMPRA_HOTMART_SIN_EVENTO = "COMPRA_HOTMART_SIN_EVENTO";
    /** Pago aprobado que no se pudo asociar a nadie (sin teléfono y con un correo que no está inscrito). */
    public static final String COMPRA_HOTMART_SIN_ASISTENTE = "COMPRA_HOTMART_SIN_ASISTENTE";
    /** Núcleo de pagos (specs/018): un aviso aplicado a una orden, con su resultado en {@code motivo}. */
    public static final String AVISO_PAGO = "AVISO_PAGO";
    /** Un aviso cuyo importe o moneda no coincide con la orden: no se pagó, hay que revisarlo. */
    public static final String PAGO_MONTO_DISTINTO = "PAGO_MONTO_DISTINTO";
    /** La persona eligió pagar con Yape o con un CIP (specs/022); el código de Yape nunca se anota. */
    /** Un pago que no hubo cupo para recibir y que la pasarela no devuelve por API: lo devuelve el equipo a mano (specs/023). */
    public static final String DEVOLUCION_PARA_EL_EQUIPO = "DEVOLUCION_PARA_EL_EQUIPO";
    /** Un pago aplicado cuya entrada no se pudo activar: alguien del equipo tiene que mirarlo. */
    public static final String ENTREGA_RECHAZADA = "ENTREGA_RECHAZADA";
    /** La misma orden se cobró dos veces por dos caminos: se devuelve el segundo cobro (specs/023). */
    public static final String PAGO_DUPLICADO = "PAGO_DUPLICADO";
    public static final String PAGO_METODO_ELEGIDO = "PAGO_METODO_ELEGIDO";
    /** Yape no respondió a tiempo y no se sabe si cobró: lo revisa una persona. */
    public static final String PAGO_YAPE_INCIERTO = "PAGO_YAPE_INCIERTO";
    /** Se activó otra cuenta de cobro; la anterior quedó retirada. */
    public static final String CUENTA_COBRO_ACTIVADA = "CUENTA_COBRO_ACTIVADA";
    /** Un aviso de Hotmart que no es de compra, sin transacción o más viejo que el último aplicado. */
    public static final String AVISO_HOTMART_IGNORADO = "AVISO_HOTMART_IGNORADO";

    // Campañas (specs/001-campanas-landing-html)
    public static final String CAMPANA_CREADA = "CAMPANA_CREADA";
    public static final String CAMPANA_EDITADA = "CAMPANA_EDITADA";
    public static final String CAMPANA_ARCHIVADA = "CAMPANA_ARCHIVADA";
    /** «Ejecutar con una persona del recorrido» (spec 039, R4): el panel mandó un flujo de verdad a una persona. */
    public static final String FLUJO_EJECUTADO = "FLUJO_EJECUTADO";
    public static final String CAMPANA_RUTA_ACTIVADA = "CAMPANA_RUTA_ACTIVADA";
    public static final String CAMPANA_RUTA_DESACTIVADA = "CAMPANA_RUTA_DESACTIVADA";
    public static final String CAMPANA_RUTA_COPIADA = "CAMPANA_RUTA_COPIADA";
    public static final String VARIANTE_CREADA = "VARIANTE_CREADA";
    public static final String VARIANTE_EDITADA = "VARIANTE_EDITADA";
    public static final String VARIANTE_DUPLICADA = "VARIANTE_DUPLICADA";
    public static final String VARIANTE_ARCHIVADA = "VARIANTE_ARCHIVADA";
    /** «Arreglar» en la revisión: textos cambiados en el HTML y versión nueva. */
    public static final String VARIANTE_ARREGLADA = "VARIANTE_ARREGLADA";
    public static final String VARIANTE_VERSION_SUBIDA = "VARIANTE_VERSION_SUBIDA";
    public static final String VARIANTE_MAPEO_CONFIRMADO = "VARIANTE_MAPEO_CONFIRMADO";
    public static final String VARIANTE_APROBADA = "VARIANTE_APROBADA";
    public static final String VARIANTE_APROBADA_SIN_IA = "VARIANTE_APROBADA_SIN_IA";
    public static final String VARIANTE_HTML_DESCARGADO = "VARIANTE_HTML_DESCARGADO";
    /** La medición de una landing subida (specs/025): Pixel, prefijo y etapas. */
    public static final String VARIANTE_MEDICION_GUARDADA = "VARIANTE_MEDICION_GUARDADA";
    /** Landings por pasos (specs/033): la dirección del paso 4 de una landing subida. */
    public static final String VARIANTE_DIRECCION_GUARDADA = "VARIANTE_DIRECCION_GUARDADA";
    /** Se pidió el enlace con la marca de prueba del paso 6. */
    public static final String VARIANTE_PRUEBA_PEDIDA = "VARIANTE_PRUEBA_PEDIDA";
    /** Llegó una inscripción de prueba: no creó a nadie ni mandó nada. */
    public static final String VARIANTE_PRUEBA_RECIBIDA = "VARIANTE_PRUEBA_RECIBIDA";
    /** Llegó un registro con una marca de prueba vencida o de otra landing: se procesó como uno normal. */
    public static final String VARIANTE_PRUEBA_NO_VALIDA = "VARIANTE_PRUEBA_NO_VALIDA";
    /** Una comprobación del paso 6 quedó en verde (cuál y cómo, en el detalle). */
    public static final String VARIANTE_COMPROBADA = "VARIANTE_COMPROBADA";
    /** Las tres comprobaciones en verde: la landing quedó Publicada. */
    public static final String VARIANTE_PUBLICADA = "VARIANTE_PUBLICADA";
    public static final String HALLAZGO_DESCARTADO = "HALLAZGO_DESCARTADO";
    public static final String CAMPANA_ATRIBUIDA = "CAMPANA_ATRIBUIDA";

    // Plantillas de WhatsApp creadas desde la consola (V19)
    public static final String PLANTILLA_CREADA = "PLANTILLA_CREADA";
    /** Meta aprobó, rechazó, pausó o desactivó una plantilla (webhook o sincronización). */
    public static final String PLANTILLA_ESTADO_CAMBIADO = "PLANTILLA_ESTADO_CAMBIADO";
    /** Se eligió otra plantilla para un paso del flujo de un evento. */
    public static final String EVENTO_PLANTILLAS_ELEGIDAS = "EVENTO_PLANTILLAS_ELEGIDAS";

    // Flyers de campaña (specs/003-flyers-de-campana)
    /** Versión nueva escrita por la IA. */
    public static final String FLYER_GENERADO = "FLYER_GENERADO";
    /** Versión nueva escrita o corregida a mano. */
    public static final String FLYER_CORREGIDO = "FLYER_CORREGIDO";
    /** Versión nueva con el mismo texto que otra, en otro diseño (specs/005, FR-108). */
    public static final String FLYER_DISENO = "FLYER_DISENO";
    /**
     * Un guardado de la maquetación de una versión en un formato que cambia algo, o su restablecimiento
     * (specs/005, FR-126). La versión no cambia: es la misma fila de {@code flyer_maquetacion}.
     */
    public static final String FLYER_MAQUETACION = "FLYER_MAQUETACION";
    /** «Sirve» o «no sirve», con su motivo. */
    public static final String FLYER_VALORADO = "FLYER_VALORADO";
    public static final String FLYER_EN_USO = "FLYER_EN_USO";
    /** Se eligieron los días que anuncia el flyer, o se volvió a todos. */
    public static final String FLYER_DIAS = "FLYER_DIAS";
    /** Se puso, cambió o quitó el nombre de quien da la sesión. */
    public static final String FLYER_PONENTE = "FLYER_PONENTE";
    /** El rol de quien da la sesión, los cupos y la modalidad del diseño dorado (specs/003, T057). */
    public static final String FLYER_DETALLES = "FLYER_DETALLES";
    /** Un mensaje del chat con el agente y lo que hizo con él: cambio, respuesta o «no se puede» (T065). */
    public static final String FLYER_CHAT = "FLYER_CHAT";
    public static final String FLYER_FOTO = "FLYER_FOTO";
    public static final String FLYER_FOTO_ENCUADRE = "FLYER_FOTO_ENCUADRE";
    /** Fondo sintético pedido a la IA de imágenes. */
    public static final String FLYER_FONDO = "FLYER_FONDO";
    public static final String FLYER_FONDO_QUITADO = "FLYER_FONDO_QUITADO";
    /** Se eligió la imagen que usa el flyer: «Foto subida» o «Imagen con IA» (specs/005, FR-130). */
    public static final String FLYER_IMAGEN = "FLYER_IMAGEN";
    public static final String FLYER_HALLAZGO_DESCARTADO = "FLYER_HALLAZGO_DESCARTADO";
    public static final String FLYER_DESCARGADO = "FLYER_DESCARGADO";

    // TikTok en Redes sociales (specs/007, research R14). Entidad TIKTOK_CONEXION, con el id de la conexión.
    /** Alguien conectó (o volvió a conectar) la cuenta de TikTok desde la consola: {@code consola:<staffUsuario>}. */
    public static final String TIKTOK_CONECTADA = "TIKTOK_CONECTADA";
    /** Alguien desconectó la cuenta de TikTok: los permisos se borraron (FR-006). */
    public static final String TIKTOK_DESCONECTADA = "TIKTOK_DESCONECTADA";
    /** TikTok rechazó la renovación o el permiso no se pudo descifrar: el actor es {@code sistema}. */
    public static final String TIKTOK_RECONECTAR = "TIKTOK_RECONECTAR";

    // Grupos de WhatsApp por zona (specs/013-grupos-whatsapp). Entidad GRUPO_WHATSAPP; las asignaciones, CAMPANA o EVENTO.
    public static final String GRUPO_CREADO = "GRUPO_CREADO";
    public static final String GRUPO_CAMBIADO = "GRUPO_CAMBIADO";
    public static final String GRUPO_DESACTIVADO = "GRUPO_DESACTIVADO";
    public static final String GRUPO_REACTIVADO = "GRUPO_REACTIVADO";
    public static final String GRUPO_BORRADO = "GRUPO_BORRADO";
    /** Se eligió, cambió o quitó el grupo de una campaña o de un evento; el motivo guarda el grupo. */
    public static final String GRUPO_ASIGNADO = "GRUPO_ASIGNADO";

    // Automatizaciones de redes (specs/014-redes-automatizaciones). Entidades RED_CUENTA, RED_REGLA y CONTACTO_RED.
    public static final String RED_CUENTA_CONECTADA = "RED_CUENTA_CONECTADA";
    public static final String RED_CUENTA_PAUSADA = "RED_CUENTA_PAUSADA";
    public static final String RED_CUENTA_REANUDADA = "RED_CUENTA_REANUDADA";
    public static final String RED_CUENTA_DESCONECTADA = "RED_CUENTA_DESCONECTADA";
    /** El token venció o Meta lo rechazó (190/10/200): el actor es {@code sistema}. */
    public static final String RED_CUENTA_RECONEXION = "RED_CUENTA_RECONEXION";
    public static final String RED_CUENTA_LIMITES = "RED_CUENTA_LIMITES";
    /** Se eligió o cambió «qué hace» la cuenta (specs/016); el detalle lleva el tipo antes y después y la campaña. */
    public static final String RED_CUENTA_PROPOSITO = "RED_CUENTA_PROPOSITO";
    /** Se pidió traer las conversaciones recientes de la cuenta (solo lectura; el detalle lleva solo conteos). */
    public static final String RED_CUENTA_HISTORIAL = "RED_CUENTA_HISTORIAL";
    public static final String RED_REGLA_CREADA = "RED_REGLA_CREADA";
    public static final String RED_REGLA_CAMBIADA = "RED_REGLA_CAMBIADA";
    public static final String RED_REGLA_ACTIVADA = "RED_REGLA_ACTIVADA";
    public static final String RED_REGLA_DESACTIVADA = "RED_REGLA_DESACTIVADA";
    public static final String RED_REGLA_BORRADA = "RED_REGLA_BORRADA";
    public static final String RED_VINCULO_CREADO = "RED_VINCULO_CREADO";
    public static final String RED_VINCULO_REVOCADO = "RED_VINCULO_REVOCADO";
    public static final String RED_CONTACTO_UNIDO = "RED_CONTACTO_UNIDO";
    public static final String RED_CONTACTO_UNION_DESHECHA = "RED_CONTACTO_UNION_DESHECHA";

    // Varios números de WhatsApp (specs/025-varios-numeros-whatsapp). Ninguna lleva tokens.
    /** Se conectó un número con el registro integrado de Meta; el detalle lleva cuenta_id y numero_visible. */
    public static final String NUMERO_WHATSAPP_CONECTADO = "NUMERO_WHATSAPP_CONECTADO";
    /** Se editó o se pausó un número; el detalle lleva cuenta_id, los campos cambiados y el estado. */
    public static final String NUMERO_WHATSAPP_ACTUALIZADO = "NUMERO_WHATSAPP_ACTUALIZADO";
    /** Se cambiaron los números que atienden un evento; el detalle lleva evento_id, antes y despues. */
    public static final String EVENTO_NUMEROS_CAMBIADOS = "EVENTO_NUMEROS_CAMBIADOS";

    // Interesados de la landing (specs/026-interesados-landing). Ninguna lleva el celular en claro: solo su huella.
    /** Alguien dejó o actualizó sus datos en la landing con la casilla marcada; el detalle lleva evento, etapa y consentimiento. */
    public static final String INTERESADO_GUARDADO = "INTERESADO_GUARDADO";
    /** La persona desmarcó la casilla (o cambió de celular): lo suyo que nunca se ofreció queda retirado. */
    public static final String INTERESADO_RETIRADO = "INTERESADO_RETIRADO";
    /** Se le pidió al bot un mensaje de interés; el detalle lleva el mensaje, la cuenta y los eventos. */
    public static final String INTERESADO_MENSAJE_PEDIDO = "INTERESADO_MENSAJE_PEDIDO";
    /** El bot contestó la petición (plantilla, mensaje normal, omitido, suprimido o rechazado). */
    public static final String INTERESADO_MENSAJE_RESUELTO = "INTERESADO_MENSAJE_RESUELTO";
    /** Un interesado salió del camino sin mensaje: inscrito, suprimido, vencido o descartado; el motivo dice cuál. */
    public static final String INTERESADO_CERRADO = "INTERESADO_CERRADO";
    /** La persona contestó al mensaje de interés («Sí» o «Ahora no»), informado por el bot. */
    public static final String INTERESADO_RESPUESTA = "INTERESADO_RESPUESTA";
    /** Agentes (specs/028): cada paso de un reporte con IA. Nunca llevan datos personales ni el texto del reporte. */
    public static final String AGENTE_TAREA_CREADA = "AGENTE_TAREA_CREADA";
    public static final String AGENTE_PROPUESTA = "AGENTE_PROPUESTA";
    public static final String AGENTE_VALIDACION = "AGENTE_VALIDACION";
    public static final String AGENTE_DECISION = "AGENTE_DECISION";
    // Propuestas de mejora por marca (specs/032): la bandeja, la tarea del equipo y la medición.
    public static final String AGENTE_MEJORA_PROPUESTA = "AGENTE_MEJORA_PROPUESTA";
    public static final String AGENTE_MEJORA_DECISION = "AGENTE_MEJORA_DECISION";
    public static final String AGENTE_MEJORA_RESULTADO = "AGENTE_MEJORA_RESULTADO";
    /**
     * Calificación y Seguimiento (specs/031): el puntaje con su desglose, la lectura con IA, el Validador, la decisión de la
     * persona y el envío. La entidad es el interesado; nunca llevan el teléfono, el nombre ni el texto de la conversación.
     */
    public static final String SEGUIMIENTO_CALIFICADO = "SEGUIMIENTO_CALIFICADO";
    public static final String SEGUIMIENTO_LECTURA = "SEGUIMIENTO_LECTURA";
    public static final String SEGUIMIENTO_VALIDACION = "SEGUIMIENTO_VALIDACION";
    public static final String SEGUIMIENTO_TOMADO = "SEGUIMIENTO_TOMADO";
    public static final String SEGUIMIENTO_SOLTADO = "SEGUIMIENTO_SOLTADO";
    public static final String SEGUIMIENTO_COMENTARIO = "SEGUIMIENTO_COMENTARIO";
    public static final String SEGUIMIENTO_DECISION = "SEGUIMIENTO_DECISION";
    public static final String SEGUIMIENTO_ENVIO = "SEGUIMIENTO_ENVIO";
    public static final String SEGUIMIENTO_RESULTADO = "SEGUIMIENTO_RESULTADO";
    /** Marcas y cuentas de Meta (spec 029). El detalle nunca lleva datos de personas ni claves. */
    public static final String MARCA_CREADA = "MARCA_CREADA";
    public static final String MARCA_ACTUALIZADA = "MARCA_ACTUALIZADA";
    public static final String MARCA_ARCHIVADA = "MARCA_ARCHIVADA";
    public static final String MARCA_RESTAURADA = "MARCA_RESTAURADA";
    public static final String MARCA_LOGO_ACTUALIZADO = "MARCA_LOGO_ACTUALIZADO";
    public static final String CUENTA_META_ASIGNADA = "CUENTA_META_ASIGNADA";
    public static final String CUENTAS_META_SINCRONIZADAS = "CUENTAS_META_SINCRONIZADAS";
    /** Biblioteca de material, agendas, citas y clientes por marca (spec 040). El detalle nunca lleva teléfonos completos. */
    public static final String MATERIAL_CREADO = "MATERIAL_CREADO";
    public static final String MATERIAL_ACTUALIZADO = "MATERIAL_ACTUALIZADO";
    public static final String MATERIAL_ARCHIVO_CAMBIADO = "MATERIAL_ARCHIVO_CAMBIADO";
    public static final String MATERIAL_DESACTIVADO = "MATERIAL_DESACTIVADO";
    public static final String MATERIAL_ACTIVADO = "MATERIAL_ACTIVADO";
    public static final String BIBLIOTECA_AJUSTES_ACTUALIZADOS = "BIBLIOTECA_AJUSTES_ACTUALIZADOS";
    public static final String AGENDA_CREADA = "AGENDA_CREADA";
    public static final String AGENDA_ACTUALIZADA = "AGENDA_ACTUALIZADA";
    public static final String AGENDA_ACTIVADA = "AGENDA_ACTIVADA";
    public static final String AGENDA_ARCHIVADA = "AGENDA_ARCHIVADA";
    public static final String AGENDA_HORARIOS_CAMBIADOS = "AGENDA_HORARIOS_CAMBIADOS";
    public static final String AGENDA_BLOQUEO_AGREGADO = "AGENDA_BLOQUEO_AGREGADO";
    public static final String AGENDA_BLOQUEO_QUITADO = "AGENDA_BLOQUEO_QUITADO";
    public static final String CITA_AGENDADA = "CITA_AGENDADA";
    public static final String CITA_REAGENDADA = "CITA_REAGENDADA";
    public static final String CITA_CANCELADA = "CITA_CANCELADA";
    public static final String CITA_ASISTENCIA = "CITA_ASISTENCIA";
    public static final String CLIENTE_PUESTO = "CLIENTE_PUESTO";
    public static final String CLIENTE_QUITADO = "CLIENTE_QUITADO";
    public static final String CLIENTES_IMPORTADOS = "CLIENTES_IMPORTADOS";
    /** Difusión con plantilla (spec 046). El detalle solo lleva conteos, nunca teléfonos. */
    public static final String LISTA_IMPORTADA = "LISTA_IMPORTADA";
    public static final String DIFUSION_CREADA = "DIFUSION_CREADA";
    public static final String MARCA_MENSAJE_CLIENTE_ACTUALIZADO = "MARCA_MENSAJE_CLIENTE_ACTUALIZADO";
    /** Agente con IA por marca (spec 041). El detalle nunca lleva el texto de las instrucciones, ni teléfonos, ni lo que la persona dijo. */
    public static final String AGENTE_VERSION_CREADA = "AGENTE_VERSION_CREADA";
    public static final String AGENTE_VERSION_RESTAURADA = "AGENTE_VERSION_RESTAURADA";
    public static final String AGENTE_DOCUMENTO_CREADO = "AGENTE_DOCUMENTO_CREADO";
    public static final String AGENTE_DOCUMENTO_ACTUALIZADO = "AGENTE_DOCUMENTO_ACTUALIZADO";
    public static final String AGENTE_DOCUMENTO_DESACTIVADO = "AGENTE_DOCUMENTO_DESACTIVADO";
    public static final String AGENTE_DOCUMENTO_RESTAURADO = "AGENTE_DOCUMENTO_RESTAURADO";
    // Coach (spec 043): quién aprobó, descartó o revirtió un cambio; sin el texto del cambio.
    public static final String COACH_CAMBIO_APLICADO = "COACH_CAMBIO_APLICADO";
    public static final String COACH_CAMBIO_DESCARTADO = "COACH_CAMBIO_DESCARTADO";
    public static final String COACH_CAMBIO_REVERTIDO = "COACH_CAMBIO_REVERTIDO";
    public static final String COACH_INTERRUPTORES = "COACH_INTERRUPTORES";
    public static final String TABLERO_GASTO_CARGADO = "TABLERO_GASTO_CARGADO";
    public static final String AGENTE_NUMERO_ENCENDIDO = "AGENTE_NUMERO_ENCENDIDO";
    public static final String AGENTE_NUMERO_APAGADO = "AGENTE_NUMERO_APAGADO";
    public static final String AGENTE_NUMERO_AJUSTADO = "AGENTE_NUMERO_AJUSTADO";
    /** Spec 042: quién avisa y cuándo cuando un pase a humano queda sin atender (sin teléfonos en el detalle). */
    public static final String ESCALAMIENTO_GUARDADO = "ESCALAMIENTO_GUARDADO";
    /** Spec 042: un pago validado a mano desde la consola, cuando la pasarela aún no está activa (A-08); el actor es quien validó. */
    public static final String PAGO_VALIDADO_MANUAL = "PAGO_VALIDADO_MANUAL";
    /** Spec 042: un pago validado desde la consola y confirmado con la pasarela (A-07); el actor es quien validó. */
    public static final String PAGO_VALIDADO_CON_PASARELA = "PAGO_VALIDADO_CON_PASARELA";
    /** Spec 042: la pasarela no confirmó el pago de la captura: la orden se anuló y el cupo se liberó (A-07). */
    public static final String PAGO_NO_CONFIRMADO = "PAGO_NO_CONFIRMADO";
    public static final String PAGO_CAPTURA_RECHAZADA = "PAGO_CAPTURA_RECHAZADA";

    /** Spec 044: calendario de grupos, administradoras, lecciones y testimonios (sin teléfonos ni textos de personas en el detalle). */
    public static final String PUBLICACION_GRUPO_CREADA = "PUBLICACION_GRUPO_CREADA";
    public static final String PUBLICACION_GRUPO_CAMBIADA = "PUBLICACION_GRUPO_CAMBIADA";
    public static final String PUBLICACION_GRUPO_CANCELADA = "PUBLICACION_GRUPO_CANCELADA";
    public static final String ADMINISTRADORES_GRUPO_FIJADOS = "ADMINISTRADORES_GRUPO_FIJADOS";
    public static final String PUBLICADOR_CAMBIADO = "PUBLICADOR_CAMBIADO";
    public static final String LECCION_CREADA = "LECCION_CREADA";
    public static final String LECCION_CAMBIADA = "LECCION_CAMBIADA";
    public static final String LECCION_QUITADA = "LECCION_QUITADA";
    public static final String LECCIONES_CAMBIADAS = "LECCIONES_CAMBIADAS";
    public static final String TESTIMONIO_REGISTRADO = "TESTIMONIO_REGISTRADO";
    public static final String TESTIMONIO_PERMISO_OTORGADO = "TESTIMONIO_PERMISO_OTORGADO";
    public static final String TESTIMONIO_REVOCADO = "TESTIMONIO_REVOCADO";
    public static final String TESTIMONIO_TRANSCRIPCION = "TESTIMONIO_TRANSCRIPCION";
    public static final String TESTIMONIO_ARCHIVO_BORRADO = "TESTIMONIO_ARCHIVO_BORRADO";
    public static final String TESTIMONIOS_MARCA_CAMBIADO = "TESTIMONIOS_MARCA_CAMBIADO";

    private Acciones() {
    }
}
