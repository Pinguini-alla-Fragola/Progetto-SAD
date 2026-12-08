package it.unina.picus.richieste.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.utenze.api.RuoloUtente;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Riga dello storico dei cambi di stato di una pratica. Si scrive solo da
 * {@link RichiestaRepositoryJpa}, nella transazione che cambia lo stato, e non si modifica più.
 */
@Entity
@Table(name = "richieste_transizioni")
class TransizioneRichiestaJpa {
    @Id
    private UUID id;
    @Column(nullable = false)
    private UUID richiestaId;
    @Enumerated(EnumType.STRING)
    @Column(name = "stato_da", length = 20)
    private StatoRichiesta statoDa;
    @Enumerated(EnumType.STRING)
    @Column(name = "stato_a", nullable = false, length = 20)
    private StatoRichiesta statoA;
    private UUID attoreId;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private RuoloUtente ruoloAttore;
    @Column(nullable = false)
    private Instant avvenutaIl;

    protected TransizioneRichiestaJpa() {
    }

    TransizioneRichiestaJpa(UUID richiestaId, StatoRichiesta statoDa, StatoRichiesta statoA,
            OrigineTransizione origine) {
        this.id = UUID.randomUUID();
        this.richiestaId = richiestaId;
        this.statoDa = statoDa;
        this.statoA = statoA;
        this.attoreId = origine.attoreId();
        this.ruoloAttore = origine.ruolo();
        this.avvenutaIl = origine.avvenutaIl();
    }

    /** {@return autore e istante del cambio, come li ha registrati il comando} */
    OrigineTransizione origine() {
        return new OrigineTransizione(attoreId, ruoloAttore, avvenutaIl);
    }
}
