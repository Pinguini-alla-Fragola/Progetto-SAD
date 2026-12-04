package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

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

    private final ElaborazioneRigaOpt elaborazione;

    ImportazioneOptService(ElaborazioneRigaOpt elaborazione) {
        this.elaborazione = elaborazione;
    }

    /**
     * Verifica l'intero file prima di elaborare separatamente le righe valide.
     *
     * @param attore identità che conferma l'importazione, che deve essere il Banco
     * @param file contenuto CSV da leggere e chiudere
     * @return report degli esiti
     * @throws CsvOptNonValidoException se il file non può essere elaborato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public ReportImportazioneOpt importa(IdentitaAutenticata attore, InputStream file) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var righe = LettoreCsvOpt.leggi(file);
        return new ReportImportazioneOpt(righe.stream().map(this::elabora).toList());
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
