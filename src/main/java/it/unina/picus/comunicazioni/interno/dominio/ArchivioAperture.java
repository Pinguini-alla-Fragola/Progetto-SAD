package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;

/**
 * Dati della misurazione delle aperture (#262): interruttore del Banco, invii misurati con le impronte dei codici,
 * conteggi per gruppo e chiavi temporanee degli account distinti. Il legame tra invio e account vive solo finché si può
 * contare l'apertura; i conteggi non contengono account.
 */
public interface ArchivioAperture {

    /** {@return l'interruttore del Banco} */
    ImpostazioneMisurazione impostazione();

    /**
     * Legge l'interruttore e lo blocca in condivisione fino alla fine della transazione: uno spegnimento concorrente
     * aspetta, così nessun codice nasce dopo che lo spegnimento ha eliminato gli altri. Va chiamato in una transazione.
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
     * Registra il codice di un tentativo di spedizione. Il primo tentativo di un invio ne crea la riga; i tentativi
     * successivi dello stesso invio aggiungono il loro codice alla stessa riga, così l'invio conta una volta.
     *
     * @param invioId invio dell'avviso, uguale per i tentativi tecnici e nuovo per ogni sollecito
     * @param destinatarioId account destinatario
     * @param genere genere della comunicazione
     * @param impronta impronta del codice
     * @param istante istante della preparazione
     */
    void preparaInvio(UUID invioId, UUID destinatarioId, GenereComunicazione genere, String impronta,
            Instant istante);

    /**
     * Segna l'invio come riuscito, se non lo era già, con mese e fine della finestra.
     *
     * @param invioId invio dell'avviso
     * @param istante istante dell'invio riuscito
     * @param mese mese dell'invio, ora di Roma
     * @param scadeIl fine della finestra, esclusa
     * @return destinatario, genere e caricamento già avvenuto; vuoto se l'invio era già riuscito o non c'è più, per
     *         esempio dopo una revoca
     */
    Optional<InvioRiuscito> segnaRiuscito(UUID invioId, Instant istante, LocalDate mese, Instant scadeIl);

    /**
     * Conta un invio riuscito nel gruppo, con la sua apertura se l'immagine era già stata caricata. Blocca la riga del
     * gruppo fino alla fine della transazione.
     *
     * @param gruppo mese e genere
     * @param aperto vero se l'immagine è stata caricata prima che l'invio risultasse riuscito
     * @return vero se il gruppo aveva già raggiunto la soglia di account distinti
     */
    boolean contaInvio(GruppoAperture gruppo, boolean aperto);

    /**
     * Aggiunge un account alle chiavi del gruppo, se non c'è già.
     *
     * @param gruppo mese e genere, già bloccato da {@link #contaInvio}
     * @param chiave chiave del destinatario ({@link RegoleAperture#chiaveDestinatario})
     * @return account distinti del gruppo, compreso questo
     */
    int aggiungiDestinatario(GruppoAperture gruppo, String chiave);

    /**
     * Segna che il gruppo ha raggiunto la soglia ed elimina le sue chiavi, che non servono più.
     *
     * @param gruppo mese e genere
     */
    void segnaSufficiente(GruppoAperture gruppo);

    /**
     * Registra la prima richiesta valida dell'immagine: un codice sconosciuto, revocato o fuori finestra, o un invio
     * già caricato, non cambia nulla. Due richieste concorrenti dello stesso invio ne registrano una.
     *
     * @param impronta impronta del codice arrivato
     * @param istante istante della richiesta
     * @return il gruppo in cui contare l'apertura, se l'invio è già riuscito; vuoto se non c'è nulla da contare ora
     */
    Optional<GruppoAperture> registraCaricamento(String impronta, Instant istante);

    /**
     * Conta un'apertura nel gruppo.
     *
     * @param gruppo mese e genere
     */
    void contaApertura(GruppoAperture gruppo);

    /**
     * Elimina gli invii misurati di un account con i loro codici, che non tornano più validi.
     *
     * @param destinatarioId account che ha revocato il consenso
     * @return invii eliminati
     */
    int eliminaInviiDi(UUID destinatarioId);

    /**
     * Elimina tutti gli invii misurati con i loro codici.
     *
     * @return invii eliminati
     */
    int eliminaTuttiGliInvii();

    /**
     * Elimina gli invii la cui finestra è finita e quelli mai riusciti preparati prima del limite.
     *
     * @param ora istante della pulizia
     * @param preparatiPrima limite per gli invii mai riusciti
     * @return invii eliminati
     */
    int eliminaInviiScaduti(Instant ora, Instant preparatiPrima);

    /**
     * Elimina le chiavi degli account dei mesi chiusi.
     *
     * @param mese primo mese ancora aperto
     * @return chiavi eliminate
     */
    int eliminaChiaviPrima(LocalDate mese);

    /**
     * Elimina i conteggi dei mesi da non conservare più.
     *
     * @param mese primo mese da conservare
     * @return gruppi eliminati
     */
    int eliminaConteggiPrima(LocalDate mese);

    /** {@return i conteggi di tutti i gruppi conservati, dal mese più recente} */
    List<ConteggiAperture> conteggi();

    /**
     * Invio appena segnato come riuscito.
     *
     * @param destinatarioId account destinatario
     * @param genere genere della comunicazione
     * @param caricato vero se l'immagine era già stata caricata
     */
    record InvioRiuscito(UUID destinatarioId, GenereComunicazione genere, boolean caricato) {}
}
