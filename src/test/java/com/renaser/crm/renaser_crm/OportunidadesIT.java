package com.renaser.crm.renaser_crm;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.api.IndiceContactos;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * El pipeline de oportunidades se deriva solo: interés, estado del asistente y baja. Lo único que
 * se guarda es «Perdido» puesto a mano, y se puede deshacer.
 */
class OportunidadesIT extends PruebaDeContactos {

    private static final String BASE = "/api/admin/oportunidades";

    private static final String NUEVA = "+51922000001";
    private static final String TIBIA = "+51922000002";
    private static final String INSCRITA = "+51922000003";
    private static final String CONFIRMADA = "+51922000004";
    private static final String ASISTIO = "+51922000005";
    private static final String NO_VINO = "+51922000006";
    private static final String CANCELO = "+51922000007";
    private static final String DE_BAJA = "+51922000008";

    private Evento lima;
    private Evento arequipa;

    @BeforeEach
    void datos() {
        lima = crearEvento("lima-26", 15, 4);
        arequipa = crearEvento("arequipa-26", 15, 4);

        interesado(lima.getId(), NUEVA, null, "FRIO");
        interesado(lima.getId(), TIBIA, "Tania", "TIBIO");
        // Inscrita en Lima, y además interesada (caliente) en Arequipa: dos oportunidades.
        asistente(lima.getId(), "Inés", INSCRITA, "REGISTRADO");
        interesado(lima.getId(), INSCRITA, "Inés", "CALIENTE");
        interesado(arequipa.getId(), INSCRITA, "Inés", "CALIENTE");
        asistente(lima.getId(), "Cora", CONFIRMADA, "CONFIRMADO");
        asistente(lima.getId(), "Ada", ASISTIO, "RESPONDIO");
        asistente(lima.getId(), "Noe", NO_VINO, "NO_SHOW");
        asistente(lima.getId(), "Cami", CANCELO, "CANCELADO");
        // Solo escribió, caliente, y luego pidió la baja por teléfono.
        interesado(lima.getId(), DE_BAJA, "Bea", "CALIENTE");
        suprimir(DE_BAJA);
        // Escribió sin elegir evento: no entra en el tablero de ningún evento.
        interesado(null, "+51922000099", null, "FRIO");
    }

    @Test
    @DisplayName("cada persona cae en su columna, en orden, con los conteos")
    void derivacion() throws Exception {
        tablero(lima.getId())
                .andExpect(jsonPath("$.evento").value("Evento lima-26"))
                .andExpect(jsonPath("$.total").value(8))
                .andExpect(jsonPath("$.columnas[*].etapa").value(org.hamcrest.Matchers.contains(
                        "NUEVO", "INTERESADO", "INSCRITO", "CONFIRMADO", "ASISTIO", "CITA", "CLIENTE", "PERDIDO")))
                .andExpect(jsonPath("$.columnas[0].total").value(1))
                .andExpect(jsonPath("$.columnas[1].tarjetas[0].nombre").value("Tania"))
                .andExpect(jsonPath("$.columnas[2].tarjetas[0].nombre").value("Inés"))
                .andExpect(jsonPath("$.columnas[3].tarjetas[0].nombre").value("Cora"))
                .andExpect(jsonPath("$.columnas[4].tarjetas[0].nombre").value("Ada"))
                .andExpect(jsonPath("$.columnas[7].total").value(3))
                .andExpect(jsonPath("$.columnas[7].tarjetas[*].motivo")
                        .value(containsInAnyOrder("NO_SHOW", "CANCELADO", "BAJA")))
                .andExpect(jsonPath("$.columnas[7].tarjetas[*].manual")
                        .value(containsInAnyOrder(false, false, false)));
    }

    @Test
    @DisplayName("una persona en dos eventos tiene una oportunidad en cada uno, y avanzan por separado")
    void dosEventos() throws Exception {
        tablero(arequipa.getId())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.columnas[1].tarjetas[0].contactoId")
                        .value(IndiceContactos.idDe(INSCRITA).toString()));
        tablero(lima.getId()).andExpect(jsonPath("$.columnas[2].tarjetas", hasSize(1)));
    }

    @Test
    @DisplayName("«Perdido» a mano se guarda con su motivo, solo en ese evento, y «volver» lo deshace")
    void perdidoAManoYVolver() throws Exception {
        UUID ines = IndiceContactos.idDe(INSCRITA);
        mvc.perform(put(BASE + "/" + ines + "/eventos/" + arequipa.getId() + "/perdido")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Se mudó a Lima\",\"autor\":\"Mili\"}"))
                .andExpect(status().isNoContent());

        tablero(arequipa.getId())
                .andExpect(jsonPath("$.columnas[7].tarjetas[0].manual").value(true))
                .andExpect(jsonPath("$.columnas[7].tarjetas[0].motivo").value("A_MANO"))
                .andExpect(jsonPath("$.columnas[7].tarjetas[0].motivoTexto").value("Marcado a mano: Se mudó a Lima"));
        // En Lima sigue inscrita.
        tablero(lima.getId()).andExpect(jsonPath("$.columnas[2].tarjetas[0].nombre").value("Inés"));

        // Marcar dos veces no duplica; sin cuerpo también vale.
        mvc.perform(put(BASE + "/" + ines + "/eventos/" + arequipa.getId() + "/perdido"))
                .andExpect(status().isNoContent());
        tablero(arequipa.getId()).andExpect(jsonPath("$.columnas[7].total").value(1));

        mvc.perform(delete(BASE + "/" + ines + "/eventos/" + arequipa.getId() + "/perdido"))
                .andExpect(status().isNoContent());
        tablero(arequipa.getId())
                .andExpect(jsonPath("$.columnas[7].total").value(0))
                .andExpect(jsonPath("$.columnas[1].total").value(1));
    }

    @Test
    @DisplayName("no se inventan oportunidades: fuera del evento o evento inexistente es 404")
    void soloOportunidadesQueExisten() throws Exception {
        UUID cora = IndiceContactos.idDe(CONFIRMADA);
        mvc.perform(put(BASE + "/" + cora + "/eventos/" + arequipa.getId() + "/perdido"))
                .andExpect(status().isNotFound());
        mvc.perform(put(BASE + "/" + UUID.randomUUID() + "/eventos/" + lima.getId() + "/perdido"))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE).param("eventoId", UUID.randomUUID().toString())).andExpect(status().isNotFound());
        mvc.perform(get(BASE)).andExpect(status().isBadRequest());
        mvc.perform(put(BASE + "/" + cora + "/eventos/" + lima.getId() + "/perdido")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"" + "m".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ R1 (spec 037): Cita, Cliente, origen y filtros

    private static final String ETAPA = "/etapa";

    private UUID campana(Evento evento, String nombre, String acceso) {
        UUID id = UUID.randomUUID();
        java.sql.Timestamp t = ts(ahora());
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, acceso, precio, enlace_pago,"
                        + " creado_por, creado_en, actualizado_en) values (?, ?, ?, ?, 'ACTIVA', false, ?, ?, ?, 'test', ?, ?)")
                .params(id, evento.getId(), nombre, "c-" + id.toString().substring(0, 8), acceso,
                        "PAGO".equals(acceso) ? new java.math.BigDecimal("99") : null,
                        "PAGO".equals(acceso) ? "https://pay.example/x" : null, t, t).update();
        return id;
    }

    private void interesadoDeCampana(UUID evento, String telefono, UUID campana) {
        jdbc.sql("update crm.interesado set campana_id = ? where telefono_normalizado = ? and evento_id = ?")
                .params(campana, telefono, evento).update();
    }

    private void atribuir(String telefono, UUID evento, UUID campana, String utm) {
        UUID asistente = jdbc.sql("select id from crm.asistente where telefono_normalizado = ? and evento_id = ?")
                .params(telefono, evento).query(UUID.class).single();
        jdbc.sql("insert into crm.campana_atribucion (id, asistente_id, campana_id, canal, primera, desde_archivada, utm,"
                        + " creado_en) values (?, ?, ?, 'LANDING', true, false, ?, ?)")
                .params(UUID.randomUUID(), asistente, campana, utm, ts(ahora())).update();
    }

    @Test
    @DisplayName("«Cita» y «Cliente» se marcan a mano, caen en su columna, son idempotentes y se pueden volver")
    void citaYClienteAManoYVolver() throws Exception {
        UUID cora = IndiceContactos.idDe(CONFIRMADA);
        String url = BASE + "/" + cora + "/eventos/" + lima.getId() + ETAPA;

        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"CITA\",\"nota\":\"Martes 5 pm\",\"autor\":\"Kelin\"}"))
                .andExpect(status().isNoContent());
        tablero(lima.getId())
                .andExpect(jsonPath("$.columnas[3].total").value(0))
                .andExpect(jsonPath("$.columnas[5].etapa").value("CITA"))
                .andExpect(jsonPath("$.columnas[5].tarjetas[0].nombre").value("Cora"))
                .andExpect(jsonPath("$.columnas[5].tarjetas[0].manual").value(true))
                .andExpect(jsonPath("$.columnas[5].tarjetas[0].motivoTexto").value("Martes 5 pm"));

        // Idempotente: otra vez lo mismo no duplica; pasar a Cliente reemplaza a Cita.
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"cita\"}"))
                .andExpect(status().isNoContent());
        tablero(lima.getId()).andExpect(jsonPath("$.columnas[5].total").value(1));
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"CLIENTE\"}"))
                .andExpect(status().isNoContent());
        tablero(lima.getId())
                .andExpect(jsonPath("$.columnas[5].total").value(0))
                .andExpect(jsonPath("$.columnas[6].etapa").value("CLIENTE"))
                .andExpect(jsonPath("$.columnas[6].tarjetas[0].nombre").value("Cora"))
                .andExpect(jsonPath("$.total").value(8));
        // La lista de contactos también la ve y la filtra.
        mvc.perform(get("/api/admin/contactos").param("eventoId", lima.getId().toString()).param("etapa", "CLIENTE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].etapa").value("CLIENTE"))
                .andExpect(jsonPath("$.conteos.CLIENTE").value(1));

        // Volver: la etapa calculada (Confirmado) manda otra vez. Volver sin marca no falla.
        mvc.perform(delete(url)).andExpect(status().isNoContent());
        mvc.perform(delete(url)).andExpect(status().isNoContent());
        tablero(lima.getId())
                .andExpect(jsonPath("$.columnas[6].total").value(0))
                .andExpect(jsonPath("$.columnas[3].tarjetas[0].nombre").value("Cora"))
                .andExpect(jsonPath("$.columnas[3].tarjetas[0].manual").value(false));
    }

    @Test
    @DisplayName("«Cita»: solo CITA o CLIENTE, solo en un evento donde la persona está, y la baja gana")
    void marcaDeEtapaValida() throws Exception {
        UUID cora = IndiceContactos.idDe(CONFIRMADA);
        String url = BASE + "/" + cora + "/eventos/" + lima.getId() + ETAPA;
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"CONFIRMADO\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"PERDIDO\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(put(BASE + "/" + cora + "/eventos/" + arequipa.getId() + ETAPA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"CITA\"}"))
                .andExpect(status().isNotFound());
        // Quien pidió la baja sigue en Perdido aunque alguien la marque Cliente.
        UUID bea = IndiceContactos.idDe(DE_BAJA);
        mvc.perform(put(BASE + "/" + bea + "/eventos/" + lima.getId() + ETAPA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"etapa\":\"CLIENTE\"}"))
                .andExpect(status().isNoContent());
        tablero(lima.getId()).andExpect(jsonPath("$.columnas[6].total").value(0))
                .andExpect(jsonPath("$.columnas[7].total").value(3));
    }

    @Test
    @DisplayName("cada oportunidad muestra su origen y se filtra por campaña y por etapa, en eventos de pago y gratuitos")
    void origenYFiltros() throws Exception {
        UUID gratis = campana(lima, "Taller gratis", "GRATIS");
        UUID vip = campana(lima, "Taller VIP", "PAGO");
        // Tania y Cora llegaron por la campaña gratuita; Inés se inscribió por un anuncio de la VIP.
        interesadoDeCampana(lima.getId(), TIBIA, gratis);
        atribuir(CONFIRMADA, lima.getId(), gratis, "{\"utm_source\":\"facebook\",\"utm_content\":\"anuncio-7\"}");
        atribuir(INSCRITA, lima.getId(), vip, "{\"utm_content\":\"reel-vip\"}");

        tablero(lima.getId())
                .andExpect(jsonPath("$.columnas[1].tarjetas[0].origen.fuente").value("INTERESADO"))
                .andExpect(jsonPath("$.columnas[1].tarjetas[0].origen.campana").value("Taller gratis"))
                .andExpect(jsonPath("$.columnas[3].tarjetas[0].origen.fuente").value("ATRIBUCION"))
                .andExpect(jsonPath("$.columnas[3].tarjetas[0].origen.anuncio").value("anuncio-7"))
                .andExpect(jsonPath("$.columnas[2].tarjetas[0].origen.campana").value("Taller VIP"))
                .andExpect(jsonPath("$.columnas[2].tarjetas[0].origen.campanaId").value(vip.toString()))
                .andExpect(jsonPath("$.columnas[0].tarjetas[0].origen").doesNotExist());

        // Por campaña: solo sus personas, y el total lo refleja.
        mvc.perform(get(BASE).param("eventoId", lima.getId().toString()).param("campanaId", gratis.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.columnas[1].total").value(1)).andExpect(jsonPath("$.columnas[3].total").value(1))
                .andExpect(jsonPath("$.columnas[2].total").value(0));
        mvc.perform(get(BASE).param("eventoId", lima.getId().toString()).param("campanaId", vip.toString()))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.columnas[2].tarjetas[0].nombre").value("Inés"));
        // Por etapa: solo esa columna llena.
        mvc.perform(get(BASE).param("eventoId", lima.getId().toString()).param("etapa", "inscrito"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.columnas[2].total").value(1))
                .andExpect(jsonPath("$.columnas[3].total").value(0));
        // Etapa y campaña a la vez.
        mvc.perform(get(BASE).param("eventoId", lima.getId().toString()).param("campanaId", gratis.toString())
                        .param("etapa", "CONFIRMADO"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.columnas[3].tarjetas[0].nombre").value("Cora"));
        mvc.perform(get(BASE).param("eventoId", lima.getId().toString()).param("etapa", "NOEXISTE"))
                .andExpect(status().isBadRequest());

        // Contactos: etapa, origen y temperatura en cada fila, y filtro por campaña.
        mvc.perform(get("/api/admin/contactos").param("eventoId", lima.getId().toString()).param("campanaId", vip.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].etapa").value("INSCRITO"))
                .andExpect(jsonPath("$.items[0].temperatura").value("CALIENTE"))
                .andExpect(jsonPath("$.items[0].origen.campana").value("Taller VIP"))
                .andExpect(jsonPath("$.items[0].eventos[0].origen.codigo").exists());
        mvc.perform(get("/api/admin/contactos").param("campanaId", gratis.toString()).param("etapa", "INTERESADO"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].nombre").value("Tania"));
    }

    private ResultActions tablero(UUID evento) throws Exception {
        return mvc.perform(get(BASE).param("eventoId", evento.toString())).andExpect(status().isOk());
    }
}
