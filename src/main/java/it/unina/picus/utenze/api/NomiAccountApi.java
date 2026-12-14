package it.unina.picus.utenze.api;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/** Fornisce i nomi degli account già individuati dai casi d'uso degli altri moduli. */
public interface NomiAccountApi {

    /**
     * Legge in blocco il nome visualizzato degli account indicati, anche se revocati.
     *
     * @param accountIds identificativi degli account da consultare
     * @return nomi per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, String> nomiVisualizzati(Set<UUID> accountIds);

    /**
     * Legge in blocco come la rubrica del Banco mostra gli account indicati, anche revocati: nome, riferimento del
     * profilo, stato e se un altro account dello stesso ruolo ha lo stesso nome.
     *
     * @param accountIds identificativi degli account da consultare
     * @return nominativi per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, Nominativo> nominativi(Set<UUID> accountIds);

    /**
     * Legge in blocco il nome del comune degli account indicati, anche revocati: la sede per una OPT, il territorio
     * per un operatore.
     *
     * @param accountIds identificativi degli account da consultare
     * @return nome del comune per identificativo, senza voci per gli account sconosciuti o senza comune
     */
    Map<UUID, String> comuni(Set<UUID> accountIds);

    /**
     * Legge in blocco il ruolo degli account indicati, anche revocati.
     *
     * @param accountIds identificativi degli account da consultare
     * @return ruolo per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, RuoloUtente> ruoli(Set<UUID> accountIds);

    /**
     * Legge in blocco nome, ruolo e comune degli account indicati, anche revocati: quello che serve a un elenco di
     * destinatari, con una sola chiamata.
     *
     * @param accountIds identificativi degli account da consultare
     * @return profili per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, ProfiloAccount> profili(Set<UUID> accountIds);

    /**
     * Legge in blocco nome visualizzato e ruolo degli account indicati, anche revocati, con una sola lettura.
     *
     * @param accountIds identificativi degli account da consultare
     * @return nome e ruolo per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, NomeERuolo> nomiERuoli(Set<UUID> accountIds);

    /**
     * Cerca gli account di un ruolo, anche revocati, il cui nome visualizzato contiene la parola indicata, senza
     * distinguere maiuscole e accenti: serve agli elenchi degli altri moduli che registrano solo l'identificativo.
     *
     * @param parola una parola del testo cercato, non vuota
     * @param ruolo ruolo degli account cercati
     * @return identificativi degli account trovati, eventualmente nessuno
     */
    Set<UUID> cercaPerNome(String parola, RuoloUtente ruolo);

    /**
     * Account come lo mostra la rubrica del Banco, senza recapiti.
     *
     * @param nome nome visualizzato
     * @param riferimento codice struttura per una OPT, tipologia per un operatore; {@code null} se manca il profilo
     * @param stato stato dell'account
     * @param omonimo {@code true} se un altro account dello stesso ruolo ha lo stesso nome, senza contare le maiuscole
     */
    record Nominativo(String nome, String riferimento, StatoUtenza stato, boolean omonimo) {}

    /**
     * Account come lo mostra un elenco di destinatari.
     *
     * @param nome nome visualizzato
     * @param ruolo ruolo dell'account
     * @param comune nome del comune (sede di una OPT, territorio di un operatore); {@code null} se manca
     */
    record ProfiloAccount(String nome, RuoloUtente ruolo, String comune) {}

    /**
     * Nome visualizzato e ruolo di un account.
     *
     * @param nome nome visualizzato
     * @param ruolo ruolo dell'account
     */
    record NomeERuolo(String nome, RuoloUtente ruolo) {}
}
