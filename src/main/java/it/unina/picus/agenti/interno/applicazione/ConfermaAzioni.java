package it.unina.picus.agenti.interno.applicazione;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import it.unina.picus.agenti.interno.applicazione.EsecutoreAzione.CampoAzione;
import it.unina.picus.agenti.interno.applicazione.EsecutoreAzione.DescrizioneAzione;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti.StatoClient;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.EsitoAzioneNotificata;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Conferma e annullamento delle azioni preparate dagli assistenti: nella sessione di PICUS (notifica «Da confermare» o
 * pagina dell'azione) oppure nella chat, quando la persona risponde alla domanda di PICUS. Un'azione si vede e si
 * conferma solo dall'account e dal ruolo per cui è stata preparata, prima della scadenza, una volta sola, se
 * l'assistente è ancora collegato e il Banco non ha spento gli assistenti del ruolo né disattivato o tolto il dominio
 * dell'assistente. Dalla chat la conferma vale solo se arriva dallo stesso collegamento che ha preparato l'azione. Ogni
 * esito aggiorna la notifica, se c'è.
 *
 * <p>La riserva della conferma, l'effetto del modulo e il suo esito
 * condividono una transazione. Se la scrittura dell'esito fallisce, anche l'effetto viene annullato prima di
 * registrare il fallimento. Le attese di servizi esterni stanno prima della transazione. Una risposta tardiva conserva
 * avviso e rifiuto insieme. L'assistente riceve solo frasi prestabilite.</p>
 */
@Service
public class ConfermaAzioni {

    private static final Logger LOG = LoggerFactory.getLogger(ConfermaAzioni.class);
    private static final String ANNULLATA = "Annullata dall'utente in PICUS.";
    private static final String NEGATA = "PICUS non l'ha eseguita: il tuo account non può più fare questa azione.";
    private static final String ASSENTE = "PICUS non l'ha eseguita: quello a cui si riferiva non c'è più.";
    private static final String CAMBIATA = "PICUS non l'ha eseguita: la situazione è cambiata dopo la preparazione e "
            + "l'azione non è più possibile.";
    private static final String ERRORE = "PICUS non è riuscito a eseguire l'azione.";
    private static final String SCOLLEGATO = "L'assistente che l'ha preparata è stato scollegato: l'azione non si può "
            + "più confermare.";
    private static final String SPENTI = "Il Banco ha spento gli assistenti AI per il tuo ruolo: l'azione non si può "
            + "confermare.";
    private static final String ASSISTENTE_SPENTO = "Il Banco ha disattivato l'assistente che l'ha preparata: l'azione "
            + "non si può confermare. Puoi annullarla.";
    private static final String NON_CONSULTABILE = "I dati di questa azione non sono più consultabili dal tuo account.";
    private static final String DA_COMPLETARE = "Questa azione va completata nella sua pagina prima di confermarla.";

    private final ArchivioAzioni archivio;
    private final ArchivioAssistenti assistenti;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final Map<TipoAzione, EsecutoreAzione> esecutori = new EnumMap<>(TipoAzione.class);
    private final Clock clock;
    private final TransactionOperations transazioni;
    private final NotificheAssistentiApi notifiche;

    ConfermaAzioni(ArchivioAzioni archivio, ArchivioAssistenti assistenti,
            ServizioImpostazioniAssistenti impostazioni, List<EsecutoreAzione> esecutori, Clock clock,
            TransactionOperations transazioni, NotificheAssistentiApi notifiche) {
        this.notifiche = notifiche;
        this.archivio = archivio;
        this.assistenti = assistenti;
        this.impostazioni = impostazioni;
        this.clock = clock;
        this.transazioni = transazioni;
        for (EsecutoreAzione esecutore : esecutori) {
            if (this.esecutori.putIfAbsent(esecutore.tipo(), esecutore) != null) {
                throw new IllegalStateException("Azione eseguita da due componenti: " + esecutore.tipo());
            }
        }
    }

    /**
     * Azione come la vede l'account nella pagina di conferma.
     *
     * @param attore account della sessione
     * @param id identificativo dell'azione
     * @return l'azione; vuoto se non esiste o è di un altro account o ruolo
     */
    public Optional<VistaAzione> vista(IdentitaAutenticata attore, UUID id) {
        return propria(attore, id).map(azione -> vista(attore, azione, clock.instant()));
    }

    /**
     * Conferma ed esegue un'azione.
     *
     * @param attore account della sessione
     * @param id identificativo dell'azione
     * @param scritti valori dei campi del modulo; quelli che l'azione non dichiara si ignorano
     * @return esito della conferma
     */
    public EsitoConferma conferma(IdentitaAutenticata attore, UUID id, Map<String, String> scritti) {
        Optional<AzionePreparata> trovata = propria(attore, id);
        if (trovata.isEmpty()) {
            return EsitoConferma.nonTrovata();
        }
        AzionePreparata azione = trovata.get();
        Instant adesso = clock.instant();
        VistaAzione vista = vista(attore, azione, adesso);
        if (!vista.confermabile()) {
            return EsitoConferma.nonConfermabile(vista.motivo());
        }
        Map<String, String> campi = new HashMap<>();
        for (CampoAzione campo : vista.descrizione().campi()) {
            String valore = scritti.getOrDefault(campo.nome(), "").strip();
            if (campo.obbligatorio() && valore.isEmpty()) {
                return EsitoConferma.daCorreggere(campo.nome(), campo.etichetta() + ": campo obbligatorio.");
            }
            if (valore.length() > campo.massimo()) {
                return EsitoConferma.daCorreggere(campo.nome(),
                        campo.etichetta() + ": al massimo " + campo.massimo() + " caratteri.");
            }
            if (!valore.isEmpty()) {
                campi.put(campo.nome(), valore);
            }
        }
        return esegui(attore, azione, campi);
    }

    /**
     * Conferma senza modulo, dalla notifica o dall'elenco «Da confermare». L'azione che va completata nella sua pagina
     * non si conferma così.
     *
     * @param attore account della sessione
     * @param id identificativo dell'azione
     * @return esito della conferma
     */
    public EsitoConferma confermaSenzaModulo(IdentitaAutenticata attore, UUID id) {
        Optional<AzionePreparata> trovata = propria(attore, id);
        if (trovata.isEmpty()) {
            return EsitoConferma.nonTrovata();
        }
        if (trovata.get().tipo().daCompletare()) {
            return EsitoConferma.nonConfermabile(DA_COMPLETARE);
        }
        return conferma(attore, id, Map.of());
    }

    /**
     * Conferma un'azione con la risposta data nella chat, o la esegue subito se il suo tipo non chiede conferma.
     *
     * @param chiamata chiamata dell'assistente che porta la risposta
     * @param id identificativo dell'azione
     * @return esito; non trovata se l'azione l'ha preparata un altro collegamento
     */
    public EsitoConferma confermaDallaChat(ChiamataAssistente chiamata, UUID id) {
        if (!dalCollegamento(chiamata, id)) {
            return EsitoConferma.nonTrovata();
        }
        return confermaSenzaModulo(chiamata.identita(), id);
    }

    /**
     * Annulla un'azione con la risposta «no» data nella chat.
     *
     * @param chiamata chiamata dell'assistente che porta la risposta
     * @param id identificativo dell'azione
     * @return esito; non trovata se l'azione l'ha preparata un altro collegamento
     */
    public EsitoConferma annullaDallaChat(ChiamataAssistente chiamata, UUID id) {
        if (!dalCollegamento(chiamata, id)) {
            return EsitoConferma.nonTrovata();
        }
        return annulla(chiamata.identita(), id);
    }

    private boolean dalCollegamento(ChiamataAssistente chiamata, UUID id) {
        return archivio.azione(id).map(azione -> azione.collegamentoId().equals(chiamata.collegamento()))
                .orElse(false);
    }

    /**
     * Annulla un'azione in attesa.
     *
     * @param attore account della sessione
     * @param id identificativo dell'azione
     * @return esito: annullata, già conclusa o non trovata
     */
    public EsitoConferma annulla(IdentitaAutenticata attore, UUID id) {
        if (propria(attore, id).isEmpty()) {
            return EsitoConferma.nonTrovata();
        }
        boolean annullata = Boolean.TRUE.equals(transazioni.execute(tx -> {
            boolean riuscita = archivio.annulla(id, attore.accountId(), ANNULLATA, clock.instant());
            if (riuscita) {
                notifiche.concludiAzione(id, EsitoAzioneNotificata.ANNULLATA);
            }
            return riuscita;
        }));
        if (annullata) {
            return new EsitoConferma(EsitoConferma.Tipo.ANNULLATA, 200, ANNULLATA, null);
        }
        return EsitoConferma.nonConfermabile("L'azione non è più in attesa: non si può annullare.");
    }

    /**
     * Azioni dell'account che aspettano conferma, per la pagina «Assistenti AI».
     *
     * @param attore account della sessione
     * @return azioni in attesa, dalla più recente
     */
    public List<AzioneInAttesa> inAttesa(IdentitaAutenticata attore) {
        Map<String, String> nomi = new HashMap<>();
        return archivio.inAttesaDi(attore.accountId(), clock.instant()).stream()
                .filter(azione -> azione.ruolo() == attore.ruolo())
                .map(azione -> {
                    DescrizioneAzione descrizione = descrizione(attore, azione, StatoAzione.IN_ATTESA);
                    return new AzioneInAttesa(azione.id(), azione.tipo(), azione.tipo().etichetta(),
                            descrizione == null ? null : descrizione.titolo(),
                            nomi.computeIfAbsent(azione.collegamentoId(), this::nomeAssistente), azione.creataIl(),
                            azione.scadeIl());
                })
                .toList();
    }

    private EsitoConferma esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        try {
            Supplier<EsecutoreAzione.Esito> esecuzione = esecutori.get(azione.tipo()).predisponi(attore, azione, campi);
            return transazioni.execute(stato -> applica(attore, azione, esecuzione));
        } catch (CampiAzioneNonValidiException e) {
            return EsitoConferma.daCorreggere(e.campo(), e.getMessage());
        } catch (AzioneRespintaException e) {
            return nonRiuscita(azione, e.stato(), e.getMessage());
        } catch (SecurityException e) {
            return nonRiuscita(azione, 403, NEGATA);
        } catch (RisorsaRichiesteNonTrovataException e) {
            return nonRiuscita(azione, 404, ASSENTE);
        } catch (ConflittoRichiestaException e) {
            return nonRiuscita(azione, 409, CAMBIATA);
        } catch (RuntimeException e) {
            diagnostica(azione, e);
            return nonRiuscita(azione, 500, ERRORE);
        }
    }

    /** L’UPDATE condizionato mantiene la riserva solo fino al commit o al rollback dell’intera conferma. */
    private EsitoConferma applica(IdentitaAutenticata attore, AzionePreparata azione,
            Supplier<EsecutoreAzione.Esito> esecuzione) {
        String host = assistenti.collegamento(azione.collegamentoId())
                .map(collegamento -> collegamento.clientHost().toLowerCase(Locale.ROOT)).orElse("");
        if (!archivio.avvia(azione.id(), attore.accountId(), attore.ruolo(), host, clock.instant())) {
            return EsitoConferma.nonConfermabile("L’azione non può più essere confermata. Ricarica la pagina.");
        }
        var esito = esecuzione.get();
        var stato = esito.riuscita() ? StatoAzione.ESEGUITA : StatoAzione.NON_RIUSCITA;
        archivio.concludi(azione.id(), stato, esito.frase(), clock.instant());
        notifiche.concludiAzione(azione.id(), esito.riuscita() ? EsitoAzioneNotificata.ESEGUITA
                : EsitoAzioneNotificata.NON_RIUSCITA);
        var tipo = esito.riuscita() ? EsitoConferma.Tipo.ESEGUITA : EsitoConferma.Tipo.NON_RIUSCITA;
        return new EsitoConferma(tipo, esito.stato(), esito.frase(), null);
    }

    private EsitoConferma nonRiuscita(AzionePreparata azione, int stato, String frase) {
        try {
            boolean registrata = Boolean.TRUE.equals(transazioni.execute(tx -> {
                boolean respinta = archivio.respingi(azione.id(), frase, clock.instant());
                if (respinta) {
                    notifiche.concludiAzione(azione.id(), EsitoAzioneNotificata.NON_RIUSCITA);
                }
                return respinta;
            }));
            if (!registrata) {
                return EsitoConferma.nonConfermabile("L’azione non è più in attesa.");
            }
            return new EsitoConferma(EsitoConferma.Tipo.NON_RIUSCITA, stato, frase, null);
        } catch (RuntimeException e) {
            diagnostica(azione, e);
            return new EsitoConferma(EsitoConferma.Tipo.NON_RIUSCITA, 500, ERRORE, null);
        }
    }

    /** Il messaggio o la causa potrebbero contenere valori del modulo. */
    private static void diagnostica(AzionePreparata azione, RuntimeException e) {
        var traccia = e.getStackTrace();
        LOG.warn("Azione {} {} per account {}, eccezione {} in {}", azione.tipo(), azione.id(), azione.accountId(),
                e.getClass().getName(), traccia.length == 0 ? "origine sconosciuta" : traccia[0]);
    }

    private Optional<AzionePreparata> propria(IdentitaAutenticata attore, UUID id) {
        return archivio.azione(id).filter(azione -> azione.accountId().equals(attore.accountId())
                && azione.ruolo() == attore.ruolo());
    }

    private VistaAzione vista(IdentitaAutenticata attore, AzionePreparata azione, Instant adesso) {
        StatoAzione stato = azione.statoIl(adesso);
        Optional<Collegamento> collegamento = assistenti.collegamento(azione.collegamentoId());
        String assistente = collegamento.map(Collegamento::clientNome).orElse("Assistente scollegato");
        DescrizioneAzione descrizione = descrizione(attore, azione, stato);
        String motivo = null;
        if (stato == StatoAzione.IN_ATTESA) {
            if (collegamento.map(c -> c.revocatoIl() != null).orElse(true)) {
                motivo = SCOLLEGATO;
            } else if (!impostazioni.attivi(attore.ruolo())) {
                motivo = SPENTI;
            } else if (impostazioni.statoClient(URI.create(collegamento.get().clientId())) != StatoClient.AMMESSO) {
                motivo = ASSISTENTE_SPENTO;
            } else if (descrizione == null) {
                motivo = NON_CONSULTABILE;
            }
        }
        return new VistaAzione(azione.id(), azione.tipo().etichetta(), stato, descrizione, assistente,
                azione.creataIl(), azione.scadeIl(), azione.esitoIl(), azione.esito(),
                stato == StatoAzione.IN_ATTESA && motivo == null, motivo);
    }

    /** Descrizione dell'azione; per un'azione conclusa può mancare se i dati non sono più consultabili. */
    private DescrizioneAzione descrizione(IdentitaAutenticata attore, AzionePreparata azione, StatoAzione stato) {
        try {
            return esecutori.get(azione.tipo()).descrivi(attore, azione);
        } catch (SecurityException | NoSuchElementException e) {
            return null;
        } catch (RuntimeException e) {
            if (stato == StatoAzione.IN_ATTESA) {
                diagnostica(azione, e);
            }
            return null;
        }
    }

    private String nomeAssistente(String collegamentoId) {
        return assistenti.collegamento(collegamentoId).map(Collegamento::clientNome).orElse("Assistente");
    }

    /**
     * Azione nella pagina di conferma.
     *
     * @param id identificativo
     * @param etichetta nome dell'azione
     * @param stato stato visto ora
     * @param descrizione dati e campi; {@code null} se i dati non sono più consultabili
     * @param assistente nome dell'assistente che l'ha preparata
     * @param preparataIl istante della preparazione
     * @param scadeIl scadenza della conferma
     * @param esitoIl istante dell'esito; {@code null} finché non c'è
     * @param esito frase dell'esito; {@code null} finché non c'è
     * @param confermabile se l'account la può confermare adesso
     * @param motivo perché un'azione in attesa non si può confermare; {@code null} se si può
     */
    public record VistaAzione(UUID id, String etichetta, StatoAzione stato, DescrizioneAzione descrizione,
            String assistente, Instant preparataIl, Instant scadeIl, Instant esitoIl, String esito,
            boolean confermabile, String motivo) {
    }

    /**
     * Azione in attesa, in elenco.
     *
     * @param id identificativo
     * @param tipo azione
     * @param etichetta nome dell'azione
     * @param riepilogo titolo della pagina dell'azione; {@code null} se i dati non sono più consultabili
     * @param assistente nome dell'assistente che l'ha preparata
     * @param preparataIl istante della preparazione
     * @param scadeIl scadenza della conferma
     */
    public record AzioneInAttesa(UUID id, TipoAzione tipo, String etichetta, String riepilogo, String assistente,
            Instant preparataIl, Instant scadeIl) {
    }

    /**
     * Esito di una conferma o di un annullamento, con lo stato HTTP della risposta.
     *
     * @param tipo come è finita
     * @param stato stato HTTP: 200 per un'azione eseguita o annullata, 4xx o 5xx per le altre
     * @param messaggio frase da mostrare
     * @param campo campo da correggere; {@code null} se non riguarda un campo
     */
    public record EsitoConferma(Tipo tipo, int stato, String messaggio, String campo) {

        static EsitoConferma nonTrovata() {
            return new EsitoConferma(Tipo.NON_TROVATA, 404, "Azione non trovata.", null);
        }

        static EsitoConferma nonConfermabile(String motivo) {
            return new EsitoConferma(Tipo.NON_CONFERMABILE, 409, motivo, null);
        }

        static EsitoConferma daCorreggere(String campo, String messaggio) {
            return new EsitoConferma(Tipo.DA_CORREGGERE, 400, messaggio, campo);
        }

        /** Come è finita la richiesta dell'utente. */
        public enum Tipo {
            /** Confermata ed eseguita. */
            ESEGUITA,
            /** Annullata dall'utente. */
            ANNULLATA,
            /** Confermata, ma PICUS l'ha respinta: resta non riuscita. */
            NON_RIUSCITA,
            /** Un campo va corretto: l'azione resta in attesa. */
            DA_CORREGGERE,
            /** Non è in attesa, è scaduta, l'assistente è scollegato o disattivato, o il ruolo è spento. */
            NON_CONFERMABILE,
            /** Non esiste o non è dell'account. */
            NON_TROVATA
        }
    }
}
