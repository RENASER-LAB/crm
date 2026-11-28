package com.renaser.crm.renaser_crm.grupos.web;

import com.renaser.crm.renaser_crm.grupos.aplicacion.AdministradoresDeGrupo;
import com.renaser.crm.renaser_crm.grupos.aplicacion.GestionPublicaciones;
import com.renaser.crm.renaser_crm.grupos.dominio.PublicacionDeGrupo;
import com.renaser.crm.renaser_crm.grupos.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion;
import com.renaser.crm.renaser_crm.shared.ErroresPorCampoException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * El calendario de publicaciones de grupo, sus administradoras y el interruptor del publicador (spec 044, G1, G2; tag {@code grupos-clases}
 * del contrato). Como el resto de {@code /api/admin*}: detrás de la clave del panel en Caddy y apagado sin {@code RENASER_GESTION_EVENTOS}.
 * No hay lógica aquí: cada ruta llama a un caso de uso.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class PublicacionesAdminController {

    /** Lo que llega de la consola: la hora es local, {@code YYYY-MM-DDTHH:mm}, en la zona del CRM. */
    public record Entrada(UUID grupoId, String fechaHora, TipoDePublicacion tipo, List<String> redacciones, UUID materialId,
                          Long expectedRevision) {
    }

    public record Activo(boolean activo) {
    }

    public record Duplicado(String fechaHora) {
    }

    /** Lo que ve la consola: sin teléfonos; {@code SIN_MARCAR} es lo entregado a quien ya se le recordó. */
    public record Vista(UUID id, UUID grupoId, String grupoNombre, String fechaHora, TipoDePublicacion tipo, List<String> redacciones,
                        UUID materialId, String estado, long revision) {
    }

    public record Calendario(boolean publicadorActivo, List<Vista> publicaciones) {
    }

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final GestionPublicaciones publicaciones;
    private final AdministradoresDeGrupo administradores;
    private final ZoneId zona;

    public PublicacionesAdminController(GestionPublicaciones publicaciones, AdministradoresDeGrupo administradores, ZoneId zona) {
        this.publicaciones = publicaciones;
        this.administradores = administradores;
        this.zona = zona;
    }

    @GetMapping("/campanas/{campanaId}/publicaciones-grupo")
    public Calendario listar(@PathVariable UUID campanaId, @RequestParam(required = false) String desde,
                             @RequestParam(required = false) String hasta, @RequestParam(required = false) UUID grupoId) {
        return new Calendario(publicaciones.publicadorActivo(campanaId),
                publicaciones.listar(campanaId, limite(desde, false), limite(hasta, true), grupoId).stream().map(this::vista).toList());
    }

    @PostMapping("/campanas/{campanaId}/publicaciones-grupo")
    @ResponseStatus(HttpStatus.CREATED)
    public Vista crear(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") String clave, @RequestBody Entrada e) {
        return vista(publicaciones.crear(campanaId, clave, cuerpo(e)));
    }

    @PutMapping("/publicaciones-grupo/{id}")
    public Vista cambiar(@PathVariable UUID id, @RequestBody Entrada e) {
        return vista(publicaciones.cambiar(id, cuerpo(e), e.expectedRevision()));
    }

    @DeleteMapping("/publicaciones-grupo/{id}")
    public Vista cancelar(@PathVariable UUID id, @RequestParam(required = false) Long expectedRevision) {
        return vista(publicaciones.cancelar(id));
    }

    @PostMapping("/publicaciones-grupo/{id}/duplicar")
    @ResponseStatus(HttpStatus.CREATED)
    public Vista duplicar(@PathVariable UUID id, @RequestHeader("Idempotency-Key") String clave, @RequestBody Duplicado d) {
        return vista(publicaciones.duplicar(id, clave, instante(d.fechaHora())));
    }

    @PutMapping("/campanas/{campanaId}/publicador")
    public GestionPublicaciones.EstadoDelPublicador publicador(@PathVariable UUID campanaId, @RequestBody Activo cuerpo) {
        return publicaciones.fijarPublicador(campanaId, cuerpo.activo());
    }

    /**
     * Un instante ({@code 2026-12-07T14:00:00Z}) o un día suelto ({@code 2026-12-07}), que es lo que manda la consola: el día se lee en la zona del CRM
     * y, como {@code hasta}, incluye todo ese día.
     */
    private Instant limite(String valor, boolean finDelDia) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            if (valor.strip().length() == 10) {
                java.time.LocalDate dia = java.time.LocalDate.parse(valor.strip());
                return (finDelDia ? dia.plusDays(1) : dia).atStartOfDay(zona).toInstant();
            }
            return Instant.parse(valor.strip());
        } catch (DateTimeParseException e) {
            throw new ErroresPorCampoException(Map.of(finDelDia ? "hasta" : "desde", "Escribe el día así: 2026-12-07."));
        }
    }

    private GestionPublicaciones.Cuerpo cuerpo(Entrada e) {
        return new GestionPublicaciones.Cuerpo(e.grupoId(), instante(e.fechaHora()), e.tipo(), e.redacciones(), e.materialId());
    }

    /** Una hora local sin zona se lee en la zona del CRM; una ilegible es un error por campo, no un 500. */
    private Instant instante(String fechaHora) {
        if (fechaHora == null || fechaHora.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(fechaHora.strip(), LOCAL).atZone(zona).toInstant();
        } catch (DateTimeParseException e) {
            throw new ErroresPorCampoException(Map.of("fechaHora", "Escribe la fecha y la hora así: 2026-12-07T09:00."));
        }
    }

    private Vista vista(PublicacionDeGrupo p) {
        String estado = p.estado() == EstadoDePublicacion.ENTREGADA && p.recordadaEn() != null ? "SIN_MARCAR" : p.estado().name();
        return new Vista(p.id(), p.grupoId(), publicaciones.nombreDelGrupo(p.grupoId()),
                LOCAL.format(p.programadaPara().atZone(zona)), p.tipo(), p.redacciones(), p.materialId(), estado, p.revision());
    }

    /** Un administrador al escribir ({@code telefono}) y al leer ({@code telefonoEnmascarado}). */
    public record Persona(String nombre, String telefono, String telefonoEnmascarado, Boolean activo) {
    }

    public record Administradores(Persona administradora, Persona segundoAdministrador) {
    }

    @GetMapping("/grupos-whatsapp/{id}/administradores")
    public Administradores administradores(@PathVariable UUID id) {
        return leer(administradores.de(id));
    }

    @PutMapping("/grupos-whatsapp/{id}/administradores")
    public Administradores fijarAdministradores(@PathVariable UUID id, @RequestBody Administradores cuerpo) {
        List<AdministradoresDeGrupo.Administrador> pedidos = new ArrayList<>();
        if (cuerpo.administradora() != null) {
            pedidos.add(escribir(1, cuerpo.administradora()));
        }
        if (cuerpo.segundoAdministrador() != null) {
            pedidos.add(escribir(2, cuerpo.segundoAdministrador()));
        }
        return leer(administradores.fijar(id, pedidos));
    }

    private static AdministradoresDeGrupo.Administrador escribir(int puesto, Persona p) {
        return new AdministradoresDeGrupo.Administrador(puesto, p.nombre(), p.telefono(), p.activo());
    }

    private static Administradores leer(List<AdministradoresDeGrupo.Administrador> lista) {
        Persona uno = null;
        Persona dos = null;
        for (AdministradoresDeGrupo.Administrador a : lista) {
            Persona p = new Persona(a.nombre(), null, AdministradoresDeGrupo.enmascarar(a.telefono()), a.activo());
            if (a.puesto() == 1) {
                uno = p;
            } else {
                dos = p;
            }
        }
        return new Administradores(uno, dos);
    }
}
