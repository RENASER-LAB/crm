package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.AnalisisProperties;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.PedidoDeExplicacion.PublicacionDelPedido;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.CalculoDeCuenta;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Cifras;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.FormatoCalculado;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.PublicacionCalculada;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Sha256;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.ObjectMapper;

/**
 * «Explicar por qué» (spec 050, FR-031 a FR-037): arma lo que se le va a mandar a la IA (solo las mejores y las más flojas de esa
 * cuenta, con su texto y sus cifras ya calculadas) y lo deja en la cola; {@link ProcesarExplicaciones} lo atiende en segundo plano.
 *
 * <ul>
 *   <li>Con menos de 8 publicaciones del formato: {@code 422 pocas_publicaciones} (FR-037, AC-15).</li>
 *   <li>Pedirlo otra vez con las mismas cifras devuelve la ya guardada o en marcha; {@code regenerar} abre una nueva (FR-035).</li>
 * </ul>
 */
@Service
public class SolicitarExplicacion {

    static final int LARGO_DEL_TEXTO = 600;

    /** @param nueva falso si es la ya guardada o en marcha */
    public record Pedida(ExplicacionVista explicacion, boolean nueva) {
    }

    private final AnalisisProperties propiedades;
    private final AlmacenDeContenido contenido;
    private final ConsultasDeAnalisis consultas;
    private final AlmacenDeExplicaciones almacen;
    private final Explicaciones lectura;
    private final ObjectMapper json;
    private final Clock reloj;

    public SolicitarExplicacion(AnalisisProperties propiedades, AlmacenDeContenido contenido, ConsultasDeAnalisis consultas,
                                AlmacenDeExplicaciones almacen, Explicaciones lectura, ObjectMapper json, Clock reloj) {
        this.propiedades = propiedades;
        this.contenido = contenido;
        this.consultas = consultas;
        this.almacen = almacen;
        this.lectura = lectura;
        this.json = json;
        this.reloj = reloj;
    }

    public Pedida pedir(Red red, String cuentaId, Formato formato, Dias dias, boolean regenerar) {
        if (!propiedades.habilitado()) throw new RecursoNoEncontradoException("El análisis de contenido está apagado.");
        CuentaGuardada cuenta = contenido.cuenta(red, cuentaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta todavía no se ha leído."));
        CalculoDeCuenta calculo = consultas.calculo(cuenta, dias);
        FormatoCalculado calculado = calculo.formato(formato);
        if (!calculado.sePuedeExplicar() || calculado.mejores().isEmpty() && calculado.peores().isEmpty()) {
            throw new RechazoConCodigoException(422, "pocas_publicaciones",
                    "Todavía hay pocas publicaciones para sacar conclusiones.");
        }
        PedidoDeExplicacion pedido = armar(cuenta, calculado, dias);
        String huella = huella(red, cuentaId, formato, dias, pedido);

        Optional<FilaDeExplicacion> vigente = almacen.vigenteConHuella(red, cuentaId, formato, dias, huella);
        if (vigente.isPresent() && (!regenerar || vigente.get().estado().enMarcha())) {
            return new Pedida(lectura.vista(vigente.get()), false);
        }
        FilaDeExplicacion nueva = new FilaDeExplicacion(Uuid7.nuevo(), red, cuentaId, formato, dias, EstadoExplicacion.PENDIENTE,
                huella, null, null, pedido.publicaciones().size(), 0, json.writeValueAsString(pedido), null, null, reloj.instant(), null);
        almacen.crear(nueva);
        return new Pedida(lectura.vista(nueva), true);
    }

    /** Hasta 3 mejores y 3 peores, con las referencias P1 a P6 y solo las cifras que Meta dio. */
    private PedidoDeExplicacion armar(CuentaGuardada cuenta, FormatoCalculado f, Dias dias) {
        List<PublicacionDelPedido> lista = new ArrayList<>();
        agregar(lista, f.mejores(), "MEJOR");
        agregar(lista, f.peores(), "PEOR");
        Map<String, BigDecimal> medianas = new LinkedHashMap<>();
        poner(medianas, "interes", f.interes().valor());
        poner(medianas, "alcance", f.alcance().valor());
        LocalDate hasta = reloj.instant().atZone(LeerCuentas.LIMA).toLocalDate();
        return new PedidoDeExplicacion(cuenta.nombre(), hasta.minusDays(dias.valor()), hasta, medianas, lista);
    }

    private void agregar(List<PublicacionDelPedido> lista, List<PublicacionCalculada> origen, String grupo) {
        for (PublicacionCalculada c : origen) {
            Cifras k = c.publicacion().cifras();
            Map<String, BigDecimal> cifras = new LinkedHashMap<>();
            poner(cifras, "interes", c.interes());
            poner(cifras, "vecesLoNormal", c.vecesLoNormal());
            poner(cifras, "alcance", k.alcance() == null ? null : k.alcance().doubleValue());
            poner(cifras, "guardados", k.guardados() == null ? null : k.guardados().doubleValue());
            poner(cifras, "compartidos", k.compartidos() == null ? null : k.compartidos().doubleValue());
            poner(cifras, "comentarios", k.comentarios() == null ? null : k.comentarios().doubleValue());
            String texto = c.publicacion().texto() == null ? "" : c.publicacion().texto().strip();
            lista.add(new PublicacionDelPedido("P" + (lista.size() + 1), c.publicacion().id(), grupo,
                    c.publicacion().publicadaEn().atZone(LeerCuentas.LIMA).toLocalDate(),
                    texto.length() > LARGO_DEL_TEXTO ? texto.substring(0, LARGO_DEL_TEXTO) : texto, cifras, c.publicacion().imagen()));
        }
    }

    /** Una cifra nula no se manda. */
    private static void poner(Map<String, BigDecimal> mapa, String nombre, Double valor) {
        if (valor != null) mapa.put(nombre, BigDecimal.valueOf(valor).stripTrailingZeros());
    }

    /**
     * Resume lo que se manda salvo lo que cambia sin que cambien las cifras: las fechas del periodo (cada día) y la dirección de la
     * imagen, que es una URL firmada nueva en cada lectura de Meta.
     */
    private String huella(Red red, String cuentaId, Formato formato, Dias dias, PedidoDeExplicacion p) {
        List<PublicacionDelPedido> sinImagen = p.publicaciones().stream().map(x -> new PublicacionDelPedido(x.ref(),
                x.publicacionId(), x.grupo(), x.fecha(), x.texto(), x.cifras(), null)).toList();
        PedidoDeExplicacion sinFechas = new PedidoDeExplicacion(p.cuenta(), null, null, p.medianas(), sinImagen);
        return Sha256.sha256(red + "|" + cuentaId + "|" + formato + "|" + dias.valor() + "|" + json.writeValueAsString(sinFechas));
    }
}
