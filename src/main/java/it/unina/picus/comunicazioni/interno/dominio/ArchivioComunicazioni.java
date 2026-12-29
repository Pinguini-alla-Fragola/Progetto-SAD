package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Dove si registrano e si leggono le comunicazioni. Il dominio la usa senza sapere come vengono salvati i dati
 * (vedi l'adattatore in {@code interno.persistenza}).
 */
public interface ArchivioComunicazioni {

    /**
     * Salva la comunicazione, i suoi destinatari e i suoi allegati, tutti insieme, e li scrive subito nel database:
     * notifiche in app e avvisi email, registrati dopo nella stessa transazione, leggono i destinatari salvati.
     *
     * @param comunicazione la comunicazione già controllata
     */
    void registra(NuovaComunicazione comunicazione);

    /**
     * Registra atomicamente l'istante della prima conferma per la coppia comunicazione e account registrata
     * all'invio, con il modo in cui è arrivata. Una conferma ripetuta o concorrente restituisce il riscontro già
     * salvato e non ne cambia né l'istante né il modo. L'operazione richiede una transazione di scrittura aperta dal
     * chiamante.
     *
     * @param comunicazioneId identificativo della comunicazione
     * @param destinatarioId account destinatario ricavato dall'identità verificata
     * @param istante istante rilevato dal server per questa conferma
     * @param allApertura {@code true} se la conferma arriva all'apertura, {@code false} se con il pulsante
     * @return riscontro salvato, già confermato, oppure vuoto se manca la riga del destinatario
     */
    Optional<RiscontroLettura> registraPrimaConferma(UUID comunicazioneId, UUID destinatarioId, Instant istante,
            boolean allApertura);

    /**
     * Legge il riscontro del destinatario senza registrarne uno nuovo, nella transazione del chiamante.
     *
     * @param comunicazioneId identificativo della comunicazione
     * @param destinatarioId account destinatario ricavato dall'identità verificata
     * @return riscontro salvato, eventualmente non ancora confermato, oppure vuoto se manca la riga del destinatario
     */
    Optional<RiscontroLettura> riscontro(UUID comunicazioneId, UUID destinatarioId);

    /**
     * Blocca fino al commit, in ordine di account, le righe dei destinatari che non hanno ancora confermato la
     * lettura, con lo stesso lock che prende la conferma sulla propria riga: una conferma in corso finisce prima e il
     * suo destinatario resta fuori, una conferma che arriva dopo aspetta il commit. Serve al promemoria del Banco, che
     * nella stessa transazione rimette da leggere la notifica e in coda l'avviso email di quei destinatari.
     *
     * @param comunicazioneId comunicazione da ricordare
     * @param soloTra account scelti dal Banco, eventualmente nessuno; {@code null} per tutti i destinatari
     * @return genere della comunicazione e destinatari bloccati; vuoto se la comunicazione non esiste
     */
    Optional<NonConfermati> bloccaChiNonHaLetto(UUID comunicazioneId, Set<UUID> soloTra);

    /**
     * Destinatari che non hanno ancora confermato la lettura, bloccati fino al commit.
     *
     * @param genere genere della comunicazione, che decide il tipo di notifica
     * @param destinatari account bloccati, eventualmente nessuno
     */
    record NonConfermati(GenereComunicazione genere, Set<UUID> destinatari) {

        public NonConfermati {
            destinatari = Set.copyOf(destinatari);
        }
    }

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
     * @param filtro ricerca e filtri
     * @param paginazione pagina chiesta
     * @return la pagina, senza il contenuto degli allegati, con il numero di conferme di ogni comunicazione
     */
    Pagina<ComunicazioneSalvata> elencoInviate(FiltroComunicazioni filtro, Paginazione paginazione);

    /**
     * Restituisce una pagina delle comunicazioni ricevute da un account che rispettano il filtro, dalla più
     * recente, ciascuna con la conferma di quell'account.
     *
     * @param destinatarioId account destinatario
     * @param filtro ricerca e filtri
     * @param paginazione pagina chiesta
     * @return la pagina, senza il contenuto degli allegati
     */
    Pagina<ComunicazioneSalvata> elencoRicevute(UUID destinatarioId, FiltroComunicazioni filtro,
            Paginazione paginazione);

    /**
     * Cerca una comunicazione.
     *
     * @param comunicazioneId comunicazione cercata
     * @param lettoreId account che la consulta, per indicare la sua conferma se è un destinatario
     * @return la comunicazione, se esiste
     */
    Optional<ComunicazioneSalvata> cerca(UUID comunicazioneId, UUID lettoreId);

    /**
     * Dice se un account è tra i destinatari registrati al momento dell'invio, senza leggere gli altri.
     *
     * @param comunicazioneId comunicazione
     * @param accountId account da cercare
     * @return l'account, se è un destinatario; vuoto se non lo è o se la comunicazione non esiste
     */
    Set<UUID> destinatarioTra(UUID comunicazioneId, UUID accountId);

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
