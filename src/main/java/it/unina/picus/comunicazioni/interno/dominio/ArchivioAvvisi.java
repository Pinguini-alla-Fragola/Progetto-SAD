package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.EsitoAzioneNotificata;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi.AzioneDaNotificare;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Dove si registrano e si leggono gli avvisi operativi, che il centro notifiche mostra come notifiche. Le scritture
 * sono idempotenti dove l'evento si può ripetere e usano la transazione aperta dal chiamante (vedi l'adattatore in
 * {@code interno.persistenza}).
 */
public interface ArchivioAvvisi {

    /**
     * Registra l'avviso di disponibilità del contatto, una sola volta per contatto.
     *
     * @param pratica pratica associata, con misura e comune
     * @param contattoId contatto da aprire per rispondere
     * @param destinatarioId account interpellato
     * @param istante istante di registrazione
     */
    void registraDisponibilita(RiferimentoPratica pratica, UUID contattoId, UUID destinatarioId, Instant istante);

    /**
     * Registra l'avviso di ritiro del contatto, una sola volta per contatto.
     *
     * @param pratica pratica associata, con misura e comune
     * @param contattoId contatto ritirato
     * @param destinatarioId erogatore del contatto
     * @param istante istante di registrazione
     */
    void registraRitiro(RiferimentoPratica pratica, UUID contattoId, UUID destinatarioId, Instant istante);

    /**
     * Registra l'avviso della risposta arrivata dopo il ritiro, una sola volta per contatto. Non è una notifica: resta
     * una nota del contatto.
     *
     * @param pratica pratica associata, con misura e comune
     * @param contattoId contatto ritirato
     * @param destinatarioId erogatore del contatto
     * @param istante istante di registrazione
     */
    void registraRispostaTardiva(RiferimentoPratica pratica, UUID contattoId, UUID destinatarioId, Instant istante);

    /**
     * Registra l'avviso di annullamento per un destinatario, una sola volta per richiesta e destinatario.
     *
     * @param richiesta richiesta annullata con i riferimenti da mostrare nell'avviso
     * @param destinatarioId account coinvolto
     * @param istante istante di registrazione
     */
    void registraAnnullamento(RichiestaAnnullata richiesta, UUID destinatarioId, Instant istante);

    /**
     * Registra una notifica sulla pratica per ogni destinatario: rifiuto e accordo una sola volta per pratica e
     * account, risposta dell'erogatore una volta per risposta.
     *
     * @param tipo {@link TipoAvviso#RICHIESTA_RIFIUTATA}, {@link TipoAvviso#ACCORDO_CONFERMATO},
     *        {@link TipoAvviso#RISPOSTA_DISPONIBILE} o {@link TipoAvviso#RISPOSTA_NON_DISPONIBILE}
     * @param pratica pratica con misura e comune
     * @param destinatari account da notificare
     * @param istante istante dell'evento
     */
    void registraEsito(TipoAvviso tipo, RiferimentoPratica pratica, Collection<UUID> destinatari, Instant istante);

    /**
     * Registra la notifica delle schede complete, una sola volta per trimestre e account.
     *
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @param destinatari account da notificare
     * @param istante istante dell'invio che ha completato le schede
     */
    void registraSchedeComplete(int anno, int trimestre, Collection<UUID> destinatari, Instant istante);

    /**
     * Registra un passaggio del trimestre se il suo progressivo supera l'ultimo registrato per quel trimestre, tra
     * schede complete e trimestre riaperto. Il confronto e la scrittura avvengono sotto un blocco del trimestre, così
     * due passaggi consegnati insieme non registrano entrambi lo stesso progressivo superato.
     *
     * @param tipo {@link TipoAvviso#SCHEDE_TRIMESTRE_COMPLETE} o {@link TipoAvviso#SCHEDE_TRIMESTRE_RIAPERTO}
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @param progressivo numero del passaggio, da 1
     * @param destinatari account da notificare
     * @param istante istante della registrazione
     * @return {@code true} se il passaggio è stato registrato
     */
    boolean registraPassaggioTrimestre(TipoAvviso tipo, int anno, int trimestre, int progressivo,
            Collection<UUID> destinatari, Instant istante);

    /**
     * Registra la notifica di una comunicazione appena inviata per ognuno dei suoi destinatari, già registrati nella
     * stessa transazione.
     *
     * @param comunicazioneId comunicazione registrata
     * @param destinatari destinatari registrati con la comunicazione
     * @param tipo {@link TipoAvviso#COMUNICAZIONE_RICEVUTA} o {@link TipoAvviso#PROMEMORIA_RICEVUTO}
     * @param istante istante dell'invio
     */
    void registraComunicazione(UUID comunicazioneId, Set<UUID> destinatari, TipoAvviso tipo, Instant istante);

    /**
     * Rimette da leggere, con l'istante del promemoria del Banco, la notifica della comunicazione per ogni destinatario
     * indicato; se la notifica manca, la registra. Il chiamante ha già bloccato le righe di quei destinatari, che non
     * hanno ancora confermato la lettura, così una conferma concorrente non ritrova la notifica da leggere.
     *
     * @param comunicazioneId comunicazione da ricordare
     * @param destinatari account a cui ricordarla, almeno uno
     * @param tipo {@link TipoAvviso#COMUNICAZIONE_RICEVUTA} o {@link TipoAvviso#PROMEMORIA_RICEVUTO}
     * @param istante istante del promemoria
     * @return quanti destinatari ricevono di nuovo la notifica
     */
    int sollecitaComunicazione(UUID comunicazioneId, Set<UUID> destinatari, TipoAvviso tipo, Instant istante);

    /**
     * Tra i destinatari indicati, quelli che hanno ricevuto un promemoria della comunicazione da {@code dal} in poi.
     * La notifica di un promemoria ha un istante successivo all'invio della comunicazione.
     *
     * @param comunicazioneId comunicazione ricordata
     * @param destinatari account da controllare
     * @param dal inizio dell'intervallo
     * @return gli account già sollecitati nell'intervallo
     */
    Set<UUID> sollecitatiDal(UUID comunicazioneId, Set<UUID> destinatari, Instant dal);

    /**
     * Segna come letta la notifica di una comunicazione quando il destinatario ne conferma la ricezione: la conferma
     * dice già che l'ha letta, e il contatore non deve chiederglielo una seconda volta.
     *
     * @param comunicazioneId comunicazione confermata
     * @param destinatarioId account che conferma
     * @param istante istante della conferma
     */
    void segnaLettaComunicazione(UUID comunicazioneId, UUID destinatarioId, Instant istante);

    /**
     * Registra la notifica di un'azione preparata da un assistente; una seconda per la stessa azione non si registra.
     *
     * @param azione azione da notificare
     * @return {@code true} se registrata ora
     */
    boolean registraAzione(AzioneDaNotificare azione);

    /**
     * Segna l'esito della notifica di un'azione e la segna letta.
     *
     * @param azioneId azione conclusa
     * @param esito come è finita
     * @param istante istante dell'esito
     * @return destinatario della notifica aggiornata; {@code null} se l'azione non ha notifica o ha già un esito
     */
    UUID concludiAzione(UUID azioneId, EsitoAzioneNotificata esito, Instant istante);

    /** Avvisi restituiti al massimo da {@link #elencoPer(UUID)}: i più recenti. */
    int MASSIMO_ELENCO = 500;

    /**
     * Elenca gli avvisi di disponibilità, ritiro e risposta tardiva di un account in ordine di registrazione, solo i
     * {@value #MASSIMO_ELENCO} più recenti.
     *
     * @param destinatarioId account destinatario
     * @return avvisi dell'account, al massimo {@value #MASSIMO_ELENCO}
     */
    List<AvvisoOperativo> elencoPer(UUID destinatarioId);

    /**
     * Le notifiche di richiesta di disponibilità dei contatti indicati, in ordine di registrazione: completano
     * {@link #elencoPer(UUID)} con i contatti ancora in attesa la cui notifica è rimasta fuori dal tetto.
     *
     * @param destinatarioId account destinatario
     * @param contattoIds contatti cercati
     * @return una notifica per ciascun contatto dell'account che ne ha una
     */
    List<AvvisoOperativo> richiesteDisponibilita(UUID destinatarioId, Collection<UUID> contattoIds);
}
