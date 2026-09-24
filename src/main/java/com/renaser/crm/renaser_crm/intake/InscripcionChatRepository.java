package com.renaser.crm.renaser_crm.intake;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface InscripcionChatRepository extends JpaRepository<InscripcionChat, String> {

    /** Las que llevan quietas desde antes de {@code limite} y todavía no tuvieron su recordatorio. */
    List<InscripcionChat> findByRecordadoEnIsNullAndActualizadoEnBefore(Instant limite);

    /**
     * Reclama el recordatorio antes de mandarlo: si dos instancias ven la misma fila, solo una
     * consigue el 1 y la otra no manda nada. Exige además que la fila siga en el paso que se vio
     * ({@code actualizadoEn}): si la persona contestó entretanto, ya no toca.
     *
     * @return 1 si esta llamada se lo quedó, 0 si no
     */
    @Modifying
    @Query("""
            update InscripcionChat i set i.recordadoEn = :ahora
            where i.telefono = :telefono and i.recordadoEn is null and i.actualizadoEn = :actualizadoEn""")
    int reclamarRecordatorio(@Param("telefono") String telefono, @Param("actualizadoEn") Instant actualizadoEn,
                             @Param("ahora") Instant ahora);
}
