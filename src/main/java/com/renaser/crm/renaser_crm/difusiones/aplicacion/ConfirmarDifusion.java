package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.dominio.Permiso;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc.EnvioNuevo;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.JsonDeDifusion;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El operador confirmó la difusión: se guarda y se deja un envío {@code PENDIENTE} por persona del público, cada uno con su
 * permiso congelado. No habla con el bot; eso lo hace {@link EnviarDifusiones} por tandas. Es idempotente por la clave
 * ({@code Idempotency-Key}): confirmar otra vez con la misma clave devuelve la misma difusión y no encola a nadie de nuevo
 * (FR-009, AC-06), y la base tiene una sola fila por persona y difusión.
 */
@Service
public class ConfirmarDifusion {

    private static final int MAXIMO_CLAVE = 200;

    /** @param publico cuántas personas tiene la difusión (los envíos encolados) */
    public record Confirmada(UUID id, int publico) {
    }

    private final DifusionesJdbc jdbc;
    private final JsonDeDifusion json;
    private final ConsultaDeMarcas marcas;
    private final ElegirPlantilla plantillas;
    private final ArmarPublico armarPublico;
    private final ResolverEventoDeInvitacion eventos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public ConfirmarDifusion(DifusionesJdbc jdbc, JsonDeDifusion json, ConsultaDeMarcas marcas, ElegirPlantilla plantillas,
                             ArmarPublico armarPublico, ResolverEventoDeInvitacion eventos, AuditoriaService auditoria,
                             Clock reloj) {
        this.eventos = eventos;
        this.jdbc = jdbc;
        this.json = json;
        this.marcas = marcas;
        this.plantillas = plantillas;
        this.armarPublico = armarPublico;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /**
     * @throws RecursoNoEncontradoException 404 si la marca no existe
     * @throws RechazoConCodigoException    400 {@code clave_requerida}; 409 {@code marca_archivada}; 422 {@code sin_fuentes},
     *                                      {@code sin_publico}, {@code plantilla_no_aprobada}, {@code variables_invalidas}
     *                                      o {@code lista_desconocida}; 409 también {@code evento_requerido},
     *                                      {@code sin_campana_activa} y {@code sin_dia} (solo {@code invitacion_evento})
     */
    @Transactional
    public Confirmada confirmar(PedidoDeDifusion pedido, String clave, String actor) {
        if (clave == null || clave.isBlank() || clave.length() > MAXIMO_CLAVE) {
            throw new RechazoConCodigoException(400, "clave_requerida",
                    "Falta la cabecera Idempotency-Key (hasta " + MAXIMO_CLAVE + " letras).");
        }
        var existente = jdbc.difusionPorClave(clave.strip());
        if (existente.isPresent()) {
            return new Confirmada(existente.get().id(), jdbc.cuantosEnvios(existente.get().id()));
        }
        var marca = marcas.marca(pedido.marcaId()).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        if (marca.archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para enviar.");
        }
        if (pedido.fuentes().vacia()) {
            throw new RechazoConCodigoException(422, "sin_fuentes", "Elige a quién le llega: una lista o los inscritos anteriores.");
        }
        var plantilla = plantillas.exigir(pedido.cuentaId(), pedido.plantilla(), pedido.idioma());
        var oferta = eventos.de(pedido);
        if (oferta.isEmpty()) {
            VistaPreviaDeDifusion.valores(pedido, plantilla.variables());
        }
        var publico = armarPublico.armar(pedido.marcaId(), pedido.fuentes(), oferta.map(o -> pedido.eventoId()).orElse(null));
        if (publico.personas().isEmpty()) {
            throw new RechazoConCodigoException(422, "sin_publico", "Nadie califica para recibir este mensaje.");
        }

        Instant ahora = reloj.instant();
        UUID id = Uuid7.nuevo();
        Map<String, Object> fuentes = new LinkedHashMap<>();
        fuentes.put("listas", pedido.fuentes().listas());
        fuentes.put("inscritosAnteriores", pedido.fuentes().inscritosAnteriores());
        boolean nueva = jdbc.insertarDifusion(id, pedido.marcaId(), pedido.cuentaId(), pedido.plantilla(), pedido.idioma(),
                json.texto(pedido.variables()), pedido.respaldoNombre() == null ? null : pedido.respaldoNombre().strip(),
                json.texto(fuentes), oferta.map(o -> pedido.eventoId()).orElse(null), oferta.map(o -> o.campanaCodigo()).orElse(null),
                clave.strip(), actor, ahora);
        if (!nueva) {
            // Otra petición con la misma clave ganó por un instante: es la misma difusión.
            var ganadora = jdbc.difusionPorClave(clave.strip()).orElseThrow();
            return new Confirmada(ganadora.id(), jdbc.cuantosEnvios(ganadora.id()));
        }
        for (var p : publico.personas()) {
            Permiso permiso = p.permiso();
            jdbc.insertarEnvio(id, new EnvioNuevo(Uuid7.nuevo(), p.telefono(), p.nombre() == null ? "" : p.nombre(),
                    permiso.origen().name(), json.texto(permiso.evidencia()), permiso.texto(), permiso.version(),
                    permiso.aceptadoEn()), ahora);
        }
        int encolados = jdbc.cuantosEnvios(id);
        auditoria.registrar(actor, Acciones.DIFUSION_CREADA, "difusion", id, null,
                "plantilla=" + pedido.plantilla() + "; publico=" + encolados);
        return new Confirmada(id, encolados);
    }
}
