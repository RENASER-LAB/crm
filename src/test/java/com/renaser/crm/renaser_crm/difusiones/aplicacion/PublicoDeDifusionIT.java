package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import com.renaser.crm.renaser_crm.difusiones.dominio.Permiso;
import com.renaser.crm.renaser_crm.difusiones.dominio.PublicoDeDifusion.Candidato;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * El público de una difusión (spec 046, C-04): la lista importada y los inscritos de eventos anteriores de la misma marca,
 * sin repetidos, sin bajas y solo con el permiso vigente. AC-02 y AC-03, con un evento gratuito y uno de pago (AC-08).
 */
class PublicoDeDifusionIT extends PruebaDeIntegracion {

    static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID ESCUELA = UUID.fromString("0192a000-0000-7000-8000-000000000002");

    @Autowired ImportarLista importar;
    @Autowired ArmarPublico armar;

    UUID lista(String csv) {
        return importar.importar(PARAISO, "Lista", "lista.csv", csv.getBytes(StandardCharsets.UTF_8), false, "CONSOLA").listaId();
    }

    Evento evento(String slug, boolean pago, UUID marca) {
        Evento e = crearEvento(slug, 15, 6);
        jdbc.sql("update crm.evento set marca_id = ? where id = ?").params(marca, e.getId()).update();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                  acceso, precio, moneda, enlace_pago)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), e.getId(), "Campaña " + slug, "c" + Math.abs(slug.hashCode() % 1000000), ahora, ahora,
                pago ? "PAGO" : "GRATIS", pago ? new BigDecimal("30.00") : null, pago ? "PEN" : null,
                pago ? "https://pago.prueba" : null).update();
        return e;
    }

    UUID inscribir(Evento e, String tel, String estado, Boolean aceptado, boolean revocado) {
        UUID id = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, ?, ?, ?, ?, ?)").params(id, e.getId(), "Inscrito " + tel.substring(tel.length() - 3), tel, estado, ahora, ahora).update();
        if (aceptado != null) {
            jdbc.sql("insert into crm.consentimiento (id, asistente_id, aceptado, texto_version, texto_aceptado, canal_origen, otorgado_en, revocado_en)"
                    + " values (?, ?, ?, 'landing-v3', 'Acepto recibir mensajes', 'LANDING', ?, ?)")
                    .params(UUID.randomUUID(), id, aceptado, Timestamp.from(Instant.parse("2026-10-01T12:00:00Z")),
                            revocado ? ahora : null).update();
        }
        return id;
    }

    void baja(String tel) {
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'BAJA', 'prueba', ?)")
                .params(UUID.randomUUID(), tel, Timestamp.from(Instant.now())).update();
    }

    static final String TRES_SI = "telefono,nombre,acepto\n987654321,Ana,sí\n912345678,Beto,sí\n955555555,Carla,sí\n";

    @Test
    @DisplayName("AC-02: la lista con 3 «sí» y una persona con la baja da un público de 2")
    void ac02_unaConBajaQuedaFuera() {
        UUID lista = lista(TRES_SI);
        baja("+51912345678");

        var r = armar.armar(PARAISO, new Fuentes(List.of(lista), false));

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactly("+51987654321", "+51955555555");
        assertThat(r.fuera().baja()).isEqualTo(1);
        assertThat(r.personas().getFirst().permiso().origen()).isEqualTo(Permiso.Origen.IMPORTADO_ACEPTO);
        assertThat(r.personas().getFirst().permiso().evidencia()).containsEntry("archivo", "lista.csv").containsEntry("fila", "2")
                .containsEntry("lista_id", lista.toString()).containsEntry("importado_por", "CONSOLA");
    }

    @Test
    @DisplayName("AC-03 y AC-08: lista + inscritos de un evento gratuito y uno de pago cuenta 3 (no 4) cuando uno está en las dos fuentes")
    void ac03_listaMasInscritosSinRepetir() {
        UUID lista = lista("telefono,acepto\n987654321,sí\n");
        Evento gratis = evento("taller-gratis", false, PARAISO);
        Evento pago = evento("congreso-pago", true, PARAISO);
        inscribir(gratis, "+51987654321", "REGISTRADO", true, false); // también está en la lista
        inscribir(gratis, "+51922222222", "CONFIRMADO", true, false);
        inscribir(pago, "+51933333333", "CONFIRMADO", true, false);

        var r = armar.armar(PARAISO, new Fuentes(List.of(lista), true));

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactlyInAnyOrder("+51987654321", "+51922222222", "+51933333333");
        assertThat(r.fuera().repetidos()).isEqualTo(1);
        var inscrito = r.personas().stream().filter(p -> p.telefono().equals("+51922222222")).findFirst().orElseThrow();
        assertThat(inscrito.permiso().origen()).isEqualTo(Permiso.Origen.INSCRITO_EVENTO);
        assertThat(inscrito.permiso().version()).isEqualTo("landing-v3");
        assertThat(inscrito.permiso().texto()).isEqualTo("Acepto recibir mensajes");
        assertThat(inscrito.permiso().aceptadoEn()).isEqualTo(Instant.parse("2026-10-01T12:00:00Z"));
        assertThat(inscrito.permiso().evidencia()).containsKey("asistente_id");
        // el que está en las dos fuentes sale con la evidencia de la lista, que es la primera
        assertThat(r.personas().stream().filter(p -> p.telefono().equals("+51987654321")).findFirst().orElseThrow().permiso().origen())
                .isEqualTo(Permiso.Origen.IMPORTADO_ACEPTO);
    }

    @Test
    @DisplayName("un inscrito sin consentimiento, con el consentimiento revocado o no aceptado no entra; uno con la baja se cuenta como baja")
    void soloElConsentimientoVigente() {
        Evento e = evento("evento", false, PARAISO);
        inscribir(e, "+51911111111", "REGISTRADO", true, false);
        inscribir(e, "+51922222222", "REGISTRADO", null, false);   // sin consentimiento guardado
        inscribir(e, "+51933333333", "REGISTRADO", true, true);    // revocado
        inscribir(e, "+51944444444", "REGISTRADO", false, false);  // no aceptado (se inscribió sin recibir mensajes)
        inscribir(e, "+51955555555", "BAJA", true, false);         // con la baja

        var r = armar.armar(PARAISO, new Fuentes(List.of(), true));

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactly("+51911111111");
        assertThat(r.fuera().baja()).isEqualTo(1);
    }

    @Test
    @DisplayName("los inscritos son solo de eventos de la misma marca")
    void soloLaMismaMarca() {
        inscribir(evento("de-paraiso", false, PARAISO), "+51911111111", "REGISTRADO", true, false);
        inscribir(evento("de-escuela", true, ESCUELA), "+51922222222", "REGISTRADO", true, false);

        var r = armar.armar(PARAISO, new Fuentes(List.of(), true));

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactly("+51911111111");
    }

    @Test
    @DisplayName("quien se inscribió en varios eventos cuenta una sola vez, con su consentimiento más reciente")
    void variosEventosUnaVez() {
        inscribir(evento("uno", false, PARAISO), "+51911111111", "REGISTRADO", true, false);
        inscribir(evento("dos", true, PARAISO), "+51911111111", "REGISTRADO", true, false);

        var r = armar.armar(PARAISO, new Fuentes(List.of(), true));

        assertThat(r.personas()).hasSize(1);
        assertThat(r.fuera().repetidos()).isZero();
    }

    @Test
    @DisplayName("una lista de otra marca o que no existe se rechaza con 422")
    void listaAjena() {
        UUID deParaiso = lista(TRES_SI);

        assertThatThrownBy(() -> armar.armar(ESCUELA, new Fuentes(List.of(deParaiso), false)))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(422);
                    assertThat(e.getCodigo()).isEqualTo("lista_desconocida");
                });
    }

    @Test
    @DisplayName("quien dijo «no» en la lista no entra, y se cuenta aparte")
    void losNoNoEntran() {
        UUID lista = lista("telefono,acepto\n987654321,sí\n912345678,no\n955555555,\n");

        var r = armar.armar(PARAISO, new Fuentes(List.of(lista), false));

        assertThat(r.personas()).hasSize(1);
        assertThat(r.fuera().noAcepto()).isEqualTo(2);
    }
}
