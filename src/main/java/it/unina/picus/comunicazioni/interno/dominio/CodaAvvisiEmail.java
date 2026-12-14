package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coda degli avvisi email delle comunicazioni del Banco (#261), una riga per destinatario. Le righe nascono nella
 * transazione che registra la comunicazione e si consegnano dopo il commit, fuori dalla richiesta del Banco. Le
 * operazioni della consegna usano una transazione breve: nessuna resta aperta mentre si parla con il server di posta.
 */
public interface CodaAvvisiEmail {

    /**
     * Accoda un avviso per ogni destinatario della comunicazione. Va chiamato nella transazione che registra la
     * comunicazione, dopo {@link ArchivioComunicazioni#registra}.
     *
     * @param comunicazioneId comunicazione appena registrata
     * @param destinatari destinatari registrati con la comunicazione
     * @param istante istante dell'invio, da cui gli avvisi sono dovuti
     */
    void accoda(UUID comunicazioneId, Set<UUID> destinatari, Instant istante);

    /**
     * Rimette in coda come sollecito l'avviso email dei destinatari indicati, se non è già in coda: un avviso in coda
     * non è ancora partito e resta il primo invio. Il codice del pulsante resta lo stesso del primo invio. Una
     * comunicazione inviata senza avvisi email resta senza. Va chiamato nella transazione che ha bloccato le righe di quei
     * destinatari ({@link ArchivioComunicazioni#bloccaChiNonHaLetto}).
     *
     * @param comunicazioneId comunicazione da ricordare
     * @param destinatari account che non hanno ancora confermato la lettura, almeno uno
     * @param istante istante del promemoria, da cui gli avvisi sono dovuti
     * @return avvisi rimessi in coda
     */
    int rimettiInCodaNonConfermati(UUID comunicazioneId, Set<UUID> destinatari, Instant istante);

    /**
     * Riserva i prossimi avvisi dovuti, fino a {@code quanti}, e ne conta il tentativo. Gli avvisi già riservati da
     * un'altra istanza si saltano; uno riservato da un processo che si è fermato torna disponibile alla fine della
     * riserva.
     *
     * @param ora istante della richiesta
     * @param fineRiserva fino a quando gli avvisi restano riservati
     * @param massimoTentativi tentativi oltre i quali un avviso non si riserva più
     * @param quanti avvisi da riservare al massimo
     * @return gli avvisi riservati; vuoto se non ce ne sono di dovuti
     */
    List<AvvisoPrenotato> prenota(Instant ora, Instant fineRiserva, int massimoTentativi, int quanti);

    /**
     * Chiude come {@link StatoAvvisoEmail#NON_RIUSCITO} gli avvisi che hanno finito i tentativi senza un esito,
     * per esempio perché il processo si è fermato durante l'ultimo.
     *
     * @param ora istante della verifica
     * @param massimoTentativi tentativi automatici previsti
     * @return quanti avvisi sono stati chiusi
     */
    int chiudiEsauriti(Instant ora, int massimoTentativi);

    /**
     * Registra l'esito del tentativo solo se l'avviso ha ancora la stessa prenotazione, che poi si chiude: un esito
     * arrivato dopo la fine della riserva, quando l'avviso è stato ripreso da altri, chiuso o rimesso in coda dal
     * Banco, non lo sovrascrive.
     *
     * @param avviso avviso riservato
     * @param esito nuovo stato e, se resta in coda, il prossimo tentativo
     * @param ora istante dell'esito
     * @return vero se l'esito è stato registrato
     */
    boolean registraEsito(AvvisoPrenotato avviso, EsitoAvvisoEmail esito, Instant ora);

    /**
     * Registra la prima apertura della comunicazione dal pulsante dell'email: conta solo se il codice è quello
     * dell'avviso di quell'account per quella comunicazione. Le aperture successive non cambiano nulla.
     *
     * @param comunicazioneId comunicazione aperta
     * @param destinatarioId account della sessione che la apre
     * @param codice codice arrivato con il link dell'email
     * @param ora istante dell'apertura
     * @return vero se questa è la prima apertura dal pulsante
     */
    boolean registraClic(UUID comunicazioneId, UUID destinatarioId, String codice, Instant ora);

    /**
     * Legge lo stato degli avvisi di una comunicazione.
     *
     * @param comunicazioneId comunicazione
     * @return gli avvisi, eventualmente nessuno per una comunicazione inviata prima degli avvisi email; vuoto se la
     *         comunicazione non esiste
     */
    Optional<List<AvvisoDestinatario>> avvisi(UUID comunicazioneId);

    /**
     * Rimette in coda, con un nuovo giro di tentativi e senza prenotazioni del giro precedente, gli avvisi non
     * riusciti della comunicazione, con il loro motivo. Gli altri restano come sono: ripetere la richiesta non
     * spedisce email in più.
     *
     * @param comunicazioneId comunicazione
     * @param ora istante da cui spedirli
     * @return quanti avvisi sono tornati in coda
     */
    int rimettiInCoda(UUID comunicazioneId, Instant ora);

    /**
     * Avviso riservato per un tentativo, con ciò che serve a scrivere l'email.
     *
     * @param prenotazioneId identificativo di questa riserva, mai riusato, neppure dopo un nuovo giro di tentativi
     * @param comunicazioneId comunicazione da segnalare
     * @param destinatarioId account da avvisare
     * @param tentativo numero di questo tentativo nel giro corrente, da 1
     * @param genere genere della comunicazione
     * @param inviataIl istante in cui il Banco ha inviato la comunicazione
     * @param motivo primo invio o sollecito a chi non ha letto
     * @param codiceLink codice casuale del pulsante dell'email, uguale nei tentativi e nei solleciti: dice a PICUS che
     *                   la comunicazione è stata aperta dall'email, senza mai comparire nei log
     */
    record AvvisoPrenotato(UUID prenotazioneId, UUID comunicazioneId, UUID destinatarioId, int tentativo,
            GenereComunicazione genere, Instant inviataIl, MotivoAvvisoEmail motivo, String codiceLink) {}

    /**
     * Stato dell'avviso di un destinatario.
     *
     * @param destinatarioId account destinatario
     * @param stato stato dell'avviso
     * @param tentativi tentativi fatti nel giro corrente
     * @param aggiornatoIl istante dell'ultimo cambiamento
     */
    record AvvisoDestinatario(UUID destinatarioId, StatoAvvisoEmail stato, int tentativi, Instant aggiornatoIl) {}
}
