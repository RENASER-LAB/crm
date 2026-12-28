package com.renaser.crm.renaser_crm;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base de las pruebas de integración: H2 en modo PostgreSQL con el <b>mismo</b>
 * {@code V1__schema.sql} aplicado por Flyway, así que cada build verifica también el esquema.
 *
 * <p>Se limpia por {@code delete} en orden de dependencias en vez de {@code @Transactional}: parte
 * del código (auditoría de rechazos, inserción del escaneo) usa {@code REQUIRES_NEW} y un rollback
 * de test no lo desharía.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
public abstract class PruebaDeIntegracion {

    @DynamicPropertySource
    static void baseAislada(DynamicPropertyRegistry registro) {
        com.renaser.crm.renaser_crm.integracion.BaseAislada.configurar(registro);
    }

    /** Orden de borrado: hijos antes que padres. */
    private static final List<String> TABLAS = List.of(
            // Archivos del chat (V80, spec 053): no cuelga de nada.
            "chat_archivo",
            // Los stickers del equipo (V81, spec 055): tampoco.
            "sticker",
            // Análisis de contenido (V79, spec 050): no cuelga de nada fuera de sí mismo.
            "analisis_explicacion", "analisis_foto_publicacion", "analisis_foto_cuenta", "analisis_publicacion",
            "analisis_cuenta", "analisis_lectura",
            // Grupos, clases y testimonios (V75, spec 044): cuelgan de la campaña, del grupo, del material, del asistente y de la marca.
            "leccion_avance", "leccion_pendiente", "leccion", "testimonio", "publicacion_grupo", "plantilla_publicacion_grupo", "grupo_whatsapp_admin",
            // Aprendizaje (V74, spec 043): cuelgan de la marca, de la campaña, de la variante, de la cuenta de anuncios y de los documentos.
            "anuncio_gasto", "experimento_envio", "experimento", "coach_cambio", "coach_informe", "coach_marca", "conocimiento_doc_version",
            // Agentes (V56): la decisión y la validación apuntan a la propuesta; esta, a la tarea y a su contexto.
            // Marcas (V58): las cuentas apuntan a la marca; red_cuenta se vacía más abajo, antes que «marca».
            // Material, agendas, citas y clientes (V70, spec 040): cuelgan de la marca.
            "cita_aviso", "cita", "agenda_bloqueo", "agenda_tramo", "agenda", "cliente_sync", "cliente_marca",
            "material", "biblioteca_ajuste",
            // Agente con IA (V72, spec 041): versiones, documentos y calificaciones cuelgan de la marca.
            "lead_calificacion", "conocimiento_doc", "marca_agente_version",
            // Escalamiento de alertas (V73, spec 042): cuelga de la marca.
            "escalamiento_responsable", "escalamiento_regla",
            "cuenta_anuncios", "cuenta_marca",
            "agente_resultado", "agente_mejora",
            "agente_decision", "agente_validacion", "agente_propuesta", "agente_contexto", "agente_tarea",
            // Interesados de la landing (V54): apuntan a evento y a su mensaje.
            // Seguimiento (V63): apuntan al interesado y a la marca.
            "seguimiento_resultado", "seguimiento_lectura", "seguimiento_comentario", "seguimiento_caso", "seguimiento_puntaje",
            "interes_respuesta_evento", "interesado_landing", "interes_mensaje",
            // Bienvenida (V46): el paso apunta a su bienvenida.
            "bienvenida_paso", "bienvenida",
            // Núcleo de pagos (V45): el aviso apunta a la orden; la orden, a asistente, campaña, evento y cuenta.
            "devolucion", "aviso_pago", "orden_pago", "cuenta_cobro",
            // Cupos (V50): apuntan a campaña y asistente.
            "cupo", "lista_espera",
            // Pagos con Hotmart (V34): la compra apunta a asistente y evento; el producto, a evento.
            "compra_hotmart", "hotmart_producto", "hotmart_aviso",
            "conversacion_operacion", "conversacion_vinculo", "conversacion_contacto", "conversacion_cerrojo",
            // V28: observaciones, datos de contacto, feed de publicaciones y proyecciones del bot.
            "conversacion_observacion", "conversacion_dato_contacto", "conversacion_publicacion",
            // V31: atribuciones de campaña informadas por el servicio de conversación.
            "conversacion_atribucion",
            // V32: respuestas de WhatsApp Flows informadas por el servicio de conversación.
            "conversacion_flujo",
            "conversacion_proyeccion_evento", "conversacion_proyeccion",
            // Flyers (V21, V22 y V24): apuntan a campana. El flyer apunta a su versión en uso, la versión
            // corregida a la que corrige y los mensajes del chat a sus versiones: se sueltan esas
            // referencias antes de borrar (ver limpiarBase). La maquetación apunta a su versión.
            "uso_ia", "flyer_hallazgo", "flyer_mensaje", "flyer", "flyer_maquetacion", "flyer_version",
            // Redes sociales (specs/006 y 008): idea_contenido apunta a campana y a evento.
            "idea_contenido", "redes_copia", "redes_copia_detalle",
            // TikTok (specs/007, V33): la foto de un vídeo apunta a su vídeo.
            "redes_tiktok_foto_video", "redes_tiktok_video", "redes_tiktok_foto_cuenta", "redes_tiktok_conexion",
            // Automatizaciones de redes (V40): apuntan a campana y entre sí; van antes que campana y después de
            // todo lo que las use (el contacto apunta a la regla y a la cuenta; la regla, a la cuenta).
            "contacto_red", "red_embudo_dia", "red_interaccion_resumen", "red_regla_variacion", "red_regla",
            // (red_cuenta y marca se vacían más abajo: la variante apunta a la cuenta y el evento, a la marca, V59.)
            // Consola única (V37): el borrador con IA apunta a campana y a su variante.
            "borrador_ia", "alta_idempotencia",
            // Campañas (V17): antes que asistente, dia_evento y evento; bot_respuesta apunta a campana.
            // Medición en Meta y en el CRM (V51): apuntan a la variante; los conteos de Meta no apuntan a nada.
            "campana_prueba_recibida", "campana_marca_prueba", "campana_paso", "campana_medicion", "campana_publicada", "meta_pixel_conteo", "meta_pixel_lectura",
            "campana_atribucion", "campana_etapa", "campana_hallazgo", "campana_revision", "campana_version",
            "bot_respuesta", "campana_variante", "red_cuenta_proposito", "red_cuenta", "campana_dia", "campana",
            "interesado", "bot_recorrido", "bot_sin_coincidencia", "escaneo", "ticket_checkin", "feedback", "inscripcion_dia", "consentimiento",
            "envio_programado", "asistente", "dia_evento", "evento_info", "inscripcion_chat",
            // Varios números de WhatsApp (V53): cuelgan del evento.
            "evento_numero",
            // Invitaciones a eventos (V66): apuntan al evento.
            "invitacion",
            // Difusión con plantilla (V78): el envío apunta a la difusión; la persona, a la lista; ambas, a la marca.
            "difusion_envio", "difusion", "persona_importada", "lista_importada",
            "bot_menu", "bot_estado", "evento", "marca", "supresion_global",
            // Grupos de WhatsApp (V39): campana y evento los apuntan; van después de ellos.
            "grupo_whatsapp",
            "auditoria", "ventana_servicio", "mensaje", "conversacion", "whatsapp_inbox",
            "whatsapp_outbox", "contacto_etiqueta", "contacto_nota", "oportunidad_etapa",
            "plantilla_whatsapp",
            // V19 copia ahí los cambios de estado: sin vaciarla, una prueba aprueba plantillas para la siguiente.
            "plantilla");

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected EventoRepository eventos;

    @Autowired
    protected DiaEventoRepository dias;

    @Autowired
    protected Clock reloj;

    @Autowired
    protected ZoneId zona;

    @BeforeEach
    void limpiarBase() {
        // Una versión corregida apunta a la que corrige: sin soltar ese enlace, borrarlas todas de
        // una vez puede tropezar con el orden en que la base revisa la clave ajena.
        jdbc.sql("update crm.flyer_version set version_base_id = null").update();
        // Igual con la respuesta del agente, que apunta al mensaje al que contesta (V22).
        jdbc.sql("delete from crm.flyer_mensaje where autor = 'AGENTE'").update();
        // El cerebro de una marca (V68) apunta a ella: se quitan sus preguntas antes de vaciar «marca». Las generales no se tocan.
        jdbc.sql("delete from crm.conocimiento_faq where marca_id is not null").update();
        TABLAS.forEach(tabla -> jdbc.sql("delete from crm." + tabla).update());
        sembrarMarcas();
    }

    /**
     * Las cuatro marcas de V58: todo evento es de una marca (V59) y por defecto de Paraíso Renaser, así que sin ellas
     * ningún evento se podría crear. Se vuelven a poner porque la limpieza las borra con el resto.
     */
    private void sembrarMarcas() {
        String[][] marcas = {
                {"0192a000-0000-7000-8000-000000000001", "Paraíso Renaser", "paraiso-renaser", "PR", "#0f766e"},
                {"0192a000-0000-7000-8000-000000000002", "Escuela Renaser", "escuela-renaser", "ER", "#1d4ed8"},
                {"0192a000-0000-7000-8000-000000000003", "Renaser Consulting", "renaser-consulting", "RC", "#7c3aed"},
                {"0192a000-0000-7000-8000-000000000004", "Kelin Merma", "kelin-merma", "KM", "#be185d"}};
        java.sql.Timestamp ahora = java.sql.Timestamp.from(java.time.Instant.now());
        for (String[] m : marcas) {
            jdbc.sql("insert into crm.marca (id, nombre, slug, iniciales, color, creada_en, actualizada_en)"
                    + " values (?, ?, ?, ?, ?, ?, ?)")
                    .params(UUID.fromString(m[0]), m[1], m[2], m[3], m[4], ahora, ahora).update();
        }
    }

    protected Evento crearEvento(String slug, int cierreRegistroMin, int topeMensajesDia) {
        return eventos.save(new Evento(UUID.randomUUID(), slug, "Evento " + slug, "Sede",
                -16.4, -71.5, cierreRegistroMin, topeMensajesDia, zona.getId(), reloj.instant()));
    }

    protected DiaEvento crearDia(Evento evento, LocalDate fecha, LocalTime inicio, LocalTime fin) {
        return dias.save(new DiaEvento(UUID.randomUUID(), evento.getId(), fecha, inicio, fin));
    }

    /** Un día que empieza dentro de dos días: el registro está abierto. */
    protected DiaEvento crearDiaFuturo(Evento evento) {
        return crearDia(evento, LocalDate.now(zona).plusDays(2), LocalTime.of(9, 0),
                LocalTime.of(18, 0));
    }
}
