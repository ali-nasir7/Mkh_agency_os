package com.mkh.agencyos.common.persistence;

import com.mkh.agencyos.common.ids.Ids;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Application-assigned UUID v7 primary key; {@link #isNew()} avoids a select-before-insert. */
@MappedSuperclass
public abstract class BaseEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id = Ids.newId();

    @Transient
    private boolean isNew = true;

    @Override
    public UUID getId() { return id; }

    @Override
    public boolean isNew() { return isNew; }

    @PostLoad
    @PostPersist
    void markNotNew() { this.isNew = false; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof BaseEntity other && getClass() == other.getClass() && id.equals(other.id));
    }

    @Override
    public int hashCode() { return id.hashCode(); }
}
