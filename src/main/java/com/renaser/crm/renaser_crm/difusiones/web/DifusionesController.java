package com.renaser.crm.renaser_crm.difusiones.web;

import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ConfirmarDifusion;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ConsultarDifusiones;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ElegirPlantilla;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ImportarLista;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.PedidoDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.VistaPreviaDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import com.renaser.crm.renaser_crm.shared.NombreDeOperador;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Difusión con plantilla desde la consola (spec 046). Misma seguridad que la edición de eventos
 * ({@code EventosAdminController}): va bajo {@code /api/admin*}, detrás del {@code basic_auth} de Caddy, y solo existe con
 * {@code RENASER_GESTION_EVENTOS}; además nace apagada: se enciende con {@code RENASER_DIFUSIONES_HABILITADO}.
 */
@RestController
@RequestMapping("/api/admin/difusiones")
@ConditionalOnProperty(name = {"renaser.gestion-eventos", "renaser.difusiones.habilitado"}, havingValue = "true")
public class DifusionesController {

    private static final String ACTOR = "CONSOLA";

    private final ImportarLista importar;
    private final DifusionesJdbc listas;
    private final ElegirPlantilla plantillas;
    private final VistaPreviaDeDifusion vistaPrevia;
    private final ConfirmarDifusion confirmar;
    private final ConsultarDifusiones consultas;

    public DifusionesController(ImportarLista importar, DifusionesJdbc listas, ElegirPlantilla plantillas,
                                VistaPreviaDeDifusion vistaPrevia, ConfirmarDifusion confirmar, ConsultarDifusiones consultas) {
        this.importar = importar;
        this.listas = listas;
        this.plantillas = plantillas;
        this.vistaPrevia = vistaPrevia;
        this.confirmar = confirmar;
        this.consultas = consultas;
    }

    // ------------------------------------------------------------------ listas

    /** Con {@code simular=true} (el valor por defecto) devuelve el informe sin escribir nada. */
    @PostMapping("/listas")
    public InformeResponse importarLista(@RequestParam UUID marcaId, @RequestParam(required = false) String nombre,
                                         @RequestParam(defaultValue = "true") boolean simular,
                                         @RequestParam("archivo") MultipartFile archivo,
                                         @RequestHeader(value = "X-Operador", required = false) String operador) throws IOException {
        var i = importar.importar(marcaId, nombre, archivo.getOriginalFilename(), archivo.getBytes(), simular,
                NombreDeOperador.limpio(operador, ACTOR));
        return InformeResponse.de(i);
    }

    @GetMapping("/listas")
    public List<ListaResponse> listas(@RequestParam UUID marcaId) {
        return listas.listas(marcaId).stream().map(ListaResponse::de).toList();
    }

    // ------------------------------------------------------------------ plantillas

    /** Solo las APROBADAS del número; sin {@code cuentaId}, las del número principal. */
    @GetMapping("/plantillas")
    public List<PlantillaResponse> plantillas(@RequestParam(required = false) UUID cuentaId) {
        return plantillas.aprobadas(cuentaId).stream().map(PlantillaResponse::de).toList();
    }

    // ------------------------------------------------------------------ difusiones

    @PostMapping("/vista-previa")
    public VistaPreviaResponse vistaPrevia(@RequestBody DifusionRequest cuerpo) {
        return VistaPreviaResponse.de(vistaPrevia.de(cuerpo.aPedido()));
    }

    /** Crea la difusión y encola sus envíos; repetir la misma {@code Idempotency-Key} devuelve la misma y no duplica. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreadaResponse crear(@RequestHeader(value = "Idempotency-Key", required = false) String clave,
                                @RequestHeader(value = "X-Operador", required = false) String operador,
                                @RequestBody DifusionRequest cuerpo) {
        var c = confirmar.confirmar(cuerpo.aPedido(), clave, NombreDeOperador.limpio(operador, ACTOR));
        return new CreadaResponse(c.id(), c.publico());
    }

    @GetMapping
    public List<DifusionResponse> difusiones(@RequestParam UUID marcaId) {
        return consultas.de(marcaId).stream().map(c -> DifusionResponse.de(c, null)).toList();
    }

    @GetMapping("/{id}")
    public DifusionResponse difusion(@PathVariable UUID id) {
        var d = consultas.detalle(id);
        return DifusionResponse.de(d.cifras(), d.motivos());
    }

    // ------------------------------------------------------------------ DTO

    public record InformeResponse(boolean simulacion, @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS) UUID listaId, int filas, int aceptaron, int noAceptaron, int duplicados,
                                  int invalidos, int conBaja, List<FilaResponse> detalle) {
        static InformeResponse de(ImportarLista.Informe i) {
            return new InformeResponse(i.simulacion(), i.listaId(), i.filas(), i.aceptaron(), i.noAceptaron(), i.duplicados(),
                    i.invalidos(), i.conBaja(),
                    i.detalle().stream().map(f -> new FilaResponse(f.fila(), f.resultado().name(), f.motivo())).toList());
        }
    }

    public record FilaResponse(int fila, String resultado, @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS) String motivo) {
    }

    public record ListaResponse(UUID id, String nombre, String archivo, int aceptaron, java.time.Instant creadoEn) {
        static ListaResponse de(DifusionesJdbc.ListaResumen l) {
            return new ListaResponse(l.id(), l.nombre(), l.archivo(), l.aceptaron(), l.creadoEn());
        }
    }

    public record PlantillaResponse(String nombre, String idioma, String categoria, String cuerpo, int variables,
                                    List<String> botones) {
        static PlantillaResponse de(com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada a) {
            return new PlantillaResponse(a.nombre(), a.idioma(), a.categoria(), a.cuerpo(), a.variables(), a.botones());
        }
    }

    public record FuentesRequest(List<UUID> listas, boolean inscritosAnteriores) {
    }

    /** El cuerpo de la vista previa y de crear: es el mismo. {@code eventoId} es opcional: solo lo pide {@code invitacion_evento}. */
    public record DifusionRequest(UUID marcaId, UUID cuentaId, String plantilla, String idioma, Map<String, String> variables,
                                  String respaldoNombre, FuentesRequest fuentes, UUID eventoId) {
        PedidoDeDifusion aPedido() {
            var f = fuentes == null ? new FuentesRequest(List.of(), false) : fuentes;
            return new PedidoDeDifusion(marcaId, cuentaId, plantilla, idioma, variables, respaldoNombre,
                    new Fuentes(f.listas(), f.inscritosAnteriores()), eventoId);
        }
    }

    public record FueraResponse(int baja, int postulante, int noAcepto, int repetidos, int inscritos) {
    }

    public record VistaPreviaResponse(int publico, FueraResponse fuera, String ejemplo) {
        static VistaPreviaResponse de(VistaPreviaDeDifusion.Vista v) {
            return new VistaPreviaResponse(v.publico(),
                    new FueraResponse(v.fuera().baja(), v.fuera().postulante(), v.fuera().noAcepto(), v.fuera().repetidos(), v.fuera().inscritos()),
                    v.ejemplo());
        }
    }

    public record CreadaResponse(UUID id, int publico) {
    }

    /** {@code motivos} solo viene en el detalle de una; en la lista no se manda (el JSON omite los nulos). {@code respondieron} es nulo
     * (y se manda como {@code null}) si la difusión no es una invitación a un evento: no hay botón ligado. */
    public record DifusionResponse(UUID id, String plantilla, java.time.Instant creadoEn, String estado, int publico,
                                   int enviados, int noEnviados, int enEspera,
                                   @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS) Integer respondieron,
                                   Map<String, Integer> motivos) {
        static DifusionResponse de(ConsultarDifusiones.Cifras c, Map<String, Integer> motivos) {
            return new DifusionResponse(c.id(), c.plantilla(), c.creadoEn(), c.estado(), c.publico(), c.enviados(),
                    c.noEnviados(), c.enEspera(), c.respondieron(), motivos);
        }
    }
}
