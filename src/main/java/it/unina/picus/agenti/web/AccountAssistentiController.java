package it.unina.picus.agenti.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni;
import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.AzioneInAttesa;
import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.EsitoConferma;
import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * La scheda «Assistenti AI» del profilo o delle impostazioni: le azioni da confermare, l'indirizzo da dare
 * all'assistente e gli assistenti collegati, con conferma e annullamento delle azioni senza lasciare la scheda.
 */
@RestController
class AccountAssistentiController {

    /** Percorso delle azioni da confermare o annullare. */
    static final String AZIONI = "/api/assistenti/azioni";
    /** Percorso della scheda dell'account. */
    static final String ACCOUNT = "/api/assistenti/account";

    private final ServizioCollegamenti collegamenti;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final IndirizziAssistenti indirizzi;
    private final ConfermaAzioni confermaAzioni;

    AccountAssistentiController(ServizioCollegamenti collegamenti, ServizioImpostazioniAssistenti impostazioni,
            IndirizziAssistenti indirizzi, ConfermaAzioni confermaAzioni) {
        this.collegamenti = collegamenti;
        this.impostazioni = impostazioni;
        this.indirizzi = indirizzi;
        this.confermaAzioni = confermaAzioni;
    }

    @GetMapping(value = ACCOUNT, produces = MediaType.APPLICATION_JSON_VALUE)
    SchedaJson scheda(IdentitaAutenticata attore) {
        return new SchedaJson(impostazioni.attivi(attore.ruolo()), indirizzi.risorsa(),
                collegamenti.miei(attore).stream().map(CollegamentiAssistentiController.CollegamentoJson::da).toList(),
                confermaAzioni.inAttesa(attore).stream().map(DaConfermareJson::da).toList());
    }

    @PostMapping(value = AZIONI + "/{id}/conferma", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<EsitoJson> conferma(@PathVariable UUID id, IdentitaAutenticata attore) {
        return EsitoJson.risposta(confermaAzioni.confermaSenzaModulo(attore, id));
    }

    @PostMapping(value = AZIONI + "/{id}/annullamento", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<EsitoJson> annulla(@PathVariable UUID id, IdentitaAutenticata attore) {
        return EsitoJson.risposta(confermaAzioni.annulla(attore, id));
    }

    /**
     * La scheda dell'account.
     *
     * @param attivi se il Banco ha acceso gli assistenti per il ruolo
     * @param indirizzo indirizzo del server MCP da dare all'assistente
     * @param collegati assistenti collegati
     * @param daConfermare azioni in attesa di conferma, dalla più recente
     */
    record SchedaJson(boolean attivi, String indirizzo,
            List<CollegamentiAssistentiController.CollegamentoJson> collegati, List<DaConfermareJson> daConfermare) {
    }

    /**
     * Un'azione da confermare.
     *
     * @param id identificativo
     * @param tipo strumento che l'ha preparata
     * @param etichetta nome dell'azione
     * @param riepilogo cosa farà; {@code null} se i dati non sono più consultabili
     * @param assistente nome dell'assistente
     * @param preparataIl preparazione
     * @param scadeIl scadenza
     * @param completa se va completata nella pagina prima di confermarla
     * @param pagina pagina dell'azione
     */
    record DaConfermareJson(UUID id, String tipo, String etichetta, String riepilogo, String assistente,
            Instant preparataIl, Instant scadeIl, boolean completa, String pagina) {

        static DaConfermareJson da(AzioneInAttesa azione) {
            return new DaConfermareJson(azione.id(), azione.tipo().strumento(), azione.etichetta(), azione.riepilogo(),
                    azione.assistente(), azione.preparataIl(), azione.scadeIl(), azione.tipo().daCompletare(),
                    PagineAzioniController.PAGINA + "/" + azione.id());
        }
    }

    /**
     * Esito di una conferma o di un annullamento.
     *
     * @param esito {@code ESEGUITA}, {@code ANNULLATA}, {@code NON_RIUSCITA}, {@code NON_CONFERMABILE},
     *        {@code DA_CORREGGERE} o {@code NON_TROVATA}
     * @param messaggio frase da mostrare
     */
    record EsitoJson(String esito, String messaggio) {

        static ResponseEntity<EsitoJson> risposta(EsitoConferma esito) {
            return ResponseEntity.status(esito.stato()).body(new EsitoJson(esito.tipo().name(), esito.messaggio()));
        }
    }
}
