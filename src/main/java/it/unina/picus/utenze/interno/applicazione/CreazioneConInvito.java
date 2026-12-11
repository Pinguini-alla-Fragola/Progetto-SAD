package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;

/**
 * Crea una OPT o un Operatore e gli spedisce il link di attivazione, come fa il Banco dalla gestione degli account.
 *
 * <p>Non apre una transazione propria, come {@link ReinvioInvitoBanco}: la creazione ha la sua e l'email parte dopo
 * il commit, così il link è già valido. Se l'email non parte l'account esiste comunque e il Banco può reinviarlo.</p>
 */
@Service
public class CreazioneConInvito {

    private final RegistrazioneOptService registrazioneOpt;
    private final CreazioneOperatori creazioneOperatori;
    private final ConsegnaLinkAttivazione consegna;

    CreazioneConInvito(RegistrazioneOptService registrazioneOpt, CreazioneOperatori creazioneOperatori,
            ConsegnaLinkAttivazione consegna) {
        this.registrazioneOpt = Objects.requireNonNull(registrazioneOpt);
        this.creazioneOperatori = Objects.requireNonNull(creazioneOperatori);
        this.consegna = Objects.requireNonNull(consegna);
    }

    /**
     * Registra la OPT e le spedisce il link di attivazione.
     *
     * @param attore identità che crea l'account, che deve essere il Banco
     * @param comando anagrafica della OPT
     * @return account creato ed esito della consegna del link
     * @throws DatiOptNonValidiException se un campo è da correggere
     */
    public OptCreata creaOpt(IdentitaAutenticata attore, ComandoRegistrazioneOpt comando) {
        EsitoRegistrazioneOpt registrata = registrazioneOpt.registraOpt(attore, comando);
        return new OptCreata(registrata.accountId(), consegna.consegna(registrata.datiInvio()));
    }

    /**
     * Crea l'Operatore e gli spedisce il link di attivazione.
     *
     * @param attore identità che crea l'account, che deve essere il Banco
     * @param comando anagrafica dell'Operatore
     * @return Operatore creato ed esito della consegna del link
     * @throws DatiOperatoreNonValidiException se uno o più campi sono da correggere
     */
    public OperatoreInvitato creaOperatore(IdentitaAutenticata attore, ComandoCreaOperatore comando) {
        OperatoreCreato creato = creazioneOperatori.crea(attore, comando);
        return new OperatoreInvitato(creato, consegna.consegna(creato.invito()));
    }

    /**
     * OPT appena registrata.
     *
     * @param accountId account della OPT
     * @param esito esito della consegna del link di attivazione
     */
    public record OptCreata(UUID accountId, Esito esito) {}

    /**
     * Operatore appena creato.
     *
     * @param creato dati dell'Operatore
     * @param esito esito della consegna del link di attivazione
     */
    public record OperatoreInvitato(OperatoreCreato creato, Esito esito) {}
}
