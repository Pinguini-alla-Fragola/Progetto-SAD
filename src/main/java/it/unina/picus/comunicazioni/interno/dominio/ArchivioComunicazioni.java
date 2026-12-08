package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * Dove si registrano e si leggono le comunicazioni. Il dominio la usa senza sapere come vengono salvati i dati
 * (vedi l'adattatore in {@code interno.persistenza}).
 */
public interface ArchivioComunicazioni {

    /**
     * Salva la comunicazione, i suoi destinatari e i suoi allegati, tutti insieme, registra per ogni destinatario la
     * notifica in app (#383) e accoda l'avviso email (#261) che {@link CodaAvvisiEmail} consegnerà dopo il commit. Se
     * la registrazione fallisce non resta nessun avviso; se fallisce la spedizione, la comunicazione e la notifica in
     * app restano.
     *
     * @param comunicazione la comunicazione già controllata
     */
    void registra(NuovaComunicazione comunicazione);

    /**
     * Registra atomicamente l'istante della prima conferma per la coppia comunicazione e account registrata
     * all'invio. Una conferma ripetuta o concorrente restituisce l'istante già salvato. L'operazione richiede una
     * transazione di scrittura aperta dal chiamante.
     *
     * @param comunicazioneId identificativo della comunicazione
     * @param destinatarioId account destinatario ricavato dall'identità verificata
     * @param istante istante rilevato dal server per questa conferma
     * @return istante salvato della prima conferma, oppure vuoto se manca la riga del destinatario
     */
    Optional<Instant> registraPrimaConferma(UUID comunicazioneId, UUID destinatarioId, Instant istante);

    /**
     * Ricorda la comunicazione ai destinatari che non ne hanno ancora confermato la lettura: la loro notifica torna da
     * leggere con l'istante del promemoria e l'avviso email, se la comunicazione ne ha, torna in coda. Va chiamato in
     * una transazione.
     *
     * @param comunicazioneId comunicazione da ricordare
     * @param istante istante del promemoria
     * @return quanti destinatari non hanno ancora confermato; vuoto se la comunicazione non esiste
     */
    OptionalInt sollecitaChiNonHaLetto(UUID comunicazioneId, Instant istante);

    /**
     * Come {@link #sollecitaChiNonHaLetto(UUID, Instant)}, ma solo per gli account indicati: gli altri destinatari, chi
     * ha già confermato e gli account che non sono destinatari non ricevono nulla.
     *
     * @param comunicazioneId comunicazione da ricordare
     * @param destinatari account scelti dal Banco, eventualmente nessuno
     * @param istante istante del promemoria
     * @return quanti tra gli account indicati non hanno ancora confermato; vuoto se la comunicazione non esiste
     */
    OptionalInt sollecitaChiNonHaLetto(UUID comunicazioneId, Set<UUID> destinatari, Instant istante);

    /**
     * Conta le comunicazioni ricevute da un account e non ancora confermate.
     *
     * @param destinatarioId account destinatario
     * @return numero di comunicazioni in attesa della conferma di ricezione
     */
    long contaDaConfermare(UUID destinatarioId);

    /**
     * Restituisce una pagina delle comunicazioni inviate che rispettano il filtro, dalla più recente. Il filtro
     * sulla conferma di ricezione non vale per le inviate e viene ignorato.
     *
     * @param filtro ricerca e pagina
     * @return la pagina, senza il contenuto degli allegati, con il numero di conferme di ogni comunicazione
     */
    PaginaComunicazioni elencoInviate(FiltroComunicazioni filtro);

    /**
     * Restituisce una pagina delle comunicazioni ricevute da un account che rispettano il filtro, dalla più
     * recente, ciascuna con la conferma di quell'account.
     *
     * @param destinatarioId account destinatario
     * @param filtro ricerca e pagina
     * @return la pagina, senza il contenuto degli allegati
     */
    PaginaComunicazioni elencoRicevute(UUID destinatarioId, FiltroComunicazioni filtro);

    /**
     * Cerca una comunicazione.
     *
     * @param comunicazioneId comunicazione cercata
     * @param lettoreId account che la consulta, per indicare la sua conferma se è un destinatario
     * @return la comunicazione, se esiste
     */
    Optional<ComunicazioneSalvata> cerca(UUID comunicazioneId, UUID lettoreId);

    /**
     * Restituisce gli account registrati come destinatari al momento dell'invio.
     *
     * @param comunicazioneId comunicazione
     * @return gli account destinatari; vuoto se la comunicazione non esiste
     */
    Set<UUID> destinatari(UUID comunicazioneId);

    /**
     * Legge lo stato di ricezione di tutti i destinatari registrati all'invio.
     *
     * @param comunicazioneId identificativo della comunicazione
     * @return elenco dei destinatari, eventualmente vuoto; {@link Optional#empty()} se la comunicazione manca
     */
    Optional<List<RicezioneDestinatario>> ricezioni(UUID comunicazioneId);

    /**
     * Stato del riscontro per un account destinatario.
     *
     * @param destinatarioId identificativo dell'account
     * @param confermataIl istante della prima conferma, oppure {@code null} se in attesa
     */
    record RicezioneDestinatario(UUID destinatarioId, Instant confermataIl) {}

    /**
     * Indica a quale comunicazione appartiene un allegato, senza leggerne il contenuto.
     *
     * @param allegatoId allegato
     * @return la comunicazione, se l'allegato esiste
     */
    Optional<UUID> comunicazioneDellAllegato(UUID allegatoId);

    /**
     * Legge un allegato con il suo contenuto.
     *
     * @param allegatoId allegato
     * @return l'allegato, se esiste
     */
    Optional<FileSalvato> allegato(UUID allegatoId);
}
