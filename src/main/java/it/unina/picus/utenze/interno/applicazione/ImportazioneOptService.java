package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.LettoreCsvOpt.Riga;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/** Coordina l'importazione confermata dal Banco e raccoglie il report. */
@Service
@Profile("!skeleton")
public class ImportazioneOptService {

    private static final Logger LOG = LoggerFactory.getLogger(ImportazioneOptService.class);
    static final String ERRORE_IMPREVISTO =
            "Errore imprevisto: la riga non è stata registrata e l'importazione si è interrotta. "
            + "Le righe precedenti sono registrate: riprova più tardi con le righe restanti.";

    private final ElaborazioneRigaOpt elaborazione;

    ImportazioneOptService(ElaborazioneRigaOpt elaborazione) {
        this.elaborazione = elaborazione;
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
                esiti.add(elabora(riga));
            } catch (RuntimeException ex) {
                // Solo il tipo di errore: il messaggio di un errore del database può contenere i valori della riga.
                LOG.error("Importazione OPT interrotta alla riga {} (causa={})", riga.numero(),
                        ex.getClass().getSimpleName());
                rigaInErrore = riga.numero();
                esiti.add(new RisultatoRiga(riga.numero(), Esito.SCARTATA, List.of(ERRORE_IMPREVISTO)));
            }
        }
        return new ReportImportazioneOpt(esiti);
    }

    private RisultatoRiga elabora(Riga riga) {
        var motivi = new ArrayList<>(riga.errori());
        try {
            DatiOpt dati = RegistrazioneOptService.valida(riga.dati());
            if (motivi.isEmpty()) {
                return elaborazione.applica(riga.numero(), dati);
            }
        } catch (DatiOptNonValidiException ex) {
            motivi.add(ex.getMessage());
        }
        return new RisultatoRiga(riga.numero(), Esito.SCARTATA, motivi);
    }
}
