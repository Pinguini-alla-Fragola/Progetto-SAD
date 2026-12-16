package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;
import it.unina.picus.utenze.interno.applicazione.TracciatoCsvOperatori.Riga;
import it.unina.picus.utenze.interno.dominio.DatiOperatore;
import it.unina.picus.utenze.interno.dominio.RegistrazioneInConflittoException;
import it.unina.picus.utenze.interno.dominio.RegolaUnicita;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/**
 * Importazione degli operatori da CSV, come quella delle OPT: il Banco controlla il file senza scrivere nulla, poi
 * conferma. Ogni riga ha la sua transazione e il suo invito di attivazione, consegnato dopo il commit.
 */
@Service
public class ImportazioneOperatoriService {

    private static final Logger LOG = LoggerFactory.getLogger(ImportazioneOperatoriService.class);

    private final ElaborazioneRigaOperatore elaborazione;
    private final RiferimentiCatalogo catalogo;
    private final ApplicationEventPublisher eventi;

    ImportazioneOperatoriService(ElaborazioneRigaOperatore elaborazione, RiferimentiCatalogo catalogo,
            ApplicationEventPublisher eventi) {
        this.elaborazione = elaborazione;
        this.catalogo = catalogo;
        this.eventi = eventi;
    }

    /**
     * Controlla il file senza registrare nulla: per ogni riga dice se l'importazione creerebbe l'operatore, lo
     * lascerebbe com'è o scarterebbe la riga, e perché.
     *
     * @param attore identità che chiede il controllo, che deve essere il Banco
     * @param file contenuto CSV da leggere e chiudere
     * @return esiti previsti, con tutte le righe del file
     * @throws CsvOptNonValidoException se il file non può essere elaborato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public ReportImportazioneOpt verifica(IdentitaAutenticata attore, InputStream file) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var traduzione = traduzione();
        return new ReportImportazioneOpt(TracciatoCsvOperatori.leggi(file).stream()
                .map(riga -> traduzione.elabora(riga, elaborazione::prevedi)).toList());
    }

    /**
     * Crea gli operatori delle righe valide. Se una riga fallisce per un errore imprevisto le precedenti restano
     * registrate, l'importazione si ferma e il report lo dice riga per riga.
     *
     * @param attore identità che conferma l'importazione, che deve essere il Banco
     * @param file contenuto CSV da leggere e chiudere
     * @return esiti, con tutte le righe del file
     * @throws CsvOptNonValidoException se il file non può essere elaborato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public ReportImportazioneOpt importa(IdentitaAutenticata attore, InputStream file) {
        RegoleAccessoUtenze.verificaBanco(attore);
        var traduzione = traduzione();
        PassoRiga crea = (numero, dati, misure) -> crea(attore, numero, dati, misure);
        List<RisultatoRiga> esiti = new ArrayList<>();
        Long rigaInErrore = null;
        for (Riga riga : TracciatoCsvOperatori.leggi(file)) {
            if (rigaInErrore != null) {
                esiti.add(ElaborazioneRigaOperatore.scartata(riga.numero(),
                        List.of("Riga non elaborata: l'importazione si è interrotta alla riga " + rigaInErrore + ".")));
                continue;
            }
            try {
                esiti.add(traduzione.elabora(riga, crea));
            } catch (RuntimeException ex) {
                // Solo il tipo di errore: il messaggio di un errore del database può contenere i valori della riga.
                LOG.error("Importazione operatori interrotta alla riga {} (causa={})", riga.numero(),
                        ex.getClass().getSimpleName());
                rigaInErrore = riga.numero();
                esiti.add(ElaborazioneRigaOperatore.scartata(riga.numero(),
                        List.of(ImportazioneOptService.ERRORE_IMPREVISTO)));
            }
        }
        if (esiti.stream().anyMatch(esito -> esito.esito() == Esito.CREATA)) {
            eventi.publishEvent(AccountAggiornato.diversi());
        }
        return new ReportImportazioneOpt(esiti);
    }

    /** Un conflitto con una creazione contemporanea annulla solo la riga, come nel modulo «Nuovo operatore». */
    private RisultatoRiga crea(IdentitaAutenticata attore, long numero, DatiOperatore dati, MisureRichieste misure) {
        try {
            return elaborazione.applica(attore.accountId(), numero, dati, misure);
        } catch (RegistrazioneInConflittoException ex) {
            return ElaborazioneRigaOperatore.scartata(numero, List.of(TracciatoCsvOperatori.messaggio(ex.campo(),
                    RegolaUnicita.messaggioDuplicato(ex.campo()))));
        }
    }

    /** Il catalogo si legge una volta per file, non per riga. */
    private Traduzione traduzione() {
        return new Traduzione(catalogo, catalogo.misureAttivePerCodice());
    }

    /** Traduce le righe del file nei dati del modulo e passa al passo solo quelle senza errori. */
    private record Traduzione(RiferimentiCatalogo catalogo, Map<String, Long> misure) {

        RisultatoRiga elabora(Riga riga, PassoRiga passo) {
            var conversione = TracciatoCsvOperatori.converti(riga.campi(), catalogo::codiceComuneCanonico, misure);
            var motivi = new ArrayList<>(riga.errori());
            motivi.addAll(conversione.errori());
            if (!motivi.isEmpty()) {
                return ElaborazioneRigaOperatore.scartata(riga.numero(), motivi);
            }
            return passo.esegui(riga.numero(), NormalizzatoreDatiOperatore.normalizza(conversione.comando()),
                    conversione.misure());
        }
    }

    /** Cosa fare di una riga valida: crearne l'operatore o solo prevederne l'esito. */
    @FunctionalInterface
    private interface PassoRiga {
        RisultatoRiga esegui(long numeroRiga, DatiOperatore dati, MisureRichieste misure);
    }
}
