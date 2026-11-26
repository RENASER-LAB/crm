package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasDeCuenta;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las cinco plantillas que una agenda necesita (spec 040, FR-29 y FR-31): su estado en el número de la agenda y el texto sugerido para crearlas
 * desde «Plantillas». Los <b>nombres</b> los escribe cada agenda; aquí solo hay las variables fijas y un texto neutro, sin nombre de marca.
 */
@Service
public class PlantillasDeAgenda {

    /** Las variables fijas de los avisos de la cita (FR-29). */
    static final List<String> VARIABLES = List.of("nombre (o «hola»)", "fecha y hora local", "responsable", "enlace (o «te lo enviamos antes»)");

    public record Estado(TipoDeAviso tipo, String nombre, String estado, List<String> variables, String textoSugerido, boolean conBoton) {
    }

    private final RepositorioDeCitas repositorio;
    private final PlantillasDeCuenta cuentas;
    private final CatalogoPlantillas catalogo;
    private final NumerosWhatsApp numeros;

    public PlantillasDeAgenda(RepositorioDeCitas repositorio, PlantillasDeCuenta cuentas, CatalogoPlantillas catalogo, NumerosWhatsApp numeros) {
        this.repositorio = repositorio;
        this.cuentas = cuentas;
        this.catalogo = catalogo;
        this.numeros = numeros;
    }

    @Transactional(readOnly = true)
    public List<Estado> deAgenda(UUID agendaId) {
        Agenda a = repositorio.agenda(agendaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa agenda."));
        if (a.cuentaId() == null) {
            throw new RechazoConCodigoException(409, "agenda_sin_numero", "La agenda no tiene número de WhatsApp: elige uno de la marca.");
        }
        return estados(a);
    }

    private List<Estado> estados(Agenda a) {
        boolean principal;
        try {
            principal = numeros.esPrincipal(a.cuentaId());
        } catch (NumerosWhatsApp.NoDisponible e) {
            throw new RechazoConCodigoException(409, "agenda_incompleta", "No pude consultar el número ahora: " + e.getMessage());
        }
        Map<String, PlantillasDeCuenta.Remota> remotas = Map.of();
        if (!principal) {
            try {
                remotas = cuentas.listar(a.cuentaId()).stream().collect(Collectors.toMap(PlantillasDeCuenta.Remota::nombre, r -> r, (x, y) -> x));
            } catch (PlantillasDeCuenta.Rechazada e) {
                throw new RechazoConCodigoException(409, "agenda_incompleta", e.getMessage());
            } catch (PlantillasDeCuenta.NoDisponible e) {
                throw new RechazoConCodigoException(409, "agenda_incompleta", "No pude consultar las plantillas del número ahora: " + e.getMessage());
            }
        }
        List<Estado> lista = new ArrayList<>();
        for (TipoDeAviso tipo : TipoDeAviso.values()) {
            String nombre = a.plantilla(tipo);
            String estado = principal ? delPrincipal(nombre) : traducir(nombre == null ? null : remotas.get(nombre));
            lista.add(new Estado(tipo, nombre, estado, variables(tipo), sugerido(tipo), tipo != TipoDeAviso.PREPARACION));
        }
        return lista;
    }

    /** El número principal usa la cuenta de WhatsApp por defecto del CRM: su estado está en el catálogo propio, no en el bot. */
    private String delPrincipal(String nombre) {
        if (nombre == null) return "NO_EXISTE";
        return catalogo.buscar(nombre).map(p -> switch (p.estado()) {
            case "APROBADA" -> "APROBADA";
            case "EN_REVISION" -> "PENDIENTE";
            default -> "RECHAZADA";
        }).orElse("NO_EXISTE");
    }

    /** @throws RechazoConCodigoException 409 {@code agenda_incompleta} si falta el número o alguna plantilla no está aprobada, diciendo cuál */
    public void exigirCompletas(Agenda a) {
        if (a.cuentaId() == null) {
            throw new RechazoConCodigoException(409, "agenda_incompleta", "Falta el número de WhatsApp de la agenda.");
        }
        List<String> faltan = estados(a).stream().filter(e -> !"APROBADA".equals(e.estado()))
                .map(e -> e.tipo().clave() + (e.nombre() == null ? " (sin nombre)" : " «" + e.nombre() + "» (" + e.estado() + ")")).toList();
        if (!faltan.isEmpty()) {
            throw new RechazoConCodigoException(409, "agenda_incompleta", "Faltan plantillas aprobadas en el número de la agenda: "
                    + String.join(", ", faltan) + ".");
        }
    }

    private static String traducir(PlantillasDeCuenta.Remota r) {
        if (r == null || r.estado() == null) return "NO_EXISTE";
        return switch (r.estado().toUpperCase(java.util.Locale.ROOT)) {
            case "APPROVED" -> "APROBADA";
            case "PENDING", "IN_APPEAL", "PENDING_DELETION" -> "PENDIENTE";
            default -> "RECHAZADA";
        };
    }

    private static List<String> variables(TipoDeAviso tipo) {
        return switch (tipo) {
            case PREPARACION -> List.of("nombre (o «hola»)", "texto de preparación");
            case REAGENDAR -> List.of("nombre (o «hola»)", "fecha y hora de la cita");
            default -> VARIABLES;
        };
    }

    /** Textos neutros: ningún nombre de marca; ninguno abre ni cierra con una variable (regla de Meta, meta/plantillas/README.md); la agenda los reemplaza por los suyos al crear la plantilla. */
    public static String sugerido(TipoDeAviso tipo) {
        return switch (tipo) {
            case CONFIRMACION -> "Hola {{1}}, tu cita quedó agendada para el {{2}} con {{3}}. Enlace: {{4}}. Te esperamos.";
            case RECORDATORIO_LARGO -> "Hola {{1}}, te recordamos tu cita de mañana: {{2}} con {{3}}. Enlace: {{4}}. Hasta mañana.";
            case RECORDATORIO_CORTO -> "Hola {{1}}, tu cita empieza pronto: {{2}} con {{3}}. Enlace: {{4}}. Hasta pronto.";
            case PREPARACION -> "Hola {{1}}, para tu cita ten en cuenta lo siguiente: {{2}}. Gracias.";
            case REAGENDAR -> "Hola {{1}}, no pudimos vernos en tu cita del {{2}}. Si quieres, elige otro horario.";
        };
    }
}
