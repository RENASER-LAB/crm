package com.renaser.crm.renaser_crm.campanas;

import java.sql.Timestamp;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigoPublico;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;

/**
 * Lo común de las pruebas de campañas con origen (V17): crear campañas y variantes y atribuir un
 * registro. Cada subclase fija el interruptor {@code renaser.campanas.bot} con su
 * {@code @TestPropertySource}. (Escribir al bot por el webhook era del bot de Spring, que se quitó.)
 */
public abstract class PruebaDeRutasDeCampana extends PruebaDeIntegracion {

    @Autowired protected CampanaRepository campanas;
    @Autowired protected VarianteRepository variantes;

    protected Campana campana(Evento evento, DiaEvento dia, String nombre) {
        return campanas.save(new Campana(UUID.randomUUID(), evento.getId(), dia == null ? null : dia.getId(), nombre,
                CodigoPublico.nuevo(c -> false), null, "prueba", reloj.instant()));
    }

    protected Variante variante(Campana campana, String nombre) {
        return variantes.save(new Variante(UUID.randomUUID(), campana.getId(), nombre, CodigoPublico.nuevo(c -> false),
                null, null, "prueba", reloj.instant()));
    }

    /** Lo que hará el intake del carril BE al registrar desde un HTML final: la fila de atribución. */
    protected void atribuir(UUID asistenteId, Campana campana, Variante variante) {
        jdbc.sql("""
                insert into crm.campana_atribucion (id, asistente_id, campana_id, variante_id, canal, primera,
                                                    desde_archivada, utm, creado_en)
                values (?, ?, ?, ?, 'LANDING', true, false, '{}', ?)""")
                .params(UUID.randomUUID(), asistenteId, campana.getId(), variante == null ? null : variante.getId(),
                        Timestamp.from(reloj.instant()))
                .update();
    }
}
