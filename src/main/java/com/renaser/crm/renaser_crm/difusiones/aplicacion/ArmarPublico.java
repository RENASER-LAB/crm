package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.dominio.Permiso;
import com.renaser.crm.renaser_crm.difusiones.dominio.PublicoDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.dominio.PublicoDeDifusion.Candidato;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A quién le llega una difusión (FR-007 a FR-009): reúne a las personas de cada fuente elegida, en orden (primero las
 * listas, luego los inscritos de eventos anteriores) y deja que el dominio quite repetidos, bajas, postulantes y a quien no
 * aceptó. Solo lee: no escribe ni envía nada.
 */
@Service
public class ArmarPublico {

    /** Las fuentes elegidas: listas importadas de la marca y, si se pide, los inscritos de sus eventos anteriores. */
    public record Fuentes(List<UUID> listas, boolean inscritosAnteriores) {

        public Fuentes {
            listas = listas == null ? List.of() : listas.stream().distinct().toList();
        }

        public boolean vacia() {
            return listas.isEmpty() && !inscritosAnteriores;
        }
    }

    private final DifusionesJdbc jdbc;
    private final PostulantesConocidos postulantes;

    public ArmarPublico(DifusionesJdbc jdbc, PostulantesConocidos postulantes) {
        this.jdbc = jdbc;
        this.postulantes = postulantes;
    }

    public PublicoDeDifusion.Resultado armar(UUID marcaId, Fuentes fuentes) {
        return armar(marcaId, fuentes, null);
    }

    /**
     * @param eventoId el evento al que se invita (solo {@code invitacion_evento}): quien ya está inscrito ahí queda fuera;
     *                 nulo = no se excluye a nadie por inscrito
     * @throws RechazoConCodigoException 422 {@code lista_desconocida} si alguna lista no es de la marca
     */
    @Transactional(readOnly = true)
    public PublicoDeDifusion.Resultado armar(UUID marcaId, Fuentes fuentes, UUID eventoId) {
        if (jdbc.listasDeLaMarca(marcaId, fuentes.listas()) != fuentes.listas().size()) {
            throw new RechazoConCodigoException(422, "lista_desconocida", "Una de las listas no existe o es de otra marca.");
        }
        List<Candidato> candidatos = new ArrayList<>();
        for (var p : jdbc.personasDeListas(fuentes.listas())) {
            candidatos.add(new Candidato(p.telefono(), p.nombre(), p.acepto(),
                    Permiso.deImportacion(p.archivo(), p.fila(), marcaId, p.listaId(), p.importadoPor(), p.importadoEn(),
                            p.fechaAceptacion())));
        }
        if (fuentes.inscritosAnteriores()) {
            candidatos.addAll(inscritosAnteriores(marcaId));
        }
        return PublicoDeDifusion.armar(candidatos, jdbc.bajas(), postulantes.telefonos(),
                eventoId == null ? Set.of() : jdbc.inscritosDelEvento(eventoId));
    }

    /** Quien se inscribió en varios eventos cuenta una vez, con su consentimiento más reciente (llegan del más reciente). */
    private List<Candidato> inscritosAnteriores(UUID marcaId) {
        Map<String, Candidato> porTelefono = new LinkedHashMap<>();
        for (var i : jdbc.inscritosConConsentimiento(marcaId)) {
            porTelefono.putIfAbsent(i.telefono(), new Candidato(i.telefono(), i.nombre(), true,
                    Permiso.deInscrito(i.asistenteId(), i.textoVersion(), i.textoAceptado(), i.otorgadoEn())));
        }
        return new ArrayList<>(porTelefono.values());
    }
}
