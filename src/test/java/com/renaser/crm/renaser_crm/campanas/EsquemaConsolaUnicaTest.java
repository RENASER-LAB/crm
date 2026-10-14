package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * V37 (specs/011, data-model.md) aplicada por Flyway sobre la base de las pruebas: valores por defecto y
 * reglas que garantiza la propia base aunque falle el código.
 */
class EsquemaConsolaUnicaTest extends PruebaDeIntegracion {

    @Autowired CodigosCampana codigos;

    private UUID campana(Evento evento) {
        UUID id = Uuid7.nuevo();
        Instant ahora = reloj.instant();
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)"
                        + " values (:id, :e, :n, :c, 'ACTIVA', 'test', :t, :t)")
                .param("id", id).param("e", evento.getId()).param("n", "C " + id).param("c", codigos.nuevo())
                .param("t", java.sql.Timestamp.from(ahora)).update();
        return id;
    }

    private UUID variante(UUID campanaId) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, creado_por, creado_en,"
                        + " actualizado_en) values (:id, :c, :n, :k, 'ACTIVA', 'test', :t, :t)")
                .param("id", id).param("c", campanaId).param("n", "L " + id).param("k", codigos.nuevo())
                .param("t", java.sql.Timestamp.from(reloj.instant())).update();
        return id;
    }

    @Test
    @DisplayName("una campaña existente queda presencial, gratis, sin cupos y en la versión 0")
    void valoresPorDefecto() {
        UUID id = campana(crearEvento("v36-defecto", 0, 3));

        Map<String, Object> fila = jdbc.sql("select modalidad, acceso, cupos, precio, version from crm.campana"
                + " where id = :id").param("id", id).query().singleRow();

        assertThat(fila.get("modalidad")).isEqualTo("PRESENCIAL");
        assertThat(fila.get("acceso")).isEqualTo("GRATIS");
        assertThat(fila.get("cupos")).isNull();
        assertThat(fila.get("precio")).isNull();
        assertThat(((Number) fila.get("version")).longValue()).isZero();
    }

    @Test
    @DisplayName("una campaña de pago sin precio o sin enlace de pago no entra")
    void pagoSinPrecioNiEnlace() {
        UUID id = campana(crearEvento("v36-pago", 0, 3));

        assertThatThrownBy(() -> jdbc.sql("update crm.campana set acceso = 'PAGO' where id = :id")
                .param("id", id).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 50 where id = :id")
                .param("id", id).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 50, moneda = 'PEN',"
                + " enlace_pago = 'https://pay.hotmart.com/x' where id = :id").param("id", id).update()).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.sql("update crm.campana set modalidad = 'HIBRIDA' where id = :id")
                .param("id", id).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update crm.campana set cupos = 0 where id = :id")
                .param("id", id).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("quién dirige del evento va de 2 a 120 caracteres; el rol, hasta 80")
    void quienDirige() {
        Evento evento = crearEvento("v36-quien", 0, 3);

        assertThat(jdbc.sql("update crm.evento set quien_dirige = 'Ana Torres', quien_dirige_rol = 'Facilitadora'"
                + " where id = :id").param("id", evento.getId()).update()).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.sql("update crm.evento set quien_dirige = 'A' where id = :id")
                .param("id", evento.getId()).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    private void borrador(UUID campanaId, UUID varianteId, String tipo, String estado, String enMarcha) {
        jdbc.sql("insert into crm.borrador_ia (id, campana_id, variante_id, tipo, estado, en_marcha, creado_en,"
                        + " actualizado_en) values (:id, :c, :v, :tipo, :estado, :m, :t, :t)")
                .param("id", Uuid7.nuevo()).param("c", campanaId).param("v", varianteId).param("tipo", tipo)
                .param("estado", estado).param("m", enMarcha)
                .param("t", java.sql.Timestamp.from(reloj.instant())).update();
    }

    @Test
    @DisplayName("un solo borrador en marcha por campaña, landing y tipo; los terminados no cuentan")
    void unBorradorEnMarcha() {
        UUID c = campana(crearEvento("v36-borrador", 0, 3));
        UUID v = variante(c);
        String clave = c + ":" + v + ":LANDING";

        borrador(c, v, "LANDING", "FALLIDO", null);
        borrador(c, v, "LANDING", "LISTO", null);
        borrador(c, v, "LANDING", "EN_COLA", clave);
        borrador(c, null, "FLYER", "PREPARANDO", c + ":-:FLYER");

        assertThatThrownBy(() -> borrador(c, v, "LANDING", "PREPARANDO", clave))
                .isInstanceOf(DataIntegrityViolationException.class);
        // En marcha sin clave, o terminado con clave: la base no lo acepta.
        assertThatThrownBy(() -> borrador(c, v, "LANDING", "EN_COLA", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> borrador(c, v, "LANDING", "LISTO", "otra"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Un flyer no va a una landing; una landing sí.
        assertThatThrownBy(() -> borrador(c, v, "FLYER", "FALLIDO", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> borrador(c, null, "LANDING", "FALLIDO", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la clave de alta es única y la FAQ exige entre 1 y 100 palabras")
    void claveDeAltaYFaq() {
        UUID clave = UUID.randomUUID();
        String insertar = "insert into crm.alta_idempotencia (clave, huella, evento_id, campana_id, variante_id,"
                + " creado_en) values (:k, 'h', :e, :c, :v, :t)";
        jdbc.sql(insertar).param("k", clave).param("e", UUID.randomUUID()).param("c", UUID.randomUUID())
                .param("v", UUID.randomUUID()).param("t", java.sql.Timestamp.from(reloj.instant())).update();
        assertThatThrownBy(() -> jdbc.sql(insertar).param("k", clave).param("e", UUID.randomUUID())
                .param("c", UUID.randomUUID()).param("v", UUID.randomUUID())
                .param("t", java.sql.Timestamp.from(reloj.instant())).update())
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID faq = Uuid7.nuevo();
        jdbc.sql("insert into crm.conocimiento_faq (id, pregunta, palabras, respuesta) values (:id, :p, :w, :r)")
                .param("id", faq).param("p", "¿Dónde quedan?").param("w", new String[] {"dónde", "dirección"})
                .param("r", "En Av. Ejército 101, Arequipa").update();
        Map<String, Object> fila = jdbc.sql("select revision, retirada from crm.conocimiento_faq where id = :id")
                .param("id", faq).query().singleRow();
        assertThat(((Number) fila.get("revision")).longValue()).isEqualTo(1L);
        assertThat(fila.get("retirada")).isEqualTo(false);
        assertThatThrownBy(() -> jdbc.sql("insert into crm.conocimiento_faq (id, pregunta, palabras, respuesta)"
                        + " values (:id, :p, :w, :r)")
                .param("id", Uuid7.nuevo()).param("p", "¿Hay estacionamiento?").param("w", new String[0])
                .param("r", "Sí, al frente").update())
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.sql("delete from crm.conocimiento_faq").update();
    }
}
