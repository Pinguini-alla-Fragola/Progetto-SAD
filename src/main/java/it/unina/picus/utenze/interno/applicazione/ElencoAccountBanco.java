package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;

/**
 * Elenco paginato degli account di OPT e operatori per il Banco, usato dalla pagina Account e dalla rubrica. Ricerca e
 * filtri valgono su tutto l'elenco e non solo sulla pagina mostrata.
 */
public interface ElencoAccountBanco {

    /**
     * Legge una pagina di account: prima le OPT, poi gli operatori, ciascun gruppo per nome.
     *
     * @param attore identità ricavata dal server: solo il Banco legge l'elenco
     * @param ricerca testo, ruolo, stato e pagina
     * @return pagina degli account, eventualmente vuota
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    Pagina<AccountAmministrativo> cerca(IdentitaAutenticata attore, RicercaAccount ricerca);

    /**
     * Conta gli account di OPT e operatori per stato, senza filtri.
     *
     * @param attore identità ricavata dal server: solo il Banco legge i conteggi
     * @return numero di account per ogni stato, zero compreso
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    Map<StatoUtenza, Long> contaPerStato(IdentitaAutenticata attore);

    /**
     * Comuni in cui gli operatori indicati lavorano oltre a quello scelto dal Banco, come li mostra il pannello
     * dell'account. Per un operatore revocato valgono solo finché dura la conservazione (#42).
     *
     * @param attore identità ricavata dal server: solo il Banco legge i comuni
     * @param accountIds account della pagina mostrata
     * @return nomi dei comuni per account, in ordine alfabetico, senza voci per chi non ne ha indicati o è revocato
     *         oltre la conservazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    Map<UUID, List<String>> altriComuni(IdentitaAutenticata attore, Set<UUID> accountIds);

    /**
     * Account indicati che hanno un omonimo fra tutti quelli dello stesso ruolo, in qualsiasi stato e in qualsiasi
     * pagina: chi li mostra aggiunge l'identificativo per distinguerli.
     *
     * @param attore identità ricavata dal server: solo il Banco legge gli omonimi
     * @param accountIds account della pagina mostrata
     * @return identificativi degli account con un omonimo
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    Set<UUID> omonimi(IdentitaAutenticata attore, Set<UUID> accountIds);

    /**
     * Ricerca nell'elenco degli account.
     *
     * @param testo parole cercate in nome, email, codice struttura, tipologia, nome del comune, ruolo e stato; vuoto
     *        per non filtrare
     * @param ruolo ruolo degli account cercati; {@code null} per OPT e operatori
     * @param stato stato degli account cercati; {@code null} per tutti
     * @param pagina pagina da leggere
     */
    record RicercaAccount(String testo, RuoloUtente ruolo, StatoUtenza stato, Paginazione pagina) {

        /** Prima pagina di OPT e operatori, senza filtri. */
        public static final RicercaAccount PRIMA_PAGINA = new RicercaAccount("", null, null, Paginazione.PRIMA);

        public RicercaAccount {
            testo = testo == null ? "" : testo.strip();
            Objects.requireNonNull(pagina, "pagina");
            if (ruolo == RuoloUtente.BANCO) {
                throw new IllegalArgumentException("Gli account del Banco non compaiono nell'elenco");
            }
        }
    }
}
