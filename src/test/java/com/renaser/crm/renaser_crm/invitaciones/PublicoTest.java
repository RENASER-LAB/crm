package com.renaser.crm.renaser_crm.invitaciones;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.invitaciones.dominio.Publico;
import com.renaser.crm.renaser_crm.invitaciones.dominio.Publico.Persona;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T003: quién entra al público de una invitación (FR-001 a FR-003, AC-01). */
class PublicoTest {

    static final UUID CUENTA = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    static Persona p(String tel, String nombre) {
        return new Persona(tel, nombre, null);
    }

    @Test
    void quitaInscritosBajasYaInvitados() {
        List<Persona> r = Publico.calcular(
                List.of(p("+51911111111", "Ana"), p("+51922222222", "Beto"), p("+51933333333", "Carla"),
                        p("+51944444444", "Dani")),
                Set.of("+51922222222"), Set.of("+51933333333"), Set.of("+51944444444"));
        assertThat(r).extracting(Persona::telefono).containsExactly("+51911111111");
    }

    @Test
    void unTelefonoRepetidoEntraUnaSolaVezPorSuPrimerNumero() {
        List<Persona> r = Publico.calcular(
                List.of(new Persona("+51911111111", "Ana", CUENTA), new Persona("+51911111111", "Ana", null)),
                Set.of(), Set.of(), Set.of());
        assertThat(r).hasSize(1);
        assertThat(r.getFirst().cuentaId()).isEqualTo(CUENTA);
    }

    @Test
    void sinTelefonoNoEntra() {
        assertThat(Publico.calcular(List.of(p(null, "Ana"), p(" ", "Beto")), Set.of(), Set.of(), Set.of())).isEmpty();
    }

    @Test
    void sinNadieNoHayPublico() {
        assertThat(Publico.calcular(List.of(), Set.of(), Set.of(), Set.of())).isEmpty();
    }
}
