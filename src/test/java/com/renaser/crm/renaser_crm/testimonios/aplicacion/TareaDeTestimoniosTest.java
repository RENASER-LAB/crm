package com.renaser.crm.renaser_crm.testimonios.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.testimonios.dominio.EstadoDeTestimonio;
import com.renaser.crm.renaser_crm.testimonios.dominio.Testimonio;
import com.renaser.crm.renaser_crm.testimonios.infraestructura.TestimoniosJdbc;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Spec 044, G8, C-13: si el almacén falla al borrar, el archivo queda pendiente y la pasada sigue con el siguiente. */
class TareaDeTestimoniosTest {

    private static final Instant AHORA = Instant.parse("2026-10-20T15:00:00Z");

    private TestimoniosJdbc repositorio;
    private AlmacenDeArchivos almacen;
    private AuditoriaService auditoria;
    private TareaDeTestimonios tarea;
    private ListAppender<ILoggingEvent> logs;
    private Logger logDeLaTarea;

    @BeforeEach
    void preparar() {
        repositorio = mock(TestimoniosJdbc.class);
        almacen = mock(AlmacenDeArchivos.class);
        auditoria = mock(AuditoriaService.class);
        tarea = new TareaDeTestimonios(repositorio, almacen, auditoria, Clock.fixed(AHORA, ZoneOffset.UTC));
        logDeLaTarea = (Logger) LoggerFactory.getLogger(TareaDeTestimonios.class);
        logs = new ListAppender<>();
        logs.start();
        logDeLaTarea.addAppender(logs);
    }

    @AfterEach
    void limpiar() {
        logDeLaTarea.detachAppender(logs);
    }

    @Test
    @DisplayName("si borrar falla: registra testimonios.borrado_fallo, deja el archivo pendiente y sigue con el siguiente")
    void unFalloAlBorrarNoDetieneLaPasada() {
        Testimonio primero = revocadoConArchivo("clave-1");
        Testimonio segundo = revocadoConArchivo("clave-2");
        given(repositorio.conArchivoPorBorrar(AHORA)).willReturn(List.of(primero, segundo));
        doThrow(new AlmacenDeArchivos.AlmacenNoDisponibleException("sin permiso s3:DeleteObject", null)).when(almacen).borrar("clave-1");
        given(repositorio.soltarArchivo(segundo.id(), "clave-2", AHORA)).willReturn(true);

        int borrados = tarea.borrarVencidos(AHORA);

        assertThat(borrados).isEqualTo(1);
        verify(repositorio, never()).soltarArchivo(eq(primero.id()), any(), any());
        verify(almacen).borrar("clave-2");
        verify(repositorio).soltarArchivo(segundo.id(), "clave-2", AHORA);
        verify(auditoria).registrar("sistema", Acciones.TESTIMONIO_ARCHIVO_BORRADO, "TESTIMONIO", segundo.id(), null, null);
        verify(auditoria, never()).registrar(any(), any(), any(), eq(primero.id()), any(), any());
        assertThat(logs.list).anySatisfy(e -> {
            assertThat(e.getLevel().toString()).isEqualTo("ERROR");
            assertThat(e.getFormattedMessage()).contains("testimonios.borrado_fallo").contains(primero.id().toString());
        });
    }

    private static Testimonio revocadoConArchivo(String clave) {
        return new Testimonio(UUID.randomUUID(), UUID.randomUUID(), null, "programa", null, "conv-" + clave, null, null, null, null,
                EstadoDeTestimonio.REVOCADO, null, clave, "video/mp4", 100L, null, null, AHORA, AHORA, AHORA, AHORA, 2);
    }
}
