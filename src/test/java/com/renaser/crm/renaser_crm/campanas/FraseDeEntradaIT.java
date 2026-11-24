package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * R3 (spec 037): la frase de entrada es el {@code saludo_wa} de la campaña o variante. Se rechaza si es
 * demasiado corta y, si choca con la de otra campaña activa del mismo número, se avisa sin bloquear.
 * Un evento gratuito y uno de pago, para que se vea que la frase no depende de cómo se cobra.
 */
class FraseDeEntradaIT extends PruebaDeCampanas {

    private Evento gratis;
    private Evento pago;
    private UUID campanaGratis;
    private UUID campanaPago;

    @BeforeEach
    void datos() throws Exception {
        gratis = crearSemana("frase-gratis");
        campanaGratis = crearCampana(gratis.getId(), "Gratis Lima", dia(16).getId());
        pago = crearEvento("frase-pago", 0, 3);
        crearDia(pago, java.time.LocalDate.of(2026, 9, 20), java.time.LocalTime.of(19, 0), java.time.LocalTime.of(21, 0));
        campanaPago = crearCampana(pago.getId(), "VIP Lima", null);
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 99, enlace_pago = 'https://pay.example/vip' where id = ?")
                .param(campanaPago).update();
    }

    private JsonNode guardar(UUID campana, String frase) throws Exception {
        return json(putCampana(campana, "{\"nombre\":\"" + leer("/api/admin/campanas/" + campana).get("nombre").asString()
                + "\",\"saludoWa\":" + (frase == null ? "null" : "\"" + frase + "\"") + "}").andExpect(status().isOk()));
    }

    @Test
    @DisplayName("una frase de menos de 8 caracteres normalizados se rechaza y no se guarda")
    void fraseCortaRechazada() throws Exception {
        putCampana(campanaGratis, "{\"nombre\":\"Gratis Lima\",\"saludoWa\":\"  Hola   \"}")
                .andExpect(status().isBadRequest());
        assertThat(leer("/api/admin/campanas/" + campanaGratis).hasNonNull("saludoWa")).isFalse();

        postJson("/api/admin/eventos/" + gratis.getId() + "/campanas", "{\"nombre\":\"Otra\",\"saludoWa\":\"Hola\"}")
                .andExpect(status().isBadRequest());
        UUID variante = crearVariante(campanaGratis, "Anuncio 1");
        putJson("/api/admin/variantes/" + variante, "{\"nombre\":\"Anuncio 1\",\"saludoWa\":\"Quiero\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("sin frase (vacía) se guarda y no avisa")
    void sinFrase() throws Exception {
        JsonNode r = guardar(campanaGratis, null);
        assertThat(r.get("avisos")).isEmpty();
    }

    @Test
    @DisplayName("una frase válida única se guarda con avisos vacíos")
    void fraseValida() throws Exception {
        JsonNode r = guardar(campanaGratis, "Quiero mi entrada gratis");
        assertThat(r.get("saludoWa").asString()).isEqualTo("Quiero mi entrada gratis");
        assertThat(r.get("avisos")).isEmpty();
    }

    @Test
    @DisplayName("si choca con otra campaña activa del mismo número, avisa (sin bloquear) aunque cambien mayúsculas, tildes y espacios")
    void choqueAvisado() throws Exception {
        guardar(campanaGratis, "Quiero mi entrada gratis");

        JsonNode r = guardar(campanaPago, "  QUIERO   mi ENTRADA  GRATIS ");
        assertThat(r.get("saludoWa").asString()).isNotBlank();
        assertThat(r.get("avisos")).hasSize(1);
        assertThat(r.get("avisos").get(0).asString()).contains("Gratis Lima").contains("igual");
    }

    @Test
    @DisplayName("el choque considera la frase efectiva: una campaña sin saludo choca con su saludo por defecto")
    void choqueConLaEfectiva() throws Exception {
        // «Gratis Lima» no tiene saludo_wa: su frase efectiva es «Hola, quiero info de Gratis Lima».
        JsonNode r = guardar(campanaPago, "hola, QUIERO info de gratis lima");
        assertThat(r.get("avisos")).hasSize(1);
        assertThat(r.get("avisos").get(0).asString()).contains("Gratis Lima").contains("igual");
    }

    @Test
    @DisplayName("tildes distintas también chocan")
    void choqueConTildes() throws Exception {
        guardar(campanaGratis, "Quiero mi invitación VIP");
        JsonNode r = guardar(campanaPago, "quiero mi invitacion vip");
        assertThat(r.get("avisos")).hasSize(1);
    }

    @Test
    @DisplayName("una frase contenida en otra también avisa")
    void choquePorContencion() throws Exception {
        guardar(campanaGratis, "Quiero mi entrada gratis");
        JsonNode r = guardar(campanaPago, "Hola, quiero mi entrada gratis para el sábado");
        assertThat(r.get("avisos")).hasSize(1);
        assertThat(r.get("avisos").get(0).asString()).contains("se parece");
    }

    @Test
    @DisplayName("en otro número no es choque, y una campaña archivada tampoco cuenta")
    void otroNumeroOArchivada() throws Exception {
        guardar(campanaGratis, "Quiero mi entrada gratis");
        // El evento de pago atiende por otro número: la misma frase no se pisa.
        jdbc.sql("insert into crm.evento_numero (evento_id, cuenta_id, numero_visible, nombre, orden)"
                + " values (?, ?, '51900000001', 'Otro número', 0)").param(pago.getId()).param(UUID.randomUUID()).update();
        assertThat(guardar(campanaPago, "Quiero mi entrada gratis").get("avisos")).isEmpty();

        // Mismo número otra vez, pero la otra campaña ya está archivada.
        jdbc.sql("delete from crm.evento_numero where evento_id = ?").param(pago.getId()).update();
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campanaGratis).update();
        assertThat(guardar(campanaPago, "Quiero mi entrada gratis ya").get("avisos")).isEmpty();
    }

    @Test
    @DisplayName("la frase de una variante avisa si choca con la de otra campaña o variante; la de su propia campaña no es choque")
    void variantes() throws Exception {
        guardar(campanaGratis, "Quiero mi entrada gratis");
        UUID propia = crearVariante(campanaGratis, "Anuncio 1");
        // Igual a la de su propia campaña: es la misma ruta, no avisa.
        JsonNode igualAlaSuya = json(putJson("/api/admin/variantes/" + propia,
                "{\"nombre\":\"Anuncio 1\",\"saludoWa\":\"Quiero mi entrada gratis\"}").andExpect(status().isOk()));
        assertThat(igualAlaSuya.get("avisos")).isEmpty();

        UUID ajena = crearVariante(campanaPago, "Anuncio VIP");
        JsonNode r = json(putJson("/api/admin/variantes/" + ajena,
                "{\"nombre\":\"Anuncio VIP\",\"saludoWa\":\"quiero mi entrada gratis\"}").andExpect(status().isOk()));
        assertThat(r.get("avisos")).hasSize(2); // la campaña y la variante de «Gratis Lima»
        assertThat(r.get("saludoWa").asString()).isEqualTo("quiero mi entrada gratis");
    }

    @Test
    @DisplayName("no rechaza guardar otra cosa de una campaña que ya tenía una frase corta (no se toca lo cargado)")
    void fraseCortaPrevistaNoBloquea() throws Exception {
        jdbc.sql("update crm.campana set saludo_wa = 'Hola' where id = ?").param(campanaGratis).update();
        putCampana(campanaGratis, "{\"nombre\":\"Gratis Lima renovada\",\"saludoWa\":\"Hola\"}").andExpect(status().isOk());
    }
}
