package it.unina.picus.monitoraggio.interno.persistenza;

import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Unica riga di configurazione del monitoraggio, con le regole delle rettifiche delle schede delle OPT. */
@Entity
@Table(name = "monitoraggio_configurazione")
public class ConfigurazioneMonitoraggioJpa extends FinestraRettificaJpa {

    /** Identificativo dell'unica riga, imposto dal vincolo {@code check (id = 1)} di V24. */
    public static final short ID_UNICO = 1;

    @Id
    @Column(name = "id")
    private Short id;

    protected ConfigurazioneMonitoraggioJpa() {}

    public ConfigurazioneMonitoraggioJpa(Short id, boolean correzioniAbilitate, Instant scadenzaCorrezioni) {
        super(correzioniAbilitate, scadenzaCorrezioni);
        this.id = id;
    }
}
