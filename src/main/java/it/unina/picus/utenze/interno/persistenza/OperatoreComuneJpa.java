package it.unina.picus.utenze.interno.persistenza;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

/** Comune in cui un operatore lavora oltre a quello scelto dal Banco, indicato dall'operatore nel profilo. */
@Entity
@Table(name = "utenze_operatori_comuni")
public class OperatoreComuneJpa {
    @EmbeddedId
    private Chiave id;

    protected OperatoreComuneJpa() {}

    public OperatoreComuneJpa(UUID accountId, String comuneCodice) {
        this.id = new Chiave(accountId, comuneCodice);
    }

    public UUID getAccountId() { return id.accountId(); }
    public String getComuneCodice() { return id.comuneCodice(); }

    /** Chiave del comune associato al profilo. */
    @Embeddable
    public record Chiave(UUID accountId, String comuneCodice) implements Serializable {}
}
