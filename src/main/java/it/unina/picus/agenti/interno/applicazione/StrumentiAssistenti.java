package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Service;

import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.EsitoConferma;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.registro.api.AnnotazioniApi;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Gli strumenti degli assistenti, divisi per ruolo, e la loro esecuzione. Ogni chiamata lascia una voce nel registro
 * delle operazioni con il nome dello strumento e l'esito, mai gli argomenti o il risultato. I rifiuti dei moduli
 * (accesso negato, dato assente, valori non accettati) tornano all'assistente come frasi fisse, mai con il messaggio
 * dell'eccezione; un errore inatteso torna come messaggio generico e i dettagli restano nel log.
 */
@Service
public class StrumentiAssistenti {

    /** Codice dell'operazione nel registro. */
    public static final String OPERAZIONE = "ASSISTENTE_STRUMENTO";

    private static final Logger LOG = LoggerFactory.getLogger(StrumentiAssistenti.class);
    private static final Pattern FORMA_NOME = Pattern.compile("[a-z][a-z0-9_]{2,63}");
    private static final String NON_DISPONIBILE = "Strumento non disponibile per questo account.";
    private static final String NON_CONSULTABILE = "Questo dato non è consultabile dal tuo account.";
    private static final String NON_TROVATO = "Non c'è niente con questo identificativo tra i dati del tuo account.";
    private static final String RIFIUTATO = "PICUS non accetta questi valori: controlla gli argomenti e riprova.";

    /** Codice nel registro della conferma di un'azione. */
    public static final String CONFERMATA = "ASSISTENTE_AZIONE_CONFERMATA";
    /** Codice nel registro dell'annullamento di un'azione. */
    public static final String ANNULLATA = "ASSISTENTE_AZIONE_ANNULLATA";

    private final Map<String, StrumentoAssistente> perNome = new TreeMap<>();
    private final AnnotazioniApi registro;
    private final Clock clock;
    private final ConfermaAzioni conferme;

    StrumentiAssistenti(List<StrumentoAssistente> strumenti, AnnotazioniApi registro, Clock clock,
            ConfermaAzioni conferme) {
        this.registro = registro;
        this.clock = clock;
        this.conferme = conferme;
        for (StrumentoAssistente strumento : strumenti) {
            if (!FORMA_NOME.matcher(strumento.nome()).matches()) {
                throw new IllegalStateException("Nome di strumento non valido: " + strumento.nome());
            }
            if (perNome.putIfAbsent(strumento.nome(), strumento) != null) {
                throw new IllegalStateException("Strumento dichiarato due volte: " + strumento.nome());
            }
        }
    }

    /** @return tutti gli strumenti, in ordine di nome */
    public List<StrumentoAssistente> tutti() {
        return List.copyOf(perNome.values());
    }

    /**
     * @param ruolo ruolo dell'account
     * @return strumenti del ruolo, in ordine di nome
     */
    public List<StrumentoAssistente> per(RuoloUtente ruolo) {
        return perNome.values().stream().filter(strumento -> strumento.ruoli().contains(ruolo)).toList();
    }

    /**
     * @param ruolo ruolo dell'account
     * @param nome nome dello strumento
     * @return lo strumento, se esiste ed è del ruolo
     */
    public Optional<StrumentoAssistente> trova(RuoloUtente ruolo, String nome) {
        return Optional.ofNullable(nome == null ? null : perNome.get(nome))
                .filter(strumento -> strumento.ruoli().contains(ruolo));
    }

    /**
     * @param nome nome dello strumento
     * @return ambito che lo strumento richiede; vuoto per uno strumento che non esiste
     */
    public Optional<Ambito> ambitoDi(String nome) {
        return Optional.ofNullable(nome == null ? null : perNome.get(nome)).map(StrumentoAssistente::ambito);
    }

    /**
     * Esegue uno strumento per conto dell'account della chiamata.
     *
     * @param chiamata chi chiama
     * @param nome nome dello strumento
     * @param argomenti argomenti ricevuti
     * @return risultato o messaggio di errore per il modello
     */
    public EsitoStrumento esegui(ChiamataAssistente chiamata, String nome, Map<String, Object> argomenti) {
        RuoloUtente ruolo = chiamata.identita().ruolo();
        Optional<StrumentoAssistente> trovato = trova(ruolo, nome);
        if (trovato.isEmpty()) {
            annota(chiamata, null, 404);
            return EsitoStrumento.fallito(NON_DISPONIBILE);
        }
        StrumentoAssistente strumento = trovato.get();
        if (!chiamata.concede(strumento.ambito())) {
            annota(chiamata, strumento.nome(), 403);
            return EsitoStrumento.fallito("Per questo strumento serve il permesso «" + strumento.ambito().descrizione()
                    + "»: ricollega l'assistente a PICUS e concedilo.");
        }
        try {
            ArgomentiStrumento letti = new ArgomentiStrumento(argomenti).soloTra(nomiArgomenti(strumento));
            Object dati = strumento.esegui(chiamata, letti);
            annota(chiamata, strumento.nome(), 200);
            if (dati instanceof ConfermaInChat conferma) {
                return EsitoStrumento.daConfermare(conferma);
            }
            if (dati instanceof AzioneImmediata immediata) {
                return eseguiSubito(chiamata, immediata);
            }
            return EsitoStrumento.riuscito(dati);
        } catch (StrumentoNonEseguibileException e) {
            annota(chiamata, strumento.nome(), e.stato());
            return EsitoStrumento.fallito(e.getMessage());
        } catch (SecurityException e) {
            diagnostica(strumento, e, Level.INFO);
            annota(chiamata, strumento.nome(), 403);
            return EsitoStrumento.fallito(NON_CONSULTABILE);
        } catch (NoSuchElementException e) {
            diagnostica(strumento, e, Level.INFO);
            annota(chiamata, strumento.nome(), 404);
            return EsitoStrumento.fallito(NON_TROVATO);
        } catch (IllegalArgumentException e) {
            diagnostica(strumento, e, Level.INFO);
            annota(chiamata, strumento.nome(), 400);
            return EsitoStrumento.fallito(RIFIUTATO);
        } catch (RuntimeException e) {
            diagnostica(strumento, e, Level.ERROR);
            annota(chiamata, strumento.nome(), 500);
            return EsitoStrumento.fallito("PICUS non è riuscito a rispondere. Riprova tra poco.");
        }
    }

    /**
     * Annota la chiamata a uno strumento respinta prima di arrivare a {@link #esegui}.
     *
     * @param chiamata chi chiama
     * @param nome nome di uno strumento di PICUS; {@code null} se non esiste, mai il testo ricevuto
     * @param stato stato HTTP del rifiuto
     */
    public void annotaRifiuto(ChiamataAssistente chiamata, String nome, int stato) {
        annota(chiamata, nome, stato);
    }

    /**
     * Esegue la risposta che la persona ha dato nella chat alla domanda di conferma.
     *
     * @param chiamata chiamata dell'assistente che riporta la risposta
     * @param azione identificativo dell'azione
     * @param confermata {@code true} se la persona ha confermato
     * @return esito per il modello
     */
    public EsitoStrumento rispostaDallaChat(ChiamataAssistente chiamata, UUID azione, boolean confermata) {
        EsitoConferma esito = confermata ? conferme.confermaDallaChat(chiamata, azione)
                : conferme.annullaDallaChat(chiamata, azione);
        annotaAzione(chiamata, confermata ? CONFERMATA : ANNULLATA, esito.stato(), azione);
        return esitoAzione(azione, esito);
    }

    private EsitoStrumento eseguiSubito(ChiamataAssistente chiamata, AzioneImmediata immediata) {
        EsitoConferma esito = conferme.confermaDallaChat(chiamata, immediata.azione());
        annotaAzione(chiamata, CONFERMATA, esito.stato(), immediata.azione());
        return esitoAzione(immediata.azione(), esito);
    }

    private static EsitoStrumento esitoAzione(UUID azione, EsitoConferma esito) {
        if (esito.tipo() == EsitoConferma.Tipo.NON_TROVATA) {
            return EsitoStrumento.fallito(NON_TROVATO);
        }
        return EsitoStrumento.riuscito(new EsitoAzioneInChat(azione, esito.tipo().name(), esito.messaggio()));
    }

    private void annotaAzione(ChiamataAssistente chiamata, String codice, int stato, UUID azione) {
        registro.annota(clock.instant(), codice, stato, chiamata.identita().accountId(), chiamata.identita().ruolo(),
                chiamata.indirizzoIp(), azione.toString());
    }

    /**
     * Esito di un'azione confermata, annullata o eseguita subito, per il modello.
     *
     * @param azione identificativo dell'azione
     * @param stato {@code ESEGUITA}, {@code NON_RIUSCITA}, {@code ANNULLATA} o {@code NON_CONFERMABILE}
     * @param esito frase da riferire all'utente
     */
    public record EsitoAzioneInChat(UUID azione, String stato, String esito) {
    }

    /** Registra il primo punto applicativo senza esporre messaggi, parametri o risposte dei moduli. */
    private static void diagnostica(StrumentoAssistente strumento, RuntimeException errore, Level livello) {
        LOG.atLevel(livello).log("Strumento {}, eccezione {} in {}", strumento.nome(),
                errore.getClass().getName(), origine(errore));
    }

    /** Se il guasto nasce in una libreria, individua la chiamata di PICUS più vicina. */
    static String origine(RuntimeException errore) {
        StackTraceElement[] traccia = errore.getStackTrace();
        for (StackTraceElement punto : traccia) {
            if (punto.getClassName().startsWith("it.unina.picus.")) {
                return punto.toString();
            }
        }
        return traccia.length == 0 ? "origine sconosciuta" : traccia[0].toString();
    }

    @SuppressWarnings("unchecked")
    private static Set<String> nomiArgomenti(StrumentoAssistente strumento) {
        Object proprieta = strumento.schemaArgomenti().get("properties");
        return proprieta instanceof Map<?, ?> mappa ? ((Map<String, Object>) mappa).keySet() : Set.of();
    }

    private void annota(ChiamataAssistente chiamata, String strumento, int stato) {
        registro.annota(clock.instant(), OPERAZIONE, stato, chiamata.identita().accountId(),
                chiamata.identita().ruolo(), chiamata.indirizzoIp(), strumento);
    }
}
