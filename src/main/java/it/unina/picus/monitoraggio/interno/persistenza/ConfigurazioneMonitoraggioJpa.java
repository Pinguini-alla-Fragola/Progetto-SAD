package it.unina.picus.monitoraggio.interno.persistenza;

import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "monitoraggio_configurazione")
public class ConfigurazioneMonitoraggioJpa {

    /** Identificativo dell'unica riga, imposto dal vincolo {@code check (id = 1)} di V24. */
    public static final short ID_UNICO = 1;

    @Id
    @Column(name = "id")
    private Short id;

    @Column(name = "correzioni_abilitate", nullable = false)
    private boolean correzioniAbilitate;

    @Column(name = "scadenza_correzioni")
    private Instant scadenzaCorrezioni;

    protected ConfigurazioneMonitoraggioJpa() {}

    public ConfigurazioneMonitoraggioJpa(Short id, boolean correzioniAbilitate, Instant scadenzaCorrezioni) {
        this.id = id;
        this.correzioniAbilitate = correzioniAbilitate;
        this.scadenzaCorrezioni = scadenzaCorrezioni;
    }

    public boolean isCorrezioniAbilitate() { return correzioniAbilitate; }
    public Instant getScadenzaCorrezioni() { return scadenzaCorrezioni; }

    public void aggiornaCorrezioni(boolean abilitate, Instant scadenza) {
        this.correzioniAbilitate = abilitate;
        this.scadenzaCorrezioni = scadenza;
    }
}
