package it.unina.picus.rendicontazione.dominio;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Account di operatori e OPT come li conosce il servizio: la replica aggiornata dagli eventi di Utenze. Basta agli
 * elenchi e ai nomi nei file; la completezza dei trimestri chiede invece conferma a Utenze ({@link OperatoriAttivi}).
 */
public interface Compilatori {

    /**
     * @param tipo tipo di scheda che gli account compilano
     * @return gli account attivi che compilano quel tipo di scheda
     */
    Set<UUID> attivi(TipoScheda tipo);

    /**
     * Legge in blocco nome, riferimento e omonimia degli account indicati, anche revocati.
     *
     * @param accountIds account da leggere
     * @return nominativi per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, Nominativo> nominativi(Set<UUID> accountIds);

    /**
     * Account come lo mostra la rubrica del Banco.
     *
     * @param nome nome visualizzato
     * @param riferimento codice struttura per una OPT, tipologia per un operatore; {@code null} se manca
     * @param omonimo se un altro account dello stesso ruolo ha lo stesso nome, senza contare le maiuscole
     */
    record Nominativo(String nome, String riferimento, boolean omonimo) {}
}
