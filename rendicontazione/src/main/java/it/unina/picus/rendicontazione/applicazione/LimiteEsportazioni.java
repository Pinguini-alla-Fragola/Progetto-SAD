package it.unina.picus.rendicontazione.applicazione;

import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;

import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.ConcurrencyLimit.ThrottlePolicy;
import org.springframework.stereotype.Service;

import it.unina.picus.rendicontazione.applicazione.EsportazioneSchede.ArchivioZip;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/**
 * Le esportazioni in Excel e zip sono il lavoro più pesante del servizio: al massimo due insieme per processo,
 * condivise fra i tre download. La terza richiesta riceve subito un rifiuto
 * ({@link org.springframework.resilience.InvocationRejectedException}) invece di attendere; lo zip conta finché non
 * è scritto tutto.
 */
@Service
@ConcurrencyLimit(limitString = "${rendicontazione.esportazioni.parallele:2}", policy = ThrottlePolicy.REJECT)
public class LimiteEsportazioni {

    private final EsportazioneSchede esportazione;

    LimiteEsportazioni(EsportazioneSchede esportazione) {
        this.esportazione = esportazione;
    }

    /**
     * @param attore identità verificata
     * @param schedaId scheda da scaricare
     * @return la scheda in Excel
     */
    public FileScaricabile scheda(IdentitaAutenticata attore, UUID schedaId) {
        return esportazione.scheda(attore, schedaId);
    }

    /**
     * @param attore identità verificata del Banco
     * @param trimestre trimestre dei totali
     * @return i totali del trimestre in Excel
     */
    public FileScaricabile totali(IdentitaAutenticata attore, Trimestre trimestre) {
        return esportazione.totali(attore, trimestre);
    }

    /**
     * Legge le schede del trimestre e scrive l'archivio sul flusso che {@code apertura} restituisce dopo aver
     * ricevuto il nome del file: i controlli di accesso e del trimestre precedono l'apertura della risposta.
     *
     * @param attore identità verificata del Banco
     * @param trimestre trimestre delle schede
     * @param apertura riceve nome e tipo dell'archivio e apre il flusso della risposta
     * @throws IOException se la risposta non accetta i dati
     */
    public void zip(IdentitaAutenticata attore, Trimestre trimestre, AperturaRisposta apertura) throws IOException {
        ArchivioZip archivio = esportazione.tutte(attore, trimestre);
        archivio.scrittura().scrivi(apertura.apri(archivio.nome(), ArchivioZip.TIPO));
    }

    /** Apre la risposta di un download, con le intestazioni del file. */
    @FunctionalInterface
    public interface AperturaRisposta {

        /**
         * @param nome nome del file proposto al browser
         * @param tipo tipo MIME
         * @return flusso del corpo della risposta
         * @throws IOException se la risposta non si apre
         */
        OutputStream apri(String nome, String tipo) throws IOException;
    }
}
