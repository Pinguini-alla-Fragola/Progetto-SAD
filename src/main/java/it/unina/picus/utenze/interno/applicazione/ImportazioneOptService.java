package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.LettoreCsvOpt.Riga;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/** Coordina l'importazione confermata dal Banco e raccoglie il report. */
@Service
public class ImportazioneOptService {

    private static final Logger LOG = LoggerFactory.getLogger(ImportazioneOptService.class);
    static final String ERRORE_IMPREVISTO =
            "Errore imprevisto: la riga non è stata registrata e l'importazione si è interrotta. "
            + "Le righe precedenti sono registrate: riprova più tardi con le righe restanti.";

    private final ElaborazioneRigaOpt elaborazione;
    private final ApplicationEventPublisher eventi;

    ImportazioneOptService(ElaborazioneRigaOpt elaborazione, ApplicationEventPublisher eventi) {
        this.elaborazione = elaborazione;
        this.eventi = eventi;
    }

    /**
     * Verifica l'intero file prima di elaborare separatamente le righe valide. Ogni riga ha la sua transazione:
     * se una riga fallisce per un errore imprevisto, per esempio il database non raggiungibile, le righe precedenti
     * restano registrate, l'importazione si ferma e il report lo dice riga per riga.
     *
     * @param attore identità che conferma l'importazione, che deve essere il Banco
     * @param file contenuto CSV da leggere e chiudere
     * @return report degli esiti, con tutte le righe del file
     * @throws CsvOptNonValidoException se il file non può essere elaborato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public ReportImportazioneOpt importa(IdentitaAutenticata attore, InputStream file) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var righe = LettoreCsvOpt.leggi(file);
        List<RisultatoRiga> esiti = new ArrayList<>(righe.size());
        Long rigaInErrore = null;
        for (Riga riga : righe) {
            if (rigaInErrore != null) {
                esiti.add(new RisultatoRiga(riga.numero(), Esito.SCARTATA,
                        List.of("Riga non elaborata: l'importazione si è interrotta alla riga " + rigaInErrore + ".")));
                continue;
            }
            try {
                esiti.add(elabora(riga, (numero, dati) -> elaborazione.applica(attore.accountId(), numero, dati)));
            } catch (RuntimeException ex) {
                // Solo il tipo di errore: il messaggio di un errore del database può contenere i valori della riga.
                LOG.error("Importazione OPT interrotta alla riga {} (causa={})", riga.numero(),
                        ex.getClass().getSimpleName());
                rigaInErrore = riga.numero();
                esiti.add(new RisultatoRiga(riga.numero(), Esito.SCARTATA, List.of(ERRORE_IMPREVISTO)));
            }
        }
        // Ogni riga ha la sua transazione, già confermata: un solo segnale per tutto l'elenco.
        if (esiti.stream().anyMatch(esito -> esito.esito() == Esito.CREATA || esito.esito() == Esito.AGGIORNATA)) {
            eventi.publishEvent(AccountAggiornato.diversi());
        }
        return new ReportImportazioneOpt(esiti);
    }

    /**
     * Controlla il file senza registrare nulla: per ogni riga dice se l'importazione la creerebbe, la aggiornerebbe,
     * la lascerebbe com'è o la scarterebbe, e perché. Gli stessi controlli valgono poi all'importazione, che rilegge
     * i dati: nel frattempo qualcuno può aver creato la stessa OPT.
     *
     * @param attore identità che chiede il controllo, che deve essere il Banco
     * @param file contenuto CSV da leggere e chiudere
     * @return report degli esiti previsti, con tutte le righe del file
     * @throws CsvOptNonValidoException se il file non può essere elaborato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public AnteprimaImportazioneOpt verifica(IdentitaAutenticata attore, InputStream file) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var confronti = new HashMap<Long, AnteprimaImportazioneOpt.Confronto>();
        var esiti = new ArrayList<RisultatoRiga>();
        PassoRiga verifica = (numero, dati) -> {
            var prevista = elaborazione.prevedi(numero, dati);
            if (prevista.confronto() != null) {
                confronti.put(numero, prevista.confronto());
            }
            return prevista.risultato();
        };
        for (Riga riga : LettoreCsvOpt.leggi(file)) {
            esiti.add(elabora(riga, verifica));
        }
        return new AnteprimaImportazioneOpt(esiti, confronti);
    }

    private static RisultatoRiga elabora(Riga riga, PassoRiga passo) {
        var motivi = new ArrayList<>(riga.errori());
        try {
            DatiOpt dati = ValidazioneAnagraficaOpt.valida(riga.dati());
            if (motivi.isEmpty()) {
                return passo.esegui(riga.numero(), dati);
            }
        } catch (DatiOptNonValidiException ex) {
            motivi.add(ex.getMessage());
        }
        return new RisultatoRiga(riga.numero(), Esito.SCARTATA, motivi);
    }

    /** Cosa fare di una riga valida: importarla o solo prevederne l'esito. */
    @FunctionalInterface
    private interface PassoRiga {
        RisultatoRiga esegui(long numeroRiga, DatiOpt dati);
    }
}
