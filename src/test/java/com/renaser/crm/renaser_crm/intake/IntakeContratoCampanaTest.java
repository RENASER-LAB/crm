package com.renaser.crm.renaser_crm.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Atribucion;
import com.renaser.crm.renaser_crm.campanas.dominio.AtribucionRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Contrato de {@code POST /api/intake} con campañas (constitución VI): el cuerpo de siempre sigue
 * dando lo mismo, y los campos nuevos de {@code origen} solo añaden la atribución.
 */
class IntakeContratoCampanaTest extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999111222";

    @Autowired AsistenteRepository asistentes;
    @Autowired AtribucionRepository atribuciones;
    @Autowired CampanaRepository campanas;
    @Autowired VarianteRepository variantes;
    @Autowired CodigosCampana codigos;

    private Evento evento;
    private Campana campana;

    @BeforeEach
    void evento() {
        evento = crearEvento("renaser-week", 0, 3);
        crearDiaFuturo(evento);
        campana = campanas.save(new Campana(Uuid7.nuevo(), evento.getId(), null, "Riqueza", codigos.nuevo(), null,
                "test", reloj.instant()));
    }

    private Variante variante(String nombre) {
        return variantes.save(new Variante(Uuid7.nuevo(), campana.getId(), nombre, codigos.nuevo(), null, null, "test",
                reloj.instant()));
    }

    /** El cuerpo de producción de hoy, con {@code origen} a elegir. */
    private static String cuerpo(String origen) {
        return """
                {"eventoSlug":"renaser-week","nombre":"Ana Quispe","telefono":"%s",
                 "email":"ana@example.com",
                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.",
                   "ip":"190.0.0.1","canalOrigen":"LANDING"},
                 "origen":%s}
                """.formatted(TELEFONO, origen);
    }

    private static String conCampana(String codigo, int version) {
        return "{\"utm_source\":\"meta\",\"ctwa_clid\":null,\"utm_campaign\":\"week-16\",\"utm_content\":\"verde\","
                + "\"campana\":\"" + codigo + "\",\"campana_version\":" + version + "}";
    }

    private void registrar(String origen, int estado) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(cuerpo(origen)))
                .andExpect(status().is(estado))
                .andExpect(jsonPath("$.asistenteId").isString());
    }

    @Test
    @DisplayName("el cuerpo de hoy, sin campaña, da 201 igual y no atribuye nada")
    void cuerpoDeSiempre() throws Exception {
        registrar("{\"utm_source\":\"landing\",\"ctwa_clid\":null}", 201);

        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).hasSize(1);
        assertThat(atribuciones.count()).isZero();
    }

    @Test
    @DisplayName("con codigo de variante crea la atribucion con version, canal y UTM")
    void conCodigo() throws Exception {
        Variante verde = variante("Verde");

        registrar(conCampana(verde.getCodigo().toUpperCase(), 3), 201);

        Atribucion a = atribuciones.findAll().getFirst();
        assertThat(a.getCampanaId()).isEqualTo(campana.getId());
        assertThat(a.getVarianteId()).isEqualTo(verde.getId());
        assertThat(a.getVersionNumero()).isEqualTo(3);
        assertThat(a.getCanal()).isEqualTo(Atribucion.Canal.LANDING);
        assertThat(a.isPrimera()).isTrue();
        assertThat(a.isDesdeArchivada()).isFalse();
        assertThat(a.getUtm()).isEqualTo("{\"utm_campaign\":\"week-16\",\"utm_content\":\"verde\",\"utm_source\":\"meta\"}");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'CAMPANA_ATRIBUIDA'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("un codigo que no existe da 201 sin atribucion; el de la campaña atribuye sin variante")
    void codigoDesconocido() throws Exception {
        registrar(conCampana("zzzzzzzz", 1), 201);
        registrar(conCampana("no-es-un-codigo", 1), 200);
        assertThat(atribuciones.count()).isZero();

        registrar(conCampana(campana.getCodigo(), 1), 200);
        assertThat(atribuciones.findAll()).singleElement().satisfies(a -> {
            assertThat(a.getVarianteId()).isNull();
            assertThat(a.getVersionNumero()).isNull();
        });
        registrar(conCampana(campana.getCodigo(), 1), 200);
        assertThat(atribuciones.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("desde dos variantes: un asistente, dos atribuciones y la primera marcada como primera")
    void dosVariantes() throws Exception {
        Variante hero = variante("Hero negro");
        Variante verde = variante("Verde");

        registrar(conCampana(hero.getCodigo(), 1), 201);
        registrar(conCampana(verde.getCodigo(), 2), 200);
        registrar(conCampana(verde.getCodigo(), 2), 200);

        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).hasSize(1);
        List<Atribucion> suyas = atribuciones.findAll().stream()
                .sorted(Comparator.comparing(Atribucion::getCreadoEn)).toList();
        assertThat(suyas).hasSize(2);
        assertThat(suyas).filteredOn(Atribucion::isPrimera).singleElement()
                .extracting(Atribucion::getVarianteId).isEqualTo(hero.getId());
    }

    @Test
    @DisplayName("una variante archivada sigue registrando y la atribucion queda desde_archivada")
    void archivada() throws Exception {
        Variante vieja = variante("Vieja");
        vieja.archivar(reloj.instant());
        variantes.save(vieja);

        registrar(conCampana(vieja.getCodigo(), 1), 201);

        assertThat(atribuciones.findAll()).singleElement().extracting(Atribucion::isDesdeArchivada).isEqualTo(true);
    }

    @Test
    @DisplayName("la ficha 360 muestra campaña, variante, version y UTM")
    void ficha() throws Exception {
        Variante verde = variante("Verde");
        registrar(conCampana(verde.getCodigo(), 2), 201);
        UUID asistente = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();

        mvc.perform(get("/api/admin/contactos/" + asistente))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.atribuciones[0].campana").value("Riqueza"))
                .andExpect(jsonPath("$.atribuciones[0].variante").value("Verde"))
                .andExpect(jsonPath("$.atribuciones[0].version").value(2))
                .andExpect(jsonPath("$.atribuciones[0].canal").value("LANDING"))
                .andExpect(jsonPath("$.atribuciones[0].utm.utm_content").value("verde"))
                .andExpect(jsonPath("$.atribuciones[0].primera").value(true))
                .andExpect(jsonPath("$.atribuciones[0].creadoEn").isString());
    }
}
