package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ContactoFicha;
import com.renaser.crm.renaser_crm.api.dto.ContactoPage;
import com.renaser.crm.renaser_crm.contactos.EtiquetasYNotas;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contactos para la consola ({@code /contactos}): la lista de personas, su ficha 360, y las
 * etiquetas y notas del equipo.
 *
 * <p><b>La clave de la ficha</b> ({@code {clave}}) es el id del contacto —un UUID v3 del teléfono,
 * ver {@link IndiceContactos#idDe}—, pero también vale el id de un asistente, de un interesado o de
 * una conversación: así cualquier lista enlaza con lo que ya tiene. La ficha devuelve siempre el id
 * del contacto, que es el que conviene guardar.
 *
 * <p>Mismas condiciones que {@link InteresadosAdminController}: detrás de la clave del panel
 * ({@code /api/admin*} en el {@code basic_auth} de Caddy) y apagado sin
 * {@code RENASER_GESTION_EVENTOS}. La ficha muestra el teléfono completo, como el detalle de una
 * conversación; la lista lo tapa.
 */
@RestController
@RequestMapping("/api/admin/contactos")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class ContactosAdminController {

    /** Cuerpo de {@code POST .../etiquetas}. */
    public record EtiquetaNueva(String etiqueta) {
    }

    /** Cuerpo de {@code POST .../notas}. {@code autor} es el nombre de Ajustes; vacío, «consola». */
    public record NotaNueva(String texto, String autor) {
    }

    /** Las etiquetas de una persona después del cambio. */
    public record EtiquetasDeContacto(List<String> etiquetas) {
    }

    private final ContactosService contactos;

    public ContactosAdminController(ContactosService contactos) {
        this.contactos = contactos;
    }

    /**
     * @param etapa       NUEVO, INTERESADO, INSCRITO, CONFIRMADO, ASISTIO, CITA, CLIENTE o PERDIDO; con
     *                    {@code eventoId}, la de ese evento; sin él, la más avanzada que siga viva
     * @param temperatura FRIO, TIBIO o CALIENTE
     * @param campanaId   solo quienes llegaron de esa campaña (con {@code eventoId}, en ese evento)
     */
    @GetMapping
    public ContactoPage listar(@RequestParam(required = false) String q,
                               @RequestParam(required = false) UUID eventoId,
                               @RequestParam(required = false) String etapa,
                               @RequestParam(required = false) String etiqueta,
                               @RequestParam(required = false) String temperatura,
                               @RequestParam(required = false) UUID campanaId,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "50") int size) {
        return contactos.listar(new ContactosService.Filtro(q, eventoId, valor(EtapaOportunidad.class, etapa, "etapa"),
                ContactosService.etiquetaParaFiltro(etiqueta), valor(Temperatura.class, temperatura, "temperatura"), campanaId),
                page, size);
    }

    /** Las etiquetas en uso, de la más usada a la menos: para sugerirlas al escribir. */
    @GetMapping("/etiquetas")
    public List<EtiquetasYNotas.EtiquetaUso> etiquetas() {
        return contactos.etiquetasEnUso();
    }

    @GetMapping("/{clave}")
    public ContactoFicha ficha(@PathVariable UUID clave) {
        return contactos.ficha(clave);
    }

    @PostMapping("/{clave}/etiquetas")
    public EtiquetasDeContacto etiquetar(@PathVariable UUID clave, @RequestBody EtiquetaNueva cuerpo) {
        return new EtiquetasDeContacto(contactos.etiquetar(clave, cuerpo == null ? null : cuerpo.etiqueta()));
    }

    @DeleteMapping("/{clave}/etiquetas/{etiqueta}")
    public EtiquetasDeContacto desetiquetar(@PathVariable UUID clave, @PathVariable String etiqueta) {
        return new EtiquetasDeContacto(contactos.desetiquetar(clave, etiqueta));
    }

    @PostMapping("/{clave}/notas")
    @ResponseStatus(HttpStatus.CREATED)
    public ContactoFicha.Nota anotar(@PathVariable UUID clave, @RequestBody NotaNueva cuerpo) {
        return contactos.anotar(clave, cuerpo == null ? null : cuerpo.texto(), cuerpo == null ? null : cuerpo.autor());
    }

    @DeleteMapping("/{clave}/notas/{notaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrarNota(@PathVariable UUID clave, @PathVariable UUID notaId) {
        contactos.borrarNota(clave, notaId);
    }

    static <E extends Enum<E>> E valor(Class<E> tipo, String crudo, String nombre) {
        if (crudo == null || crudo.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(tipo, crudo.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Valor desconocido para '" + nombre + "': " + crudo);
        }
    }
}
