package it.unina.picus.monitoraggio.interno.persistenza;

import java.time.Instant;

import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;

/**
 * Regole di una finestra di rettifica salvate dal Banco: abilitazione, scadenza facoltativa e revisione, che fa
 * rifiutare il salvataggio di chi ha letto regole nel frattempo cambiate.
 */
@MappedSuperclass
public abstract class FinestraRettificaJpa {

    @Column(name = "correzioni_abilitate", nullable = false)
    private boolean correzioniAbilitate;

    @Column(name = "scadenza_correzioni")
    private Instant scadenzaCorrezioni;

    @Version
    @Column(name = "versione_record", nullable = false)
    private long versioneRecord;

    /** Costruttore riservato a JPA. */
    protected FinestraRettificaJpa() {}

    /**
     * @param correzioniAbilitate correzioni ammesse
     * @param scadenzaCorrezioni ultimo istante ammesso; {@code null} se non c'è
     */
    protected FinestraRettificaJpa(boolean correzioniAbilitate, Instant scadenzaCorrezioni) {
        this.correzioniAbilitate = correzioniAbilitate;
        this.scadenzaCorrezioni = scadenzaCorrezioni;
    }

    public boolean isCorrezioniAbilitate() { return correzioniAbilitate; }
    public Instant getScadenzaCorrezioni() { return scadenzaCorrezioni; }
    public long getVersioneRecord() { return versioneRecord; }

    /** {@return le regole come finestra del dominio} */
    public FinestraCorrezioni finestra() {
        return new FinestraCorrezioni(correzioniAbilitate, scadenzaCorrezioni);
    }

    public void aggiornaCorrezioni(boolean abilitate, Instant scadenza) {
        this.correzioniAbilitate = abilitate;
        this.scadenzaCorrezioni = scadenza;
    }
}
