package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Archivar, restaurar y eliminar eventos (spec 030), con un evento gratuito y uno de pago: lo que desaparece, lo que se
 * conserva, lo que se bloquea y lo que se borra de verdad.
 */
class EventosArchivarEliminarIT extends PruebaDeIntegracion {

    private static final String EDICION = """
            {"nombre":"%s","publicado":true,
             "mensajeria":{"recordatoriosMin":[1440,120],"qrMin":1440,"encuestaPostMin":120,"topeMensajesDia":4,"cierreRegistroMin":15},
             "info":[]}""";

    @Autowired
    private AsistenteRepository asistentes;

    // ------------------------------------------------------------------ archivar y restaurar

    @Test
    @DisplayName("archivar y restaurar un evento gratuito")
    void archivarYRestaurarGratuito() throws Exception {
        archivarYRestaurar("taller-gratis", false);
    }

    @Test
    @DisplayName("archivar y restaurar un evento de pago")
    void archivarYRestaurarDePago() throws Exception {
        archivarYRestaurar("taller-de-pago", true);
    }

    private void archivarYRestaurar(String slug, boolean dePago) throws Exception {
        Evento evento = eventoConDia(slug, dePago);
        String id = evento.getId().toString();
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro(slug, "+51999111222")))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/eventos")).andExpect(jsonPath("$[*].slug", hasItem(slug)));

        mvc.perform(post("/api/admin/eventos/" + id + "/archivar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivado").value(true));

        // Desaparece del público y de la lista por defecto; aparece en «Archivados».
        mvc.perform(get("/api/eventos")).andExpect(jsonPath("$[*].slug", not(hasItem(slug))));
        mvc.perform(get("/api/admin/eventos")).andExpect(jsonPath("$[*].slug", not(hasItem(slug))));
        mvc.perform(get("/api/admin/eventos?archivados=true"))
                .andExpect(jsonPath("$[*].slug", hasItem(slug)))
                .andExpect(jsonPath("$[?(@.slug=='" + slug + "')].archivado").value(true));

        // No admite inscripciones nuevas: el mismo error que un registro cerrado.
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro(slug, "+51999333444")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REGISTRO_CERRADO"));

        // No se edita: ni el evento ni sus días.
        mvc.perform(put("/api/admin/eventos/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(EDICION.formatted("Otro nombre")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Está archivado: restáuralo para editarlo"));
        mvc.perform(post("/api/admin/eventos/" + id + "/dias").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fecha\":\"" + LocalDate.now().plusDays(9) + "\",\"inicio\":\"18:00\",\"fin\":\"20:00\"}"))
                .andExpect(status().isConflict());

        // Conserva todo: el asistente, su inscripción y el evento mismo siguen ahí; se puede ver su ficha.
        assertThat(asistentes.findByEventoId(evento.getId())).hasSize(1);
        assertThat(jdbc.sql("select count(*) from crm.inscripcion_dia").query(Long.class).single()).isEqualTo(1);
        mvc.perform(get("/api/admin/eventos/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.archivado").value(true));
        // Archivar otra vez no deja otra auditoría.
        mvc.perform(post("/api/admin/eventos/" + id + "/archivar")).andExpect(status().isOk());
        assertThat(auditorias("EVENTO_ARCHIVADO", evento.getId())).isEqualTo(1);

        mvc.perform(post("/api/admin/eventos/" + id + "/restaurar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivado").value(false))
                .andExpect(jsonPath("$.publicado").value(true));
        assertThat(auditorias("EVENTO_RESTAURADO", evento.getId())).isEqualTo(1);

        mvc.perform(get("/api/eventos")).andExpect(jsonPath("$[*].slug", hasItem(slug)));
        mvc.perform(get("/api/admin/eventos")).andExpect(jsonPath("$[*].slug", hasItem(slug)));
        mvc.perform(put("/api/admin/eventos/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(EDICION.formatted("Nombre nuevo")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Nombre nuevo"));
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro(slug, "+51999333444")))
                .andExpect(status().isCreated());
        assertThat(asistentes.findByEventoId(evento.getId())).hasSize(2);
    }

    @Test
    @DisplayName("un evento que no existe responde 404 al archivar, restaurar y eliminar")
    void noExiste() throws Exception {
        String id = UUID.randomUUID().toString();
        mvc.perform(post("/api/admin/eventos/" + id + "/archivar")).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/eventos/" + id + "/restaurar")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/admin/eventos/" + id)).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ eliminar

    @Test
    @DisplayName("eliminar un evento gratuito limpio borra el evento y lo suyo")
    void eliminarLimpioGratuito() throws Exception {
        eliminarLimpio("limpio-gratis", false);
    }

    @Test
    @DisplayName("eliminar un evento de pago limpio borra el evento y lo suyo")
    void eliminarLimpioDePago() throws Exception {
        eliminarLimpio("limpio-de-pago", true);
    }

    private void eliminarLimpio(String slug, boolean dePago) throws Exception {
        Evento evento = eventoConDia(slug, dePago);
        UUID id = evento.getId();
        jdbc.sql("insert into crm.evento_info (id, evento_id, tipo, texto, orden) values (?, ?, 'UBICACION', 'Av. Ejército 101', 0)")
                .params(UUID.randomUUID(), id).update();
        // Otro evento que no se toca.
        Evento otro = eventoConDia("se-queda", false);

        mvc.perform(delete("/api/admin/eventos/" + id)).andExpect(status().isNoContent());

        assertThat(cuenta("evento", "id", id)).isZero();
        assertThat(cuenta("dia_evento", "evento_id", id)).isZero();
        assertThat(cuenta("campana", "evento_id", id)).isZero();
        assertThat(cuenta("evento_info", "evento_id", id)).isZero();
        assertThat(jdbc.sql("select count(*) from crm.campana_dia cd where cd.campana_id not in (select id from crm.campana)")
                .query(Long.class).single()).isZero();
        mvc.perform(get("/api/admin/eventos/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/eventos")).andExpect(jsonPath("$[*].slug", not(hasItem(slug))));
        assertThat(auditorias("EVENTO_ELIMINADO", id)).isEqualTo(1);
        // Lo de otro evento sigue intacto.
        assertThat(cuenta("evento", "id", otro.getId())).isEqualTo(1);
        assertThat(cuenta("dia_evento", "evento_id", otro.getId())).isEqualTo(1);
        assertThat(cuenta("campana", "evento_id", otro.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("un evento archivado y limpio también se elimina")
    void eliminarArchivadoLimpio() throws Exception {
        Evento evento = eventoConDia("archivado-limpio", false);
        mvc.perform(post("/api/admin/eventos/" + evento.getId() + "/archivar")).andExpect(status().isOk());
        mvc.perform(delete("/api/admin/eventos/" + evento.getId())).andExpect(status().isNoContent());
        assertThat(cuenta("evento", "id", evento.getId())).isZero();
    }

    @Test
    @DisplayName("eliminar un evento gratuito con inscritos responde 409 con los conteos y no borra nada")
    void eliminarConInscritosGratuito() throws Exception {
        Evento evento = eventoConDia("con-inscritos", false);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro("con-inscritos", "+51999111222")))
                .andExpect(status().isCreated());

        mvc.perform(delete("/api/admin/eventos/" + evento.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("evento_con_datos"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Tiene 1 inscrito")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.endsWith("archívalo en vez de eliminarlo")))
                .andExpect(jsonPath("$.detalle.inscritos").value(1))
                .andExpect(jsonPath("$.detalle.pagos").value(0));

        assertNadaSeBorro(evento, 1);
    }

    @Test
    @DisplayName("eliminar un evento de pago con inscritos y pagos responde 409 con los conteos y no borra nada")
    void eliminarConInscritosYPagosDePago() throws Exception {
        Evento evento = eventoConDia("con-pagos", true);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro("con-pagos", "+51999111222")))
                .andExpect(status().isCreated());
        Asistente ana = asistentes.findByEventoId(evento.getId()).getFirst();
        ordenDePago(ana.getId(), evento.getId());

        mvc.perform(delete("/api/admin/eventos/" + evento.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("evento_con_datos"))
                .andExpect(jsonPath("$.message").value("Tiene 1 inscrito y 1 pago: archívalo en vez de eliminarlo"))
                .andExpect(jsonPath("$.detalle.inscritos").value(1))
                .andExpect(jsonPath("$.detalle.pagos").value(1));

        assertNadaSeBorro(evento, 1);
        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("un interesado de la landing también bloquea la eliminación")
    void eliminarConInteresados() throws Exception {
        Evento evento = eventoConDia("con-interesados", false);
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.interesado (id, telefono_normalizado, evento_clave, evento_id, origen, temperatura,"
                        + " primer_contacto, ultimo_contacto) values (?, '+51999000111', ?, ?, 'MENU', 'TIBIO', ?, ?)")
                .params(UUID.randomUUID(), UUID.randomUUID(), evento.getId(), ahora, ahora).update();

        mvc.perform(delete("/api/admin/eventos/" + evento.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detalle.interesados").value(1));
        assertNadaSeBorro(evento, 0);
    }

    private void assertNadaSeBorro(Evento evento, long esperados) {
        assertThat(cuenta("evento", "id", evento.getId())).isEqualTo(1);
        assertThat(cuenta("dia_evento", "evento_id", evento.getId())).isEqualTo(1);
        assertThat(cuenta("campana", "evento_id", evento.getId())).isEqualTo(1);
        assertThat(cuenta("asistente", "evento_id", evento.getId())).isEqualTo(esperados);
        assertThat(jdbc.sql("select count(*) from crm.inscripcion_dia").query(Long.class).single()).isEqualTo(esperados);
        assertThat(auditorias("EVENTO_ELIMINADO", evento.getId())).isZero();
    }

    // ------------------------------------------------------------------ ayudas

    /** Evento publicado con un día futuro y una campaña con sus días; de pago si se pide. */
    private Evento eventoConDia(String slug, boolean dePago) {
        Evento evento = crearEvento(slug, 15, 4);
        var dia = crearDia(evento, LocalDate.now().plusDays(5), LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID campana = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, ?, 'ACTIVA', false, 'prueba', ?, ?)
                """).params(campana, evento.getId(), dia.getId(), "Campaña " + slug, "c" + UUID.randomUUID().toString().substring(0, 6),
                ahora, ahora).update();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
        if (dePago) {
            jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM' where id = ?")
                    .params(new BigDecimal("30.00"), campana).update();
        }
        return evento;
    }

    private void ordenDePago(UUID asistenteId, UUID eventoId) {
        UUID cuenta = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.cuenta_cobro (id, proveedor, alias, referencia_credenciales, vigente_desde, vigente_hasta, unica_activa)
                values (?, 'simulador', 'Cuenta de prueba', 'ref', ?, ?, null)
                """).params(cuenta, ahora, ahora).update();
        UUID campana = jdbc.sql("select id from crm.campana where evento_id = ?").param(eventoId).query(UUID.class).single();
        jdbc.sql("""
                insert into crm.orden_pago (id, codigo, asistente_id, campana_id, evento_id, cuenta_cobro_id, proveedor, monto,
                    moneda, estado, clave_idempotencia, creada_en, vence_en, actualizada_en)
                values (?, ?, ?, ?, ?, ?, 'simulador', 30.00, 'PEN', 'PENDIENTE', ?, ?, ?, ?)
                """).params(UUID.randomUUID(), "COD" + UUID.randomUUID().toString().substring(0, 6), asistenteId, campana, eventoId,
                cuenta, UUID.randomUUID().toString(), ahora, Timestamp.from(Instant.now().plus(Duration.ofDays(1))), ahora).update();
    }

    private long cuenta(String tabla, String columna, UUID id) {
        return jdbc.sql("select count(*) from crm." + tabla + " where " + columna + " = ?").param(id).query(Long.class).single();
    }

    private long auditorias(String accion, UUID eventoId) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = ? and entidad_id = ?")
                .params(accion, eventoId).query(Long.class).single();
    }

    private static String registro(String slug, String telefono) {
        return """
                {"eventoSlug":"%s","nombre":"Ana Quispe","telefono":"%s",
                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                .formatted(slug, telefono);
    }
}
