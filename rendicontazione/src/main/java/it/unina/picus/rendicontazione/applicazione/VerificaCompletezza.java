package it.unina.picus.rendicontazione.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.rendicontazione.dominio.ArchivioSchede;
import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.CompletezzeTrimestri;
import it.unina.picus.rendicontazione.dominio.FinestraCorrezioni;
import it.unina.picus.rendicontazione.dominio.FinestreRettifica;
import it.unina.picus.rendicontazione.dominio.OperatoriAttivi;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;

/**
 * Verifica se tutti gli operatori attesi hanno inviato la scheda di un trimestre e, al cambio fra completo e
 * incompleto, scrive l'evento per l'avviso del Banco. Gli operatori attivi si chiedono a Utenze al momento della
 * verifica; se Utenze non risponde il trimestre resta in attesa e un lavoro lo riprova ogni minuto.
 *
 * <p>Si rivalutano solo i trimestri in cui un operatore può ancora inviare la prima scheda: l'ultimo concluso e, mentre
 * il Banco tiene aperte le rettifiche degli operatori, i precedenti che hanno schede o una verifica registrata. Un
 * comando segna i trimestri da verificare nella propria transazione e li verifica subito dopo il commit, nello stesso
 * thread e prima della risposta: il quadro letto dopo l'invio che completa un trimestre è già verificato. Se la verifica
 * non riesce o il processo si ferma prima, il lavoro periodico la riprende.</p>
 */
@Service
public class VerificaCompletezza {

    private static final Logger LOG = LoggerFactory.getLogger(VerificaCompletezza.class);

    private final CompletezzeTrimestri completezze;
    private final ArchivioSchede archivio;
    private final FinestreRettifica finestre;
    private final OperatoriAttivi operatori;
    private final EventiRendicontazione eventi;
    private final CalendarioMonitoraggio calendario;
    private final Clock orologio;
    private final TransactionTemplate transazione;

    VerificaCompletezza(CompletezzeTrimestri completezze, ArchivioSchede archivio, FinestreRettifica finestre,
            OperatoriAttivi operatori, EventiRendicontazione eventi, CalendarioMonitoraggio calendario,
            Clock orologio, PlatformTransactionManager transazioni) {
        this.completezze = completezze;
        this.archivio = archivio;
        this.finestre = finestre;
        this.operatori = operatori;
        this.eventi = eventi;
        this.calendario = calendario;
        this.orologio = orologio;
        this.transazione = new TransactionTemplate(transazioni);
        // Dopo il commit di un comando le sue risorse sono ancora legate al thread: senza una transazione nuova la
        // verifica si unirebbe a quella già chiusa e le sue scritture non avrebbero un commit.
        this.transazione.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Segna i trimestri in attesa di verifica nella transazione del comando, bloccandone le righe, e li verifica subito
     * dopo il commit, prima che il comando risponda. Un errore della verifica non arriva al comando, già registrato: il
     * trimestre resta in attesa e lo riprende il lavoro periodico.
     *
     * @param trimestri trimestri da verificare
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void dopoIlCommit(Collection<Trimestre> trimestri) {
        List<Trimestre> ordinati = dalPiuVecchio(trimestri);
        segnaInAttesa(ordinati);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                verificaDopoIlCommit(ordinati);
            }
        });
    }

    /**
     * Segna i trimestri in attesa di verifica nella transazione del comando, bloccandone le righe. Chi chiama, a
     * transazione chiusa, li verifica con {@link #verificaSegnati(Collection)}: così la chiamata a Utenze non tiene
     * occupata la connessione del comando, che {@link #dopoIlCommit(Collection)} invece non ha ancora restituito.
     *
     * @param trimestri trimestri da verificare
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void segna(Collection<Trimestre> trimestri) {
        segnaInAttesa(dalPiuVecchio(trimestri));
    }

    /**
     * Verifica i trimestri segnati da un comando già registrato, prima che risponda. Un errore non arriva al comando:
     * il trimestre resta in attesa e lo riprende il lavoro periodico.
     *
     * @param trimestri trimestri segnati con {@link #segna(Collection)}
     */
    public void verificaSegnati(Collection<Trimestre> trimestri) {
        verificaDopoIlCommit(dalPiuVecchio(trimestri));
    }

    /**
     * Trimestri in cui un operatore può ancora inviare la prima scheda.
     *
     * @return l'ultimo trimestre concluso e, con le rettifiche degli operatori aperte, i precedenti con schede o con
     *         una verifica registrata; dal più recente
     */
    @Transactional(readOnly = true)
    public List<Trimestre> compilabili() {
        Trimestre ultimo = calendario.ultimoConcluso();
        TreeSet<Trimestre> trimestri = new TreeSet<>(Comparator.reverseOrder());
        trimestri.add(ultimo);
        FinestraCorrezioni finestra = finestre.regole(TipoScheda.OPERATORE).finestra();
        if (finestra.stato(orologio.instant()) == FinestraCorrezioni.Stato.APERTA) {
            archivio.trimestriConSchede(TipoScheda.OPERATORE).stream()
                    .filter(trimestre -> trimestre.compareTo(ultimo) < 0)
                    .forEach(trimestri::add);
            completezze.registrati().stream()
                    .filter(trimestre -> trimestre.compareTo(ultimo) < 0)
                    .forEach(trimestri::add);
        }
        return List.copyOf(trimestri);
    }

    /**
     * Verifica i trimestri indicati con una sola lettura degli operatori attivi. Ogni trimestre si registra nella
     * propria transazione, con la sola sua riga bloccata, dal più vecchio; un esito registrato da una verifica partita
     * dopo questa resta com'è, sia che questa riesca sia che Utenze non risponda.
     *
     * @param trimestri trimestri da verificare
     */
    public void verifica(Collection<Trimestre> trimestri) {
        if (trimestri.isEmpty()) {
            return;
        }
        List<Trimestre> ordinati = dalPiuVecchio(trimestri);
        Instant inizio = orologio.instant();
        Set<UUID> attivi;
        try {
            attivi = operatori.confermati();
        } catch (UtenzeNonDisponibiliException ex) {
            LOG.warn("Completezza di {} trimestri in attesa: Utenze non disponibile ({})", ordinati.size(),
                    ex.getMessage());
            for (Trimestre trimestre : ordinati) {
                transazione.executeWithoutResult(stato -> inAttesa(trimestre, inizio));
            }
            return;
        }
        for (Trimestre trimestre : ordinati) {
            transazione.executeWithoutResult(stato -> registra(trimestre, attivi, inizio));
        }
    }

    /**
     * Ogni minuto verifica i trimestri rimasti in attesa, per esempio dopo un guasto di Utenze, e quelli che non sono
     * mai stati verificati, come al primo avvio del servizio: i compilabili e quelli con schede degli operatori.
     */
    @Scheduled(fixedDelayString = "${rendicontazione.completezza.intervallo:60s}",
            initialDelayString = "${rendicontazione.completezza.intervallo:60s}")
    public void verificaInSospeso() {
        List<Trimestre> inSospeso = transazione.execute(stato -> inSospeso());
        if (inSospeso != null && !inSospeso.isEmpty()) {
            verifica(inSospeso);
        }
    }

    private List<Trimestre> inSospeso() {
        Set<Trimestre> registrati = Set.copyOf(completezze.registrati());
        Set<Trimestre> trimestri = new TreeSet<>(completezze.inAttesa());
        Stream.concat(compilabili().stream(), archivio.trimestriConSchede(TipoScheda.OPERATORE).stream())
                .filter(trimestre -> !registrati.contains(trimestre))
                .forEach(trimestri::add);
        return List.copyOf(trimestri);
    }

    private void verificaDopoIlCommit(List<Trimestre> trimestri) {
        try {
            verifica(trimestri);
        } catch (RuntimeException ex) {
            LOG.error("Completezza di {} non verificata dopo il commit: la riprende il lavoro periodico", trimestri, ex);
        }
    }

    /** Dal più vecchio, come la verifica: due comandi che segnano gli stessi trimestri non si bloccano a vicenda. */
    private void segnaInAttesa(List<Trimestre> ordinati) {
        for (Trimestre trimestre : ordinati) {
            completezze.salva(completezze.blocca(trimestre).inAttesa());
        }
    }

    private void inAttesa(Trimestre trimestre, Instant inizio) {
        Completezza registrata = completezze.blocca(trimestre);
        if (registrata.superataDa(inizio)) {
            // Una verifica partita dopo questa è riuscita: il suo esito resta, anche se questa non ha avuto risposta.
            return;
        }
        completezze.salva(registrata.inAttesa());
    }

    private static List<Trimestre> dalPiuVecchio(Collection<Trimestre> trimestri) {
        return List.copyOf(new TreeSet<>(trimestri));
    }

    private void registra(Trimestre trimestre, Set<UUID> attivi, Instant inizio) {
        Completezza registrata = completezze.blocca(trimestre);
        if (registrata.superataDa(inizio)) {
            // Una verifica partita dopo questa ha già registrato dati più recenti.
            return;
        }
        Completezza.Verifica esito =
                registrata.verificata(attivi, archivio.autoriDelTrimestre(trimestre, TipoScheda.OPERATORE), inizio);
        completezze.salva(esito.completezza());
        esito.passaggio().ifPresent(passaggio -> eventi.trimestre(passaggio, esito.completezza()));
    }
}
