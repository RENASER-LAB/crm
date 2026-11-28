package com.renaser.crm.renaser_crm.tablero.aplicacion;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La carga manual del gasto (spec 043, FR-31, A-03): por campaña o por anuncio y día, en soles (Q-D6). Idempotente por {@code (campaña, anuncio,
 * día, origen)}: cargar el mismo día otra vez reemplaza el monto, no lo suma. Un monto negativo es 422. Lo cargado a mano gana: borra la fila de
 * Meta del mismo día para que no se cuente dos veces.
 */
@Service
public class CargarGasto {

    private final RepositorioDeGasto gasto;
    private final RepositorioDelTablero tablero;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    CargarGasto(RepositorioDeGasto gasto, RepositorioDelTablero tablero, AuditoriaService auditoria, Clock reloj) {
        this.gasto = gasto;
        this.tablero = tablero;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public void cargar(UUID campanaId, UUID varianteId, LocalDate dia, BigDecimal monto, String actor) {
        if (dia == null || monto == null || monto.signum() < 0 || monto.scale() > 2 && monto.stripTrailingZeros().scale() > 2) {
            throw new RechazoConCodigoException(422, "gasto_invalido", "Falta el día o el monto no es válido: va en soles, de 0 en adelante y con hasta dos decimales.");
        }
        var contexto = tablero.contexto(campanaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña."));
        if (varianteId != null && tablero.anuncios(campanaId).stream().noneMatch(a -> a.id().equals(varianteId))) {
            throw new RecursoNoEncontradoException("Ese anuncio no es de la campaña.");
        }
        gasto.guardar(contexto.marcaId(), campanaId, varianteId, null, dia, monto.setScale(2, RoundingMode.HALF_UP), "PEN", "MANUAL", actor, reloj.instant());
        gasto.quitarMeta(campanaId, varianteId, dia);
        auditoria.registrar(actor, Acciones.TABLERO_GASTO_CARGADO, "campana", campanaId, null,
                "campana=" + campanaId + "; anuncio=" + varianteId + "; dia=" + dia + "; monto=" + monto.setScale(2, RoundingMode.HALF_UP));
    }

    @Transactional(readOnly = true)
    public List<RepositorioDelTablero.Gasto> listar(UUID campanaId, LocalDate desde, LocalDate hasta) {
        tablero.contexto(campanaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña."));
        return gasto.deLaCampana(campanaId, desde, hasta);
    }
}
