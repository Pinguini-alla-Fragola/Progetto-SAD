package it.unina.picus.richieste.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;

/**
 * Entità JPA che conserva i dati e lo stato della richiesta di misura.
 *
 * <p>La relativa riga è usata per coordinare gli aggiornamenti concorrenti dei contatti.
 * L'aggiornamento persiste stato, assegnazione, accordo e motivo di annullamento sulla riga bloccata.
 * L'inserimento passa solo da {@link RichiestaRepositoryJpa#registra}, con SQL nativo e
 * l'identificativo assegnato dal dominio, per rendere idempotente l'invio.
 *
 * @see RichiestaRepositoryJpa#cercaPerAggiornamento(UUID)
 */
@Entity
@Table(name = "richieste")
public class RichiestaJpa {
    @Id
    private UUID id;
    private UUID titolareId;
    @Column(nullable = false)
    private long misuraId;
    private String comuneCodice;
    @Enumerated(EnumType.STRING)
    private TipoDestinatario tipoDestinatario;
    @Column(columnDefinition = "text")
    private String description;
    private Instant inviataIl;
    @Enumerated(EnumType.STRING)
    private StatoRichiesta stato = StatoRichiesta.CREATA;
    private UUID riferimentoInvio;

    @Column(columnDefinition = "text")
    private String motivoAnnullamento;

    /** Stato in cui si trovava la pratica quando è stata annullata; assente per gli annullamenti precedenti. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private StatoRichiesta statoPrimaAnnullamento;

    @Embedded
    private AccordoJpa accordo;

    @Column(name = "erogatore_id")
    private UUID erogatoreId;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private AmbitoContatto erogatoreAmbito;

    /** Numero facoltativo di persone di un nucleo, scritto solo all'invio; assente per le richieste precedenti. */
    private Integer personeNucleo;

    /** Istante dell'esito attuale; assente in lavorazione e per gli esiti precedenti allo storico. */
    private Instant esitoIl;

    /** Costruttore riservato a JPA. */
    protected RichiestaJpa() {
    }

    RichiestaDiMisura aDominio() {
        return new RichiestaDiMisura(id, titolareId, misuraId, tipoDestinatario,
                comuneCodice, description, inviataIl, stato, erogatoreId,
                accordo == null ? null : accordo.aDto(), riferimentoInvio, erogatoreAmbito, motivoAnnullamento,
                statoPrimaAnnullamento, personeNucleo, esitoIl);
    }

    /** {@return identificativo della richiesta} */
    UUID getId() {
        return id;
    }

    /** {@return identificativo della misura richiesta} */
    long getMisuraId() {
        return misuraId;
    }

    /** {@return codice del comune della richiesta} */
    String getComuneCodice() {
        return comuneCodice;
    }

    /** {@return tipo di destinatario della misura} */
    TipoDestinatario getTipoDestinatario() {
        return tipoDestinatario;
    }

    StatoRichiesta getStato() {
        return stato;
    }

    /** {@return account che eroga la misura, o null finché la richiesta non è assegnata} */
    UUID getErogatoreId() {
        return erogatoreId;
    }

    /** {@return istante dell'esito attuale, se la pratica ne ha uno con data nota} */
    Instant getEsitoIl() {
        return esitoIl;
    }

    /**
     * Salva la transizione sulla riga: un esito prende l'istante della transizione, che sostituisce quello di un
     * esito precedente.
     */
    void aggiorna(RichiestaDiMisura richiesta, Instant avvenutaIl) {
        stato = richiesta.stato();
        esitoIl = richiesta.statoPratica().esito() ? avvenutaIl : null;
        erogatoreId = richiesta.erogatoreId();
        erogatoreAmbito = richiesta.erogatoreAmbito();
        accordo = AccordoJpa.daDto(richiesta.accordo());
        motivoAnnullamento = richiesta.motivoAnnullamento();
        statoPrimaAnnullamento = richiesta.statoPrimaAnnullamento();
    }
}
