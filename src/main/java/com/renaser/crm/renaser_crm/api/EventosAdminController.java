package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.DiaGuardar;
import com.renaser.crm.renaser_crm.api.dto.EventoAdminResumen;
import com.renaser.crm.renaser_crm.api.dto.EventoDetalle;
import com.renaser.crm.renaser_crm.api.dto.EventoGuardar;
import com.renaser.crm.renaser_crm.api.dto.TableroEvento;
import com.renaser.crm.renaser_crm.attendee.EliminacionDeEventos;
import com.renaser.crm.renaser_crm.attendee.EventoInfo;
import com.renaser.crm.renaser_crm.attendee.GestionEventos;
import com.renaser.crm.renaser_crm.attendee.MarcaDelEvento;
import com.renaser.crm.renaser_crm.attendee.NumerosDeEvento;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gestión de eventos desde la consola: crear, editar, sus días y su tablero.
 *
 * <p><b>Detrás de la clave del panel.</b> {@code /api/admin*} va en el {@code basic_auth} de Caddy,
 * como {@code /api/asistentes}: sin esa línea, cualquiera podría editar un evento publicado.
 *
 * <p><b>Apagado por defecto</b> ({@code RENASER_GESTION_EVENTOS}). El despliegue automático cambia
 * la imagen pero no el Caddyfile del servidor: si esta API existiera antes de que el Caddyfile la
 * proteja, quedaría abierta en Internet. Se enciende después de actualizarlo.
 *
 * <p>Cada escritura responde con la ficha completa ya guardada: la pantalla se repinta con lo que
 * quedó en la base, no con lo que creyó mandar.
 */
@RestController
@RequestMapping("/api/admin/eventos")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class EventosAdminController {

    private final GestionEventos gestion;
    private final EventosAdminConsulta consultas;
    private final NumerosDeEvento numeros;
    private final EliminacionDeEventos eliminacion;
    private final MarcaDelEvento marcaDelEvento;

    public EventosAdminController(GestionEventos gestion, EventosAdminConsulta consultas, NumerosDeEvento numeros,
                                  EliminacionDeEventos eliminacion, MarcaDelEvento marcaDelEvento) {
        this.marcaDelEvento = marcaDelEvento;
        this.eliminacion = eliminacion;
        this.gestion = gestion;
        this.consultas = consultas;
        this.numeros = numeros;
    }

    /** Los eventos activos; con {@code ?archivados=true}, solo los archivados (spec 030); con {@code ?marcaId=}, los de esa marca (spec 029). */
    @GetMapping
    public List<EventoAdminResumen> listar(@RequestParam(defaultValue = "false") boolean archivados,
                                           @RequestParam(required = false) UUID marcaId) {
        return consultas.listar(archivados, marcaId);
    }

    /**
     * Los números que la consola propone al crear un evento de esa marca (spec 029, regla 6): los que la marca tiene
     * asignados; vacío si no tiene (el evento queda con el principal).
     */
    @GetMapping("/numeros-propuestos")
    public List<EventoDetalle.Numero> numerosPropuestos(@RequestParam UUID marcaId) {
        return numeros.propuestosDeMarca(marcaId).stream()
                .map(n -> new EventoDetalle.Numero(n.cuentaId(), n.nombre(), n.numeroVisible())).toList();
    }

    @GetMapping("/{id}")
    public EventoDetalle detalle(@PathVariable UUID id) {
        return consultas.detalle(id);
    }

    @GetMapping("/{id}/tablero")
    public TableroEvento tablero(@PathVariable UUID id) {
        return consultas.tablero(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EventoDetalle crear(@Valid @RequestBody EventoGuardar peticion) {
        List<GestionEventos.Dia> dias = peticion.dias() == null ? List.of()
                : peticion.dias().stream().map(EventosAdminController::dia).toList();
        // La marca y los números se comprueban antes de crear: un id equivocado no deja un evento a medias.
        UUID marca = marcaDelEvento.resolver(peticion.marcaId());
        var elegidos = peticion.numeros() == null ? numeros.propuestosDeMarca(marca) : numeros.resolver(peticion.numeros());
        UUID id = gestion.crear(peticion.slug(), datos(peticion, false), dias, marca).getId();
        quienDirige(id, peticion);
        if (!elegidos.isEmpty()) numeros.guardar(id, elegidos);
        return consultas.detalle(id);
    }

    @PutMapping("/{id}")
    public EventoDetalle actualizar(@PathVariable UUID id, @Valid @RequestBody EventoGuardar peticion) {
        var elegidos = peticion.numeros() == null ? null : numeros.resolver(peticion.numeros());
        gestion.actualizar(id, datos(peticion, consultas.detalle(id).publicado()));
        quienDirige(id, peticion);
        if (elegidos != null) numeros.guardar(id, elegidos);
        return consultas.detalle(id);
    }

    /** Quién dirige y su rol (V37): solo si vienen; ausentes, como estaban. */
    private void quienDirige(UUID id, EventoGuardar peticion) {
        if (peticion.quienDirige() != null || peticion.quienDirigeRol() != null) {
            EventoDetalle actual = consultas.detalle(id);
            gestion.definirQuienDirige(id,
                    peticion.quienDirige() != null ? peticion.quienDirige() : actual.quienDirige(),
                    peticion.quienDirigeRol() != null ? peticion.quienDirigeRol() : actual.quienDirigeRol());
        }
    }

    /** Archivar (spec 030): siempre se puede y se deshace con {@code restaurar}. Conserva todo lo del evento. */
    @PostMapping("/{id}/archivar")
    public EventoDetalle archivar(@PathVariable UUID id) {
        gestion.archivar(id);
        return consultas.detalle(id);
    }

    @PostMapping("/{id}/restaurar")
    public EventoDetalle restaurar(@PathVariable UUID id) {
        gestion.restaurar(id);
        return consultas.detalle(id);
    }

    /** Eliminar de forma definitiva, solo si no tiene datos de personas ni de dinero; si no, 409 {@code evento_con_datos}. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable UUID id) {
        eliminacion.eliminar(id);
    }

    @PostMapping("/{id}/dias")
    public EventoDetalle agregarDia(@PathVariable UUID id, @Valid @RequestBody DiaGuardar peticion) {
        gestion.agregarDia(id, dia(peticion));
        return consultas.detalle(id);
    }

    @PutMapping("/{id}/dias/{diaId}")
    public EventoDetalle modificarDia(@PathVariable UUID id, @PathVariable UUID diaId,
                                      @Valid @RequestBody DiaGuardar peticion) {
        gestion.modificarDia(id, diaId, dia(peticion));
        return consultas.detalle(id);
    }

    @DeleteMapping("/{id}/dias/{diaId}")
    public EventoDetalle quitarDia(@PathVariable UUID id, @PathVariable UUID diaId) {
        gestion.quitarDia(id, diaId);
        return consultas.detalle(id);
    }

    // ------------------------------------------------------------------ traducción

    /** @param publicadoSiFalta lo que vale {@code publicado} si la petición no lo trae */
    private static GestionEventos.Datos datos(EventoGuardar p, boolean publicadoSiFalta) {
        EventoGuardar.Lugar l = p.lugar();
        EventoGuardar.Mensajeria m = p.mensajeria();
        return new GestionEventos.Datos(p.nombre(), p.descripcion(),
                p.publicado() == null ? publicadoSiFalta : p.publicado(),
                l == null ? null : new GestionEventos.Lugar(l.sede(), l.direccion(), l.mapsUrl(), l.lat(), l.lng()),
                m == null ? null : new GestionEventos.Mensajeria(m.recordatoriosMin(), m.qrMin(), m.encuestaPostMin(),
                        m.topeMensajesDia(), m.cierreRegistroMin(), m.recordarSinConfirmar()),
                p.info() == null ? List.of() : p.info().stream()
                        .map(i -> new GestionEventos.Info(tipo(i.tipo()), i.texto()))
                        .toList(),
                p.inscripcionWhatsapp(),
                p.plantillas() == null ? null : new PlantillasEvento(p.plantillas().confirmacion(),
                        p.plantillas().recordatorio(), p.plantillas().ubicacion(), p.plantillas().qr(),
                        p.plantillas().encuesta()));
    }

    private static EventoInfo.Tipo tipo(String tipo) {
        try {
            return EventoInfo.Tipo.valueOf(tipo.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Tipo de información desconocido: " + tipo
                    + " (valen UBICACION y HORARIO)");
        }
    }

    private static GestionEventos.Dia dia(DiaGuardar d) {
        return new GestionEventos.Dia(d.fecha(), d.inicio(), d.fin(), d.sede(), d.direccion(), d.mapsUrl(),
                d.lat(), d.lng());
    }
}
