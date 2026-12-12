package it.unina.picus.monitoraggio.interno.dominio;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.shared.Paginazione;

/** Schede inviate: una per account e trimestre, con i dati della versione in vigore. */
public interface ArchivioSchede {

    /**
     * Registra il primo invio di una scheda.
     *
     * @param scheda scheda con dati già controllati
     * @throws SchedaGiaInviataException se l'autore ha già una scheda nello stesso trimestre, anche inviata da una
     *         richiesta concorrente
     */
    void registra(Scheda scheda);

    /**
     * @param id identificativo della scheda
     * @return la scheda, se esiste
     */
    Optional<Scheda> cerca(UUID id);

    /**
     * Blocca la scheda fino al termine della transazione: due rettifiche della stessa scheda si susseguono.
     *
     * @param id identificativo della scheda
     * @return la scheda bloccata, se esiste
     */
    Optional<SchedaSintesi> bloccaPerRettifica(UUID id);

    /**
     * Sostituisce i dati di una scheda già bloccata con quelli rettificati.
     *
     * @param id scheda bloccata con {@link #bloccaPerRettifica}
     * @param dati dati rettificati, già controllati
     * @param istante istante della rettifica
     */
    void rettifica(UUID id, DatiScheda dati, Instant istante);

    /**
     * @param autoreId account che compila le schede
     * @return la scheda del trimestre più recente inviata dall'account, per proporne l'inquadramento
     */
    Optional<Scheda> piuRecente(UUID autoreId);

    /**
     * @param autoreId account che compila le schede
     * @param trimestre trimestre cercato
     * @return la scheda dell'account per il trimestre, se l'ha già inviata
     */
    Optional<Scheda> delTrimestre(UUID autoreId, Trimestre trimestre);

    /**
     * Una pagina delle schede di un account, dal trimestre più recente.
     *
     * @param autoreId account titolare
     * @param anno anno cercato; {@code null} per tutti
     * @param pagina pagina chiesta
     * @return schede della pagina
     */
    List<SchedaSintesi> perAutore(UUID autoreId, Integer anno, Paginazione pagina);

    /**
     * @param autoreId account titolare
     * @param anno anno cercato; {@code null} per tutti
     * @return quante schede rispettano la ricerca
     */
    long contaPerAutore(UUID autoreId, Integer anno);

    /**
     * @param autoreId account titolare
     * @return gli anni con almeno una scheda, dal più recente
     */
    List<Integer> anniPerAutore(UUID autoreId);

    /**
     * @param autoreId account titolare
     * @return i trimestri di cui l'account ha inviato la scheda, dal più recente
     */
    List<Trimestre> trimestriPerAutore(UUID autoreId);

    /** {@return gli anni con almeno una scheda di qualunque autore, dal più recente} */
    List<Integer> anni();

    /**
     * @param trimestre trimestre rendicontato
     * @param tipo tipo di scheda
     * @return schede del trimestre di quel tipo con i loro dati, in ordine di invio
     */
    List<Scheda> schedeDelTrimestre(Trimestre trimestre, TipoScheda tipo);

    /**
     * @param trimestre trimestre rendicontato
     * @param tipo tipo di scheda
     * @return schede del trimestre di quel tipo, senza i loro numeri: bastano all'elenco degli invii
     */
    List<SchedaInElenco> inElencoDelTrimestre(Trimestre trimestre, TipoScheda tipo);

    /**
     * @param trimestre trimestre rendicontato
     * @return somme delle schede in vigore, per tipo e per figura professionale
     */
    TotaliTrimestre totali(Trimestre trimestre);

    /**
     * Fa attendere, fino al termine della transazione, gli altri invii dello stesso trimestre: chi invia dopo vede le
     * schede degli invii già confermati.
     *
     * @param trimestre trimestre rendicontato
     */
    void bloccaTrimestre(Trimestre trimestre);

    /**
     * @param trimestre trimestre rendicontato
     * @param tipo tipo di scheda
     * @return gli account che hanno inviato una scheda di quel tipo nel trimestre
     */
    Set<UUID> autoriDelTrimestre(Trimestre trimestre, TipoScheda tipo);
}
