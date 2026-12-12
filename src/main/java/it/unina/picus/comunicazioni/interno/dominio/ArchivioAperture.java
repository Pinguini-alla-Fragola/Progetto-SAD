package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;

/**
 * Dati della misurazione delle aperture (#262): interruttore del Banco e campagne misurate, ciascuna con il codice
 * dell'immagine comune a tutte le sue email e i soli totali. Nessun dato lega una campagna, un codice o un caricamento
 * a un account.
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
     * Codice dell'immagine di una campagna: la prima email misurata della campagna la crea con il codice proposto, le
     * altre ritrovano lo stesso. Due creazioni concorrenti della stessa campagna ne registrano una.
     *
     * @param campagnaId campagna dell'avviso
     * @param genere genere della comunicazione
     * @param codiceNuovo codice da usare se la campagna non esiste ancora
     * @param istante istante della preparazione
     * @return il codice della campagna; vuoto se la campagna è chiusa, per scadenza o spegnimento
     */
    Optional<String> codiceCampagna(UUID campagnaId, GenereComunicazione genere, String codiceNuovo, Instant istante);

    /**
     * Segna il passaggio di un'email della campagna al server di posta, se il codice vale ancora: il primo passaggio
     * fissa il mese e l'inizio del conteggio, ognuno sposta la fine della finestra se la allunga.
     *
     * @param campagnaId campagna dell'avviso
     * @param codice codice preparato per l'email
     * @param istante istante appena prima del passaggio al server di posta
     * @param mese mese dell'istante, ora di Roma
     * @param scadeIl fine della finestra per questa email, esclusa
     * @return vero se il codice è ancora quello della campagna
     */
    boolean segnaPassaggio(UUID campagnaId, String codice, Instant istante, LocalDate mese, Instant scadeIl);

    /**
     * Conta un invio riuscito nella sua campagna, una volta per avviso: segna l'avviso come contato sulla sua voce di
     * coda e poi aumenta gli invii della campagna, in quest'ordine di blocco.
     *
     * @param invioId invio dell'avviso appena spedito con l'immagine
     * @param campagnaId campagna dell'avviso
     * @return vero se l'invio è stato contato ora, falso se lo era già
     */
    boolean contaInvio(UUID invioId, UUID campagnaId);

    /**
     * Conta un caricamento dell'immagine, se il codice è quello di una campagna aperta e l'istante cade tra il primo
     * passaggio al server di posta e la fine della finestra, esclusa. Ogni caricamento conta, anche ripetuto.
     *
     * @param codice codice arrivato nell'indirizzo dell'immagine
     * @param istante istante della richiesta
     * @return vero se il caricamento è contato
     */
    boolean contaCaricamento(String codice, Instant istante);

    /**
     * Chiude tutte le campagne, cancellandone il codice: le immagini delle email già spedite non contano più. I totali
     * restano.
     *
     * @return campagne chiuse
     */
    int chiudiTutteLeCampagne();

    /**
     * Chiude le campagne la cui finestra è finita ed elimina quelle senza invii riusciti, finite o preparate prima del
     * limite senza passaggi.
     *
     * @param ora istante della pulizia
     * @param preparatePrima limite per le campagne mai passate al server di posta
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
