package it.unina.picus.monitoraggio.interno.persistenza;

import java.time.Instant;

import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Regole della finestra di rettifica di un tipo di scheda, salvate dal Banco: abilitazione, scadenza facoltativa e
 * revisione, che fa rifiutare il salvataggio di chi ha letto regole nel frattempo cambiate. Ogni tipo ha la propria
 * riga e la propria revisione.
 */
@Entity
@Table(name = "monitoraggio_finestre_rettifica")
public class FinestraRettificaJpa {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", length = 16)
    private TipoScheda tipo;

    @Column(name = "correzioni_abilitate", nullable = false)
    private boolean correzioniAbilitate;

    @Column(name = "scadenza_correzioni")
    private Instant scadenzaCorrezioni;

    @Version
    @Column(name = "versione_record", nullable = false)
    private long versioneRecord;

    /** Costruttore riservato a JPA. */
    protected FinestraRettificaJpa() {}

    /** {@return la revisione delle regole} */
    public long getVersioneRecord() {
        return versioneRecord;
    }

    /** {@return le regole come finestra del dominio} */
    public FinestraCorrezioni finestra() {
        return new FinestraCorrezioni(correzioniAbilitate, scadenzaCorrezioni);
    }

    /**
     * @param abilitate rettifiche ammesse
     * @param scadenza ultimo istante ammesso; {@code null} se non c'è
     */
    public void aggiornaCorrezioni(boolean abilitate, Instant scadenza) {
        this.correzioniAbilitate = abilitate;
        this.scadenzaCorrezioni = scadenza;
    }
}
