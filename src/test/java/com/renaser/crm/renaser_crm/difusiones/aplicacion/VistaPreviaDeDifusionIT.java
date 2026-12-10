package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion.PlantillasFalsas;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/** La vista previa (spec 046, C-04): la cifra del público, por qué quedan fuera y el mensaje ya llenado. AC-07. */
@Import(PruebasDeDifusion.class)
class VistaPreviaDeDifusionIT extends PruebaDeIntegracion {

    static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID NUMERO = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    @Autowired ImportarLista importar;
    @Autowired VistaPreviaDeDifusion vistaPrevia;
    @Autowired PlantillasFalsas plantillas;

    @BeforeEach
    void preparar() {
        plantillas.aprobadas.clear();
        plantillas.aprobadas.add(new Aprobada("taller_abierto", "es", "MARKETING", "Hola {{1}} 👋 Te invitamos a {{2}}.", 2, List.of("Quiero info")));
    }

    UUID lista(String csv) {
        return importar.importar(PARAISO, "Lista", "lista.csv", csv.getBytes(StandardCharsets.UTF_8), false, "CONSOLA").listaId();
    }

    PedidoDeDifusion pedido(UUID lista, Map<String, String> variables) {
        return new PedidoDeDifusion(PARAISO, NUMERO, "taller_abierto", "es", variables, "amiga", new Fuentes(List.of(lista), false));
    }

    @Test
    @DisplayName("da la cifra, los motivos de quienes quedan fuera y el mensaje con el nombre de la primera persona")
    void cifraMotivosYEjemplo() {
        UUID lista = lista("nombre,telefono,acepto\nAna Pérez,987654321,sí\nBeto,912345678,sí\nCarla,955555555,no\n");
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, '+51912345678', 'BAJA', 'prueba', ?)")
                .params(UUID.randomUUID(), Timestamp.from(Instant.now())).update();

        var v = vistaPrevia.de(pedido(lista, Map.of("1", "{nombre}", "2", "nuestro taller del sábado")));

        assertThat(v.publico()).isEqualTo(1);
        assertThat(v.fuera().baja()).isEqualTo(1);
        assertThat(v.fuera().noAcepto()).isEqualTo(1);
        assertThat(v.fuera().repetidos()).isZero();
        assertThat(v.ejemplo()).isEqualTo("Hola Ana 👋 Te invitamos a nuestro taller del sábado.");
        assertThat(plantillas.ultimaCuenta).isEqualTo(NUMERO);
    }

    @Test
    @DisplayName("sin nadie en el público el ejemplo usa un nombre de muestra")
    void sinPublicoNombreDeMuestra() {
        UUID lista = lista("telefono,acepto\n987654321,no\n");

        var v = vistaPrevia.de(pedido(lista, Map.of("1", "{nombre}", "2", "x")));

        assertThat(v.publico()).isZero();
        assertThat(VistaPreviaDeDifusion.NOMBRE_DE_MUESTRA).isEqualTo("Ana");
        assertThat(v.ejemplo()).isEqualTo("Hola Ana 👋 Te invitamos a x.");
    }

    @Test
    @DisplayName("AC-07: una plantilla que no está aprobada en ese número no se puede usar")
    void plantillaNoAprobada() {
        plantillas.aprobadas.clear();
        UUID lista = lista("telefono,acepto\n987654321,sí\n");

        assertThatThrownBy(() -> vistaPrevia.de(pedido(lista, Map.of("1", "a", "2", "b"))))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(422);
                    assertThat(e.getCodigo()).isEqualTo("plantilla_no_aprobada");
                });
    }

    @Test
    @DisplayName("una variable vacía o {nombre} sin respaldo se rechaza con 422")
    void variablesInvalidas() {
        UUID lista = lista("telefono,acepto\n987654321,sí\n");

        assertThatThrownBy(() -> vistaPrevia.de(pedido(lista, Map.of("1", "{nombre}"))))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("variables_invalidas"));
        var sinRespaldo = new PedidoDeDifusion(PARAISO, NUMERO, "taller_abierto", "es", Map.of("1", "{nombre}", "2", "x"), " ",
                new Fuentes(List.of(lista), false));
        assertThatThrownBy(() -> vistaPrevia.de(sinRespaldo))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("variables_invalidas"));
    }

    @Test
    @DisplayName("una marca que no existe da 404")
    void marcaDesconocida() {
        var p = new PedidoDeDifusion(UUID.randomUUID(), NUMERO, "taller_abierto", "es", Map.of("1", "a", "2", "b"), "x", new Fuentes(List.of(), true));

        assertThatThrownBy(() -> vistaPrevia.de(p)).isInstanceOf(com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException.class);
    }
}
