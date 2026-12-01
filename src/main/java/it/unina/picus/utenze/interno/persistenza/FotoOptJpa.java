package it.unina.picus.utenze.interno.persistenza;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Foto profilo di un'OPT, già ridimensionata. Sta in una tabella a parte per non caricarla con il profilo. */
@Entity
@Table(name = "utenze_foto_opt")
public class FotoOptJpa {
    @Id
    private UUID accountId;
    private String tipoMime;
    private byte[] contenuto;

    protected FotoOptJpa() {
    }

    public FotoOptJpa(UUID accountId, String tipoMime, byte[] contenuto) {
        this.accountId = Objects.requireNonNull(accountId, "accountId obbligatorio");
        sostituisci(tipoMime, contenuto);
    }

    /**
     * Sostituisce l'immagine conservando la riga.
     *
     * @param nuovoTipoMime tipo dell'immagine
     * @param nuovoContenuto byte dell'immagine
     */
    public void sostituisci(String nuovoTipoMime, byte[] nuovoContenuto) {
        this.tipoMime = Objects.requireNonNull(nuovoTipoMime, "tipoMime obbligatorio");
        this.contenuto = Objects.requireNonNull(nuovoContenuto, "contenuto obbligatorio").clone();
    }

    public UUID getAccountId() { return accountId; }
    public String getTipoMime() { return tipoMime; }
    public byte[] getContenuto() { return contenuto.clone(); }
}
