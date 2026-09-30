package com.renaser.crm.renaser_crm.campanas;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;

/**
 * Pruebas con {@code renaser.campanas.bot=true}, todas con la misma configuración para que compartan
 * un solo contexto de Spring. Sin {@code P2StubAutoConfiguration} (la persona se lee del dominio
 * real, como en {@code MenuDelBotIT}) y con el intake espiado: la atribución de verdad la hace el
 * carril BE, aquí se comprueba lo que el bot le pasa ({@link SolicitudIntake#campana()}, días, canal).
 */
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration",
        "renaser.campanas.bot=true"})
public abstract class PruebaConCampanasEncendidas extends PruebaDeRutasDeCampana {

    @MockitoSpyBean
    protected IntakeService intake;

    /** Un registro por la landing de siempre (sin campaña): devuelve el asistente. */
    protected UUID registrar(Evento evento, LocalDate dia, String telefono) {
        return intake.registrar(new SolicitudIntake(evento.getSlug(), "Marge Simpson", telefono, null, List.of(dia),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo", "127.0.0.1",
                        CanalOrigen.LANDING),
                null, null)).asistenteId();
    }
}
