package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.security.DigestInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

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
        return importa(attore, file, null);
    }

    /**
     * Applica le righe valide. Solo le rimozioni di sede richiedono un avviso corrispondente
     * nella verifica del Banco, da ricontrollare sotto il lock della singola OPT.
     *
     * @param attore identità del Banco
     * @param file CSV da leggere e chiudere
     * @param avvisi avvisi prelevati dalla sessione, oppure {@code null} in assenza di verifica
     * @return rapporto finale senza i dati di confronto
     */
    public ReportImportazioneOpt importa(IdentitaAutenticata attore, InputStream file, AvvisiSedeOpt avvisi) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var csv = lettoConImpronta(file);
        var righe = csv.righe();
        Map<Long, String> sedi = avvisi == null ? Map.of() : avvisi.per(attore.accountId(), csv.impronta());
        PassoRiga conferma = (numero, dati) -> elaborazione.applica(attore.accountId(), numero, dati, sedi.get(numero));
        List<RisultatoRiga> esiti = new ArrayList<>(righe.size());
        Long rigaInErrore = null;
        for (Riga riga : righe) {
            if (rigaInErrore != null) {
                esiti.add(new RisultatoRiga(riga.numero(), Esito.SCARTATA,
                        List.of("Riga non elaborata: l'importazione si è interrotta alla riga " + rigaInErrore + ".")));
                continue;
            }
            try {
                esiti.add(elabora(riga, conferma));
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
        return verificaConAvvisi(attore, file).anteprima();
    }

    /** Separa i dati da mostrare al Banco dalle impronte riservate alla sessione. */
    public record Verifica(AnteprimaImportazioneOpt anteprima, AvvisiSedeOpt avvisi) {}

    /**
     * Prepara gli avvisi nella stessa lettura che produce i confronti per il Banco.
     *
     * @param attore identità del Banco
     * @param file CSV da leggere e chiudere
     * @return anteprima e rimozioni da controllare alla conferma
     */
    public Verifica verificaConAvvisi(IdentitaAutenticata attore, InputStream file) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var csv = lettoConImpronta(file);
        var sedi = new HashMap<Long, String>();
        var confronti = new HashMap<Long, AnteprimaImportazioneOpt.Confronto>();
        var esiti = new ArrayList<RisultatoRiga>();
        PassoRiga verifica = (numero, dati) -> {
            var prevista = elaborazione.prevedi(numero, dati);
            if (prevista.confronto() != null) {
                confronti.put(numero, prevista.confronto());
            }
            if (prevista.sedeDaRimuovere() != null) {
                sedi.put(numero, prevista.sedeDaRimuovere());
            }
            return prevista.risultato();
        };
        for (Riga riga : csv.righe()) {
            esiti.add(elabora(riga, verifica));
        }
        return new Verifica(new AnteprimaImportazioneOpt(esiti, confronti),
                new AvvisiSedeOpt(attore.accountId(), csv.impronta(), sedi));
    }

    /** Calcola l'impronta durante la lettura del CSV, senza trattenerne una seconda copia. */
    private static Csv lettoConImpronta(InputStream file) {
        var digest = AvvisiSedeOpt.sha256();
        var righe = LettoreCsvOpt.leggi(new DigestInputStream(file, digest));
        return new Csv(righe, HexFormat.of().formatHex(digest.digest()));
    }

    private record Csv(List<Riga> righe, String impronta) {}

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
