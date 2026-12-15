package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Tipi condivisi delle comunicazioni del Banco, dei riscontri e degli avvisi operativi, che il centro notifiche mostra
 * come notifiche. Non è un servizio: i casi d'uso del modulo sono esposti dalle rotte HTTP di
 * {@code it.unina.picus.comunicazioni.web}, verso Richieste da {@link AvvisiOperativiApi} e
 * {@link AvvisiAnnullamentoApi} e verso Monitoraggio da {@link NotificheMonitoraggioApi}.
 */
public final class ComunicazioniApi {

    private ComunicazioniApi() {
    }

    /**
     * Riscontro di un account destinatario, anche se ancora in attesa.
     *
     * @param destinatarioId account destinatario
     * @param nomeVisualizzato nome dell'organizzazione o dell'operatore
     * @param tipo {@link RuoloUtente#OPT} o {@link RuoloUtente#OPERATORE}, {@code null} se l'account non è più noto
     * @param comune comune della sede della OPT o del territorio dell'operatore, {@code null} se non è noto
     * @param confermataIl istante della prima conferma, oppure {@code null} in assenza di riscontro
     */
    public record Riscontro(UUID destinatarioId, String nomeVisualizzato, RuoloUtente tipo, String comune,
            Instant confermataIl) {}

    /**
     * Avviso di un evento operativo con i riferimenti da usare nel modulo Richieste.
     *
     * @param id identificativo dell'avviso
     * @param tipo evento che ha generato l'avviso
     * @param richiestaId riferimento alla richiesta
     * @param contattoId riferimento al contatto per gli avvisi di disponibilità, altrimenti {@code null}
     * @param registratoIl istante di registrazione dell'avviso
     * @param nomeMisura misura della richiesta annullata, {@code null} per gli altri avvisi
     * @param comuneCodice comune della richiesta annullata, {@code null} per gli altri avvisi
     */
    public record AvvisoOperativo(UUID id, TipoAvviso tipo, UUID richiestaId, UUID contattoId, Instant registratoIl,
            String nomeMisura, String comuneCodice) {}

    /** Selezioni previste per una comunicazione del Banco. */
    public enum TipoDestinatari {
        /** Tutti gli account organizzativi OPT attivi. */
        TUTTE_LE_OPT,
        /** Account organizzativi OPT selezionati dal Banco. */
        GRUPPO_OPT,
        /** Tutti gli account personali degli operatori attivi. */
        TUTTI_GLI_OPERATORI,
        /** Account personali degli operatori selezionati dal Banco. */
        GRUPPO_OPERATORI,
        /** OPT e operatori selezionati dal Banco nello stesso elenco. */
        GRUPPO_OPT_E_OPERATORI
    }

    /**
     * Notifica del centro notifiche: solo riferimenti per aprire la pratica, il contatto, la comunicazione o il
     * trimestre, mai dati degli assistiti né testi delle comunicazioni (#383).
     *
     * @param id identificativo della notifica
     * @param tipo evento notificato
     * @param categoria filtro a cui appartiene il tipo
     * @param registrataIl istante dell'evento
     * @param lettaIl istante della lettura, oppure {@code null} se non è ancora letta
     * @param richiestaId pratica, per le notifiche delle richieste e delle disponibilità
     * @param contattoId contatto, per le notifiche indirizzate all'erogatore interpellato
     * @param comunicazioneId comunicazione o promemoria ricevuto
     * @param anno anno del trimestre delle schede complete
     * @param trimestre numero del trimestre delle schede complete, da 1 a 4
     * @param nomeMisura misura della pratica, se nota
     * @param comuneCodice comune della pratica, se noto
     * @param azione azione preparata da un assistente, solo per {@link TipoAvviso#AZIONE_ASSISTENTE}
     */
    public record Notifica(UUID id, TipoAvviso tipo, CategoriaNotifica categoria, Instant registrataIl,
            Instant lettaIl, UUID richiestaId, UUID contattoId, UUID comunicazioneId, Integer anno,
            Integer trimestre, String nomeMisura, String comuneCodice, AzioneNotificata azione) {}

    /**
     * Azione preparata da un assistente che aspetta la conferma della persona in PICUS. Testi scritti da PICUS, senza
     * dati degli assistiti.
     *
     * @param id identificativo dell'azione, per confermarla o annullarla
     * @param tipo nome dello strumento che l'ha preparata
     * @param etichetta nome dell'azione
     * @param riepilogo cosa farà l'azione
     * @param assistente nome dell'assistente che l'ha preparata
     * @param scadeIl istante oltre il quale non si conferma più
     * @param esito {@code null} finché è in attesa
     * @param completa se va completata nella pagina dell'azione prima di confermarla
     */
    public record AzioneNotificata(UUID id, String tipo, String etichetta, String riepilogo, String assistente,
            Instant scadeIl, EsitoAzioneNotificata esito, boolean completa) {}

    /** Come è finita un'azione notificata. */
    public enum EsitoAzioneNotificata {
        /** Confermata ed eseguita. */
        ESEGUITA,
        /** Confermata ma PICUS non l'ha potuta eseguire. */
        NON_RIUSCITA,
        /** Annullata dalla persona. */
        ANNULLATA
    }

    /** Filtri del centro notifiche: ogni tipo notificabile appartiene a uno solo. */
    public enum CategoriaNotifica {
        /** Annullamento, rifiuto, proposte di appuntamento e accordo confermato della pratica. */
        RICHIESTE,
        /** Contatti di disponibilità e risposte degli erogatori. */
        DISPONIBILITA,
        /** Comunicazioni e promemoria ricevuti dal Banco. */
        COMUNICAZIONI,
        /** Rendicontazione trimestrale. */
        MONITORAGGIO,
        /** Azioni preparate da un assistente che aspettano la conferma della persona. */
        DA_CONFERMARE;

        /** {@return tipi notificabili della categoria} */
        public Set<TipoAvviso> tipi() {
            Set<TipoAvviso> tipi = EnumSet.noneOf(TipoAvviso.class);
            for (TipoAvviso tipo : TipoAvviso.values()) {
                if (tipo.categoria == this) {
                    tipi.add(tipo);
                }
            }
            return tipi;
        }
    }

    /**
     * Eventi comunicati nell'app. Quelli con una categoria sono notifiche del centro notifiche; gli altri restano
     * informazioni del contatto o anteprime.
     */
    public enum TipoAvviso {
        /** Disponibilità da valutare per il contatto ricevuto. */
        RICHIESTA_DISPONIBILITA(CategoriaNotifica.DISPONIBILITA),
        /** Annullamento della richiesta. */
        RICHIESTA_ANNULLATA(CategoriaNotifica.RICHIESTE),
        /** Contatto di disponibilità ritirato dal Banco o chiuso dall'annullamento della richiesta. */
        CONTATTO_RITIRATO(CategoriaNotifica.DISPONIBILITA),
        /** Risposta del destinatario arrivata dopo il ritiro del contatto e respinta (#66): nota del contatto. */
        RISPOSTA_TARDIVA(null),
        /** All'altra parte dello scambio: nuova proposta di appuntamento nella pratica (#187, #398). */
        PROPOSTA_APPUNTAMENTO(CategoriaNotifica.RICHIESTE),
        /** A chi ha inviato la proposta corrente: l'altra parte ha dato l'assenso (#398). */
        PROPOSTA_ACCETTATA(CategoriaNotifica.RICHIESTE),
        /** Al Banco: l'erogatore interpellato è disponibile. */
        RISPOSTA_DISPONIBILE(CategoriaNotifica.DISPONIBILITA),
        /** Al Banco: l'erogatore interpellato non è disponibile. */
        RISPOSTA_NON_DISPONIBILE(CategoriaNotifica.DISPONIBILITA),
        /** Alla OPT richiedente: il Banco ha rifiutato la richiesta. */
        RICHIESTA_RIFIUTATA(CategoriaNotifica.RICHIESTE),
        /** Alla OPT richiedente e all'erogatore assegnato: il Banco ha confermato l'accordo. */
        ACCORDO_CONFERMATO(CategoriaNotifica.RICHIESTE),
        /** Alla OPT o all'operatore destinatario: nuova comunicazione del Banco. */
        COMUNICAZIONE_RICEVUTA(CategoriaNotifica.COMUNICAZIONI),
        /** Alla OPT o all'operatore destinatario: nuovo promemoria del Banco. */
        PROMEMORIA_RICEVUTO(CategoriaNotifica.COMUNICAZIONI),
        /** Al Banco: ogni operatore attivo ha inviato la scheda del trimestre. */
        SCHEDE_TRIMESTRE_COMPLETE(CategoriaNotifica.MONITORAGGIO),
        /** Al Banco: un trimestre già completo attende di nuovo delle schede, per esempio di un operatore attivato. */
        SCHEDE_TRIMESTRE_RIAPERTO(CategoriaNotifica.MONITORAGGIO),
        /** All'account per cui un assistente ha preparato un'azione da confermare in PICUS. */
        AZIONE_ASSISTENTE(CategoriaNotifica.DA_CONFERMARE);

        private final CategoriaNotifica categoria;

        TipoAvviso(CategoriaNotifica categoria) {
            this.categoria = categoria;
        }

        /** {@return filtro del centro notifiche, vuoto se il tipo non è una notifica} */
        public Optional<CategoriaNotifica> categoria() {
            return Optional.ofNullable(categoria);
        }

        /** {@return tipi mostrati nel centro notifiche} */
        public static Set<TipoAvviso> notificabili() {
            Set<TipoAvviso> tipi = EnumSet.noneOf(TipoAvviso.class);
            for (TipoAvviso tipo : values()) {
                if (tipo.categoria != null) {
                    tipi.add(tipo);
                }
            }
            return tipi;
        }
    }
}
