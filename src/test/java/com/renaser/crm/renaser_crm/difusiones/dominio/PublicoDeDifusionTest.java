package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.difusiones.dominio.PublicoDeDifusion.Candidato;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PublicoDeDifusionTest {

    static final Permiso IMPORTADO = new Permiso(Permiso.Origen.IMPORTADO_ACEPTO, "texto", "v1", Instant.EPOCH, Map.of("fila", "2"));
    static final Permiso INSCRITO = new Permiso(Permiso.Origen.INSCRITO_EVENTO, "acepto", "v3", Instant.EPOCH, Map.of("asistente_id", "a1"));

    static Candidato c(String tel, boolean acepto, Permiso permiso) {
        return new Candidato(tel, "Persona " + tel, acepto, permiso);
    }

    @Test
    @DisplayName("solo entran los que aceptaron; los que dijeron no se cuentan aparte")
    void soloAcepto() {
        var r = PublicoDeDifusion.armar(List.of(c("+51911", true, IMPORTADO), c("+51922", false, IMPORTADO)), Set.of(), Set.of());

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactly("+51911");
        assertThat(r.fuera().noAcepto()).isEqualTo(1);
    }

    @Test
    @DisplayName("quita a los que tienen la baja y a los postulantes, y los cuenta")
    void bajasYPostulantes() {
        var r = PublicoDeDifusion.armar(List.of(c("+51911", true, IMPORTADO), c("+51922", true, IMPORTADO), c("+51933", true, IMPORTADO)),
                Set.of("+51922"), Set.of("+51933"));

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactly("+51911");
        assertThat(r.fuera().baja()).isEqualTo(1);
        assertThat(r.fuera().postulante()).isEqualTo(1);
    }

    @Test
    @DisplayName("une las fuentes y quita repetidos por teléfono: gana la primera aparición (AC-03)")
    void sinRepetidos() {
        var r = PublicoDeDifusion.armar(List.of(c("+51911", true, IMPORTADO), c("+51922", true, IMPORTADO),
                c("+51911", true, INSCRITO), c("+51944", true, INSCRITO)), Set.of(), Set.of());

        assertThat(r.personas()).extracting(Candidato::telefono).containsExactly("+51911", "+51922", "+51944");
        assertThat(r.personas().getFirst().permiso().origen()).isEqualTo(Permiso.Origen.IMPORTADO_ACEPTO);
        assertThat(r.fuera().repetidos()).isEqualTo(1);
    }

    @Test
    @DisplayName("un «no» en una fuente no veta a la persona si otra fuente tiene su permiso")
    void unNoNoVetaOtraFuente() {
        var r = PublicoDeDifusion.armar(List.of(c("+51911", false, IMPORTADO), c("+51911", true, INSCRITO)), Set.of(), Set.of());

        assertThat(r.personas()).hasSize(1);
        assertThat(r.personas().getFirst().permiso().origen()).isEqualTo(Permiso.Origen.INSCRITO_EVENTO);
    }

    @Test
    @DisplayName("un teléfono en blanco no entra")
    void telefonoEnBlanco() {
        var r = PublicoDeDifusion.armar(List.of(c(" ", true, IMPORTADO)), Set.of(), Set.of());

        assertThat(r.personas()).isEmpty();
    }

    @Test
    @DisplayName("con un evento, los ya inscritos en él quedan fuera y se cuentan aparte; sin inscritos no se excluye a nadie")
    void inscritosEnElEvento() {
        var candidatos = List.of(c("+51911", true, IMPORTADO), c("+51922", true, INSCRITO));

        var con = PublicoDeDifusion.armar(candidatos, Set.of(), Set.of(), Set.of("+51922"));
        var sin = PublicoDeDifusion.armar(candidatos, Set.of(), Set.of());

        assertThat(con.personas()).extracting(Candidato::telefono).containsExactly("+51911");
        assertThat(con.fuera().inscritos()).isEqualTo(1);
        assertThat(sin.personas()).hasSize(2);
        assertThat(sin.fuera().inscritos()).isZero();
    }
}
