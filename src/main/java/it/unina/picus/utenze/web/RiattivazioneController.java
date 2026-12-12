package it.unina.picus.utenze.web;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.applicazione.RiattivazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.RiattivazioneUtenze.Profilo;
import it.unina.picus.utenze.interno.applicazione.RiattivazioneUtenze.Riattivazione;

/** Il Banco riattiva un'OPT o un operatore revocato dalla scheda Account (#410). */
@RestController
class RiattivazioneController {

    private final RiattivazioneUtenze riattivazione;

    RiattivazioneController(RiattivazioneUtenze riattivazione) {
        this.riattivazione = riattivazione;
    }

    @PostMapping(value = "/api/opt/{id}/riattiva", produces = MediaType.APPLICATION_JSON_VALUE)
    RiattivazioneJson riattivaOpt(IdentitaAutenticata attore, @PathVariable UUID id) {
        return RiattivazioneJson.di(riattivazione.riattiva(attore, id, RuoloUtente.OPT));
    }

    @PostMapping(value = "/api/operatori/{id}/riattiva", produces = MediaType.APPLICATION_JSON_VALUE)
    RiattivazioneJson riattivaOperatore(IdentitaAutenticata attore, @PathVariable UUID id) {
        return RiattivazioneJson.di(riattivazione.riattiva(attore, id, RuoloUtente.OPERATORE));
    }

    /**
     * Esito per la scheda Account. Risponde {@code 200} anche se il nuovo link non parte: l'account è comunque
     * riattivato e il Banco può reinviare l'invito.
     *
     * @param accountId account riattivato, lo stesso di prima della revoca
     * @param stato stato dopo la riattivazione
     * @param profilo che cosa ritrova l'account nel profilo
     * @param invitoInviato vero se il nuovo link di attivazione è stato accettato dalla posta
     * @param erroreInvio vero se il nuovo link di attivazione non è partito
     * @param messaggio testo dell'esito per il Banco
     */
    record RiattivazioneJson(UUID accountId, StatoUtenza stato, Profilo profilo, boolean invitoInviato,
            boolean erroreInvio, String messaggio) {

        static RiattivazioneJson di(Riattivazione esito) {
            return new RiattivazioneJson(esito.accountId(), esito.stato(), esito.profilo(),
                    esito.invito() == Esito.INVIATO, esito.invito() == Esito.NON_RIUSCITO, messaggio(esito));
        }

        private static String messaggio(Riattivazione esito) {
            String riattivato = esito.ruolo() == RuoloUtente.OPT
                    ? "Organizzazione partner riattivata." : "Operatore riattivato.";
            String accesso = esito.stato() == StatoUtenza.ATTIVO
                    ? " Entra con un nuovo accesso e la password di prima."
                    : MessaggiInvito.nuovoLink(esito.invito());
            return riattivato + accesso + profiloSvuotato(esito);
        }

        private static String profiloSvuotato(Riattivazione esito) {
            if (esito.profilo() != Profilo.SVUOTATO) {
                return "";
            }
            return esito.ruolo() == RuoloUtente.OPT
                    ? " Il periodo di conservazione era finito: sede, foto e referente vanno inseriti di nuovo."
                    : " Il periodo di conservazione era finito: l'operatore riparte dal solo comune scelto dal Banco.";
        }
    }
}
