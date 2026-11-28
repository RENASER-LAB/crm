package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.aplicacion.SembradorDePlaybooks;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Spec 039, C4: si un evento real usa el slug de los playbooks, el sembrado no lo toca (hallazgo del verificador). */
class PlaybooksSlugOcupadoIT extends PruebaDeAltas {

    @Autowired SembradorDePlaybooks sembrador;

    @Test
    @DisplayName("un evento real con el slug «playbooks-de-fabrica» no se archiva ni recibe modelos")
    void eventoRealConElSlug() throws Exception {
        UUID campana = UUID.fromString(altaSimple("Evento real", enDias(40), "", false).get("campanaId").asString());
        UUID evento = jdbc.sql("select evento_id from crm.campana where id = ?").param(campana).query(UUID.class).single();
        jdbc.sql("update crm.evento set slug = 'playbooks-de-fabrica' where id = ?").param(evento).update();

        sembrador.sembrar();

        assertThat(jdbc.sql("select archivado_en is null from crm.evento where id = ?").param(evento)
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("select count(*) from crm.campana where playbook is not null").query(Long.class).single())
                .isZero();
    }
}
