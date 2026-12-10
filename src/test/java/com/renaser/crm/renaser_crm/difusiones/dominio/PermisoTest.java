package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PermisoTest {

    @Test
    void elPermisoDeUnaListaCitaElArchivoLaFilaYQuienImporto() {
        UUID marca = UUID.randomUUID(), lista = UUID.randomUUID();
        Instant importadoEn = Instant.parse("2026-12-10T15:00:00Z");

        var p = Permiso.deImportacion("clientes.xlsx", 7, marca, lista, "CONSOLA", importadoEn, "2026-11-03");

        assertThat(p.origen()).isEqualTo(Permiso.Origen.IMPORTADO_ACEPTO);
        assertThat(p.version()).isEqualTo("difusion-importada-v1");
        assertThat(p.texto()).isNotBlank();
        assertThat(p.aceptadoEn()).isEqualTo(importadoEn);
        assertThat(p.evidencia()).containsEntry("archivo", "clientes.xlsx").containsEntry("fila", "7")
                .containsEntry("marca_id", marca.toString()).containsEntry("lista_id", lista.toString())
                .containsEntry("importado_por", "CONSOLA").containsEntry("importado_en", "2026-12-10T15:00:00Z")
                .containsEntry("fecha_aceptacion", "2026-11-03");
    }

    @Test
    void sinFechaDeAceptacionLaEvidenciaNoLaTrae() {
        var p = Permiso.deImportacion("a.csv", 2, UUID.randomUUID(), UUID.randomUUID(), "x", Instant.EPOCH, null);

        assertThat(p.evidencia()).doesNotContainKey("fecha_aceptacion");
    }

    @Test
    void elPermisoDeUnInscritoTraeElAsistenteYElConsentimientoQueAcepto() {
        UUID asistente = UUID.randomUUID();
        Instant otorgado = Instant.parse("2026-10-01T12:00:00Z");

        var p = Permiso.deInscrito(asistente, "landing-v3", "Acepto recibir mensajes", otorgado);

        assertThat(p.origen()).isEqualTo(Permiso.Origen.INSCRITO_EVENTO);
        assertThat(p.version()).isEqualTo("landing-v3");
        assertThat(p.texto()).isEqualTo("Acepto recibir mensajes");
        assertThat(p.aceptadoEn()).isEqualTo(otorgado);
        assertThat(p.evidencia()).containsEntry("asistente_id", asistente.toString());
    }
}
