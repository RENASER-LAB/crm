package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.dominio.CuerpoDePlantilla;
import com.renaser.crm.renaser_crm.difusiones.dominio.PublicoDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.dominio.ValoresDeVariables;
import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Lo que ve el operador antes de confirmar (FR-017): a cuántas personas les llegaría, cuántas quedan fuera y por qué, y el
 * mensaje de la plantilla ya llenado con el nombre de la primera persona (o uno de muestra). No escribe ni envía nada.
 */
@Service
public class VistaPreviaDeDifusion {

    /** El nombre con el que se llena el ejemplo: la consola lo reemplaza para mostrar el caso sin nombre. */
    public static final String NOMBRE_DE_MUESTRA = "Ana";

    public record Vista(int publico, PublicoDeDifusion.Fuera fuera, String ejemplo) {
    }

    private final ConsultaDeMarcas marcas;
    private final ElegirPlantilla plantillas;
    private final ArmarPublico armarPublico;
    private final ResolverEventoDeInvitacion eventos;

    public VistaPreviaDeDifusion(ConsultaDeMarcas marcas, ElegirPlantilla plantillas, ArmarPublico armarPublico,
                                 ResolverEventoDeInvitacion eventos) {
        this.eventos = eventos;
        this.marcas = marcas;
        this.plantillas = plantillas;
        this.armarPublico = armarPublico;
    }

    /**
     * @throws RecursoNoEncontradoException 404 si la marca no existe
     * @throws RechazoConCodigoException    422 {@code plantilla_no_aprobada}, {@code variables_invalidas} o
     *                                      {@code lista_desconocida}; 409 {@code evento_requerido}, {@code sin_campana_activa}
     *                                      o {@code sin_dia} (solo {@code invitacion_evento})
     */
    public Vista de(PedidoDeDifusion pedido) {
        marcas.marca(pedido.marcaId()).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        var plantilla = plantillas.exigir(pedido.cuentaId(), pedido.plantilla(), pedido.idioma());
        var oferta = eventos.de(pedido);
        var publico = armarPublico.armar(pedido.marcaId(), pedido.fuentes(), oferta.map(o -> pedido.eventoId()).orElse(null));
        String muestra = publico.personas().isEmpty() || publico.personas().getFirst().nombre().isBlank() ? NOMBRE_DE_MUESTRA
                : publico.personas().getFirst().nombre();
        // Una invitación lleva el texto de las invitaciones (nombre, evento y día); el resto, lo que escribió el operador.
        Map<String, String> llenas = oferta.isPresent()
                ? TextoDeInvitacion.armar(muestra, oferta.get().nombreEvento(), oferta.get().diaTexto()).variables()
                : valores(pedido, plantilla.variables()).para(muestra);
        return new Vista(publico.personas().size(), publico.fuera(), CuerpoDePlantilla.llenar(plantilla.cuerpo(), llenas));
    }

    /** @throws RechazoConCodigoException 422 {@code variables_invalidas} */
    static ValoresDeVariables valores(PedidoDeDifusion pedido, int cantidad) {
        try {
            return ValoresDeVariables.de(pedido.variables(), pedido.respaldoNombre(), cantidad);
        } catch (ValoresDeVariables.Invalidos e) {
            throw new RechazoConCodigoException(422, "variables_invalidas", e.getMessage());
        }
    }
}
