package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;

/**
 * Dati della misurazione delle aperture (#262): interruttore del Banco e campagne misurate, ciascuna con il codice
 * dell'immagine comune a tutte le sue email e i soli totali. Una campagna resta legata alle voci di coda dei suoi
 * avvisi, quindi ai destinatari: per questo una campagna con meno destinatari misurabili della soglia nasce senza
 * codice e i caricamenti contano solo quando la campagna ha già almeno la soglia di email riuscite. La decisione resta
 * anche sulle voci di coda, così una campagna eliminata dalla pulizia non rinasce con un avviso ripetuto.
 */
public interface ArchivioAperture {

    /** {@return l'interruttore del Banco} */
    ImpostazioneMisurazione impostazione();

    /**
     * Legge l'interruttore e lo blocca in condivisione fino alla fine della transazione: uno spegnimento concorrente
     * aspetta, così nessun codice nasce o passa al server di posta dopo che lo spegnimento ha chiuso le campagne. Va
     * chiamato in una transazione.
     *
     * @return vero se la misurazione è accesa
     */
    boolean misurazioneAttivaBloccata();

    /**
     * Cambia l'interruttore se nessuno l'ha cambiato dopo la lettura.
     *
     * @param attiva nuovo valore
     * @param versioneRecord revisione letta
     * @param autoreId account del Banco che lo cambia
     * @param istante istante della modifica
     * @return vero se la modifica è registrata, falso se la revisione non è più quella
     */
    boolean aggiornaImpostazione(boolean attiva, long versioneRecord, UUID autoreId, Instant istante);

    /**
     * Dice se l'avviso è già entrato nel conteggio degli invii della sua campagna, secondo la sua voce nella coda degli
     * avvisi: una ripresa dello stesso avviso parte senza immagine.
     *
     * @param invioId invio dell'avviso, uguale per i tentativi tecnici e nuovo per ogni sollecito
     * @return vero se l'avviso è già contato
     */
    boolean invioGiaContato(UUID invioId);

    /**
     * Dice se la campagna è già registrata, con o senza codice.
     *
     * @param campagnaId campagna dell'avviso
     * @return vero se la prima preparazione della campagna è già avvenuta
     */
    boolean campagnaRegistrata(UUID campagnaId);

    /**
     * {@return i destinatari degli avvisi della campagna, dalle voci di coda}
     *
     * @param campagnaId campagna dell'avviso
     */
    Set<UUID> destinatariDellaCampagna(UUID campagnaId);

    /**
     * Dice se la campagna dell'avviso è già stata valutata, anche se nel frattempo la pulizia l'ha eliminata perché
     * senza invii riusciti. Serve solo a non registrarla di nuovo: il codice va riletto comunque, perché la campagna
     * può essere appena stata registrata da un'altra consegna.
     *
     * @param invioId invio dell'avviso
     * @return vero se la voce di coda dell'avviso porta già la decisione della sua campagna; falso anche per un avviso
     *         senza voce di coda
     */
    boolean campagnaGiaValutata(UUID invioId);

    /**
     * Registra una campagna alla sua prima preparazione e segna la decisione su tutte le sue voci di coda. Due
     * registrazioni concorrenti della stessa campagna ne lasciano una: la seconda aspetta il commit della prima e non
     * cambia nulla.
     *
     * @param campagnaId campagna dell'avviso
     * @param genere genere della comunicazione
     * @param codice codice dell'immagine, vuoto se la campagna non si misura perché sotto soglia
     * @param istante istante della preparazione
     */
    void registraCampagna(UUID campagnaId, GenereComunicazione genere, Optional<String> codice, Instant istante);

    /**
     * {@return il codice dell'immagine della campagna; vuoto se la campagna non si misura o è chiusa, per scadenza o
     * spegnimento}
     *
     * @param campagnaId campagna dell'avviso
     */
    Optional<String> codiceCampagna(UUID campagnaId);

    /**
     * Ricontrolla il codice appena prima del passaggio di un'email al server di posta.
     *
     * @param campagnaId campagna dell'avviso
     * @param codice codice preparato per l'email
     * @return vero se il codice è ancora quello della campagna
     */
    boolean codiceValido(UUID campagnaId, String codice);

    /**
     * Conta un invio riuscito con l'immagine nella sua campagna, una volta per avviso, se la campagna ha ancora il
     * codice: segna l'avviso come contato sulla sua voce di coda e poi aggiorna la campagna, in quest'ordine di
     * blocco. Solo gli invii riusciti spostano il conteggio: il primo per istante di passaggio fissa mese e inizio,
     * ognuno sposta la fine della finestra se la allunga.
     *
     * @param invioId invio dell'avviso appena spedito con l'immagine
     * @param campagnaId campagna dell'avviso
     * @param istante istante appena prima del passaggio dell'email al server di posta
     * @param mese mese dell'istante, ora di Roma
     * @param scadeIl fine della finestra per questa email, esclusa
     * @return vero se l'invio è stato contato ora, falso se lo era già o se la campagna non ha più il codice
     */
    boolean contaInvio(UUID invioId, UUID campagnaId, Instant istante, LocalDate mese, Instant scadeIl);

    /**
     * Conta un caricamento dell'immagine, se il codice è quello di una campagna aperta che ha già almeno la soglia di
     * invii riusciti e l'istante cade tra il primo passaggio riuscito e la fine della finestra, esclusa. Ogni
     * caricamento conta, anche ripetuto; quelli arrivati prima della soglia non lasciano traccia.
     *
     * @param codice codice arrivato nell'indirizzo dell'immagine
     * @param istante istante della richiesta
     * @param soglia invii riusciti che la campagna deve avere
     * @return vero se il caricamento è contato
     */
    boolean contaCaricamento(String codice, Instant istante, int soglia);

    /**
     * Chiude tutte le campagne, cancellandone il codice: le immagini delle email già spedite non contano più. I totali
     * restano.
     *
     * @return campagne chiuse
     */
    int chiudiTutteLeCampagne();

    /**
     * Chiude le campagne la cui finestra è finita ed elimina quelle senza invii riusciti preparate prima del limite.
     *
     * @param ora istante della pulizia
     * @param preparatePrima limite per le campagne senza invii riusciti
     * @return campagne chiuse o eliminate
     */
    int chiudiCampagneScadute(Instant ora, Instant preparatePrima);

    /**
     * Elimina le campagne dei mesi da non conservare più.
     *
     * @param mese primo mese da conservare
     * @return campagne eliminate
     */
    int eliminaCampagnePrima(LocalDate mese);

    /**
     * Totali per mese e genere delle campagne con almeno un invio, dal mese più recente: entrano solo le campagne che
     * hanno raggiunto la soglia.
     *
     * @param soglia email misurate che una campagna deve avere per entrare nei totali
     * @return i totali di ogni gruppo con almeno una campagna
     */
    List<ConteggiAperture> conteggi(int soglia);
}
