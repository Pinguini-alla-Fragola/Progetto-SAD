package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/**
 * Reinvio del link di attivazione deciso dal Banco, per una OPT o un Operatore in attesa: prepara un nuovo link,
 * lo spedisce e registra l'esito. Se la posta lo accetta il nuovo link sostituisce i precedenti; se l'invio
 * fallisce l'utente conserva il link che aveva già ricevuto ({@link ConclusioneReinvio}).
 *
 * <p>Non apre una transazione propria: la preparazione e la registrazione dell'esito hanno ciascuna la sua, e
 * l'email parte fra le due, dopo il commit del nuovo link.</p>
 */
@Service
@Profile("!skeleton")
public class ReinvioInvitoBanco {

    private final AttivazioneUtenzaService attivazione;
    private final ConsegnaLinkAttivazione consegna;
    private final ConclusioneReinvio conclusione;

    ReinvioInvitoBanco(AttivazioneUtenzaService attivazione, ConsegnaLinkAttivazione consegna,
            ConclusioneReinvio conclusione) {
        this.attivazione = Objects.requireNonNull(attivazione);
        this.consegna = Objects.requireNonNull(consegna);
        this.conclusione = Objects.requireNonNull(conclusione);
    }

    /**
     * Reinvia il link all'account indicato.
     *
     * @param attore identità che chiede il reinvio, che deve essere il Banco
     * @param accountId account in attesa di attivazione
     * @param ruoloAtteso ruolo che l'account deve avere
     * @return esito della consegna del nuovo link
     * @throws it.unina.picus.utenze.api.UtenzaNonTrovataException se l'account non esiste
     * @throws it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account
     *         non è più in attesa di attivazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public Esito reinvia(IdentitaAutenticata attore, UUID accountId, RuoloUtente ruoloAtteso) {
        RegoleAccessoUtenze.verificaBanco(attore);
        DatiInvioAttivazione invito = attivazione.preparaReinvio(accountId, ruoloAtteso);
        Esito esito = consegna.consegna(invito);
        // la email è già partita: se la registrazione dell'esito ha un errore transitorio si ripete solo quella
        RiprovaTransitoria.esegui(() -> conclusione.concludi(accountId, invito, esito != Esito.NON_RIUSCITO));
        return esito;
    }
}
