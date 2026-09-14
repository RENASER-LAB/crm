package com.renaser.crm.renaser_crm.shared;

import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * Base de las entidades de P2. Los UUID se generan en Java (V1 no usa {@code gen_random_uuid()}),
 * así que Spring Data vería el id no nulo y haría {@code merge} (un SELECT por cada save).
 * Implementando {@link Persistable} el insert es un insert.
 */
@MappedSuperclass
public abstract class EntidadBase implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    private boolean nuevo = true;

    protected EntidadBase() {
    }

    protected EntidadBase(UUID id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    @Override
    public UUID getId() {
        return id;
    }

    protected void setId(UUID id) {
        this.id = id;
    }

    @Override
    public boolean isNew() {
        return nuevo;
    }

    @PostPersist
    @PostLoad
    void yaNoEsNuevo() {
        this.nuevo = false;
    }

    @Override
    public boolean equals(Object otro) {
        if (this == otro) {
            return true;
        }
        if (!(otro instanceof EntidadBase e)) {
            return false;
        }
        return id != null && id.equals(e.id);
    }

    @Override
    public int hashCode() {
        return id == null ? 0 : id.hashCode();
    }
}
