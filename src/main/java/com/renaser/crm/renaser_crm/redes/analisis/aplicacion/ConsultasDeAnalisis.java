package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.DetalleCuenta;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.DetalleFormato;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.FalloVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.FilaCuenta;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.LecturaVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.MarcaVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.MesVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.PublicacionVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.RitmoVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.Tablero;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.CalculoDeCuenta;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.FormatoCalculado;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Publicacion;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.PublicacionCalculada;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Ritmo;

/**
 * Arma el tablero y el detalle de una cuenta con lo guardado (FR-006: abrir la pantalla no consulta a Meta). El cálculo es del
 * dominio; esto solo lo une con lo guardado y le da la forma del contrato.
 */
@Service
public class ConsultasDeAnalisis {

    private final AlmacenDeContenido almacen;
    private final RegistroDeLecturas lecturas;
    private final Clock reloj;
    private final ZoneId zona;

    public ConsultasDeAnalisis(AlmacenDeContenido almacen, RegistroDeLecturas lecturas, Clock reloj, ZoneId zona) {
        this.almacen = almacen;
        this.lecturas = lecturas;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** @param marcaId si se pide, solo las cuentas de esa marca */
    public Tablero tablero(Dias dias, UUID marcaId) {
        List<CuentaGuardada> cuentas = almacen.cuentas(marcaId);
        List<FilaCuenta> filas = cuentas.stream().map(c -> fila(c, calculo(c, dias))).toList();
        return new Tablero(dias.valor(), lectura(cuentas), filas);
    }

    public Optional<DetalleCuenta> detalle(Red red, String cuentaId, Dias dias) {
        return almacen.cuenta(red, cuentaId).map(c -> {
            CalculoDeCuenta calculo = calculo(c, dias);
            Ritmo ritmo = calculo.ritmo();
            return new DetalleCuenta(dias.valor(), lectura(almacen.cuentas(null)), fila(c, calculo),
                    calculo.vecesVideoSobreFlyer(),
                    List.of(formato(calculo.formato(Formato.VIDEO)), formato(calculo.formato(Formato.FLYER))),
                    new RitmoVista(ritmo.porSemana(), ritmo.huecoMasLargoDias(), ritmo.diasSinPublicar(), ritmo.diaConMas(),
                            ritmo.porFormato().stream().map(f -> new Vistas.RitmoFormatoVista(f.formato(), f.porSemana(), f.porMes())).toList()),
                    calculo.evolucion().stream().map(m -> new MesVista(m.mes().toString(), m.reels(), m.medianaVistas())).toList());
        });
    }

    /** El cálculo de una cuenta, para quien lo necesite (la explicación). */
    public CalculoDeCuenta calculo(CuentaGuardada cuenta, Dias dias) {
        List<Publicacion> publicaciones = almacen.publicaciones(cuenta.red(), cuenta.id());
        return new CalculoDeCuenta(cuenta.red(), publicaciones, reloj.instant(), zona, dias);
    }

    private FilaCuenta fila(CuentaGuardada c, CalculoDeCuenta calculo) {
        FormatoCalculado video = calculo.formato(Formato.VIDEO);
        FormatoCalculado flyer = calculo.formato(Formato.FLYER);
        MarcaVista marca = c.marcaId() == null ? null : new MarcaVista(c.marcaId().toString(), c.marcaNombre());
        return new FilaCuenta(c.red(), c.id(), c.nombre(), marca, c.seguidores(), calculo.publicaciones(),
                video.interes(), flyer.interes(), video.alcance(), flyer.alcance(), video.vistas(), calculo.diasSinPublicar());
    }

    private DetalleFormato formato(FormatoCalculado f) {
        return new DetalleFormato(f.formato(), f.publicaciones(), f.interes(), f.alcance(), vistas(f.mejores()),
                vistas(f.peores()), vistas(f.todas()), f.comparables(), f.sePuedeExplicar());
    }

    private static List<PublicacionVista> vistas(List<PublicacionCalculada> lista) {
        return lista.stream().map(ConsultasDeAnalisis::vista).toList();
    }

    static PublicacionVista vista(PublicacionCalculada c) {
        Publicacion p = c.publicacion();
        return new PublicacionVista(p.id(), p.formato(), p.tipo().name(), p.publicadaEn(), p.primeraLinea(), p.enlace(),
                p.imagen(), c.interes(), c.vecesLoNormal(), p.cifras().alcance(), p.cifras().vistas(), p.cifras().guardados(),
                p.cifras().compartidos(), p.cifras().comentarios(), c.multiploVistas(), p.cifras().salida3s(),
                p.cifras().segundosVistos(), c.reciente(), c.pocaGente(), p.yaNoEsta());
    }

    private LecturaVista lectura(List<CuentaGuardada> cuentas) {
        List<FalloVista> fallos = cuentas.stream().filter(c -> c.ultimoFalloEn() != null)
                .map(c -> new FalloVista(c.red(), c.id(), c.nombre(), c.ultimoFalloMotivo(), c.ultimaCompleta())).toList();
        var ultimo = lecturas.ultimoIntento();
        String problema = ultimo.filter(u -> u.estado() == EstadoLectura.FALLIDA).map(RegistroDeLecturas.UltimoIntento::motivo).orElse(null);
        return new LecturaVista(lecturas.hayEnCurso(reloj.instant()), lecturas.ultimaCompleta().orElse(null), fallos, problema,
                ultimo.map(RegistroDeLecturas.UltimoIntento::avisoClave).orElse(null));
    }
}
