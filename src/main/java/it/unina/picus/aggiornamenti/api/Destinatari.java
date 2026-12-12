package it.unina.picus.aggiornamenti.api;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Chi riceve un segnale: ogni connessione di un ruolo, per esempio tutto il Banco, e quelle di singoli account. Chi
 * segnala indica solo account e ruoli che possono già leggere la risorsa.
 *
 * @param ruoli ruoli le cui connessioni ricevono il segnale
 * @param account account le cui connessioni ricevono il segnale
 */
public record Destinatari(Set<RuoloUtente> ruoli, Set<UUID> account) {

    /**
     * Copia ruoli e account in insiemi non modificabili.
     *
     * @throws NullPointerException se manca un insieme o uno dei suoi elementi
     */
    public Destinatari {
        ruoli = Set.copyOf(ruoli);
        account = Set.copyOf(account);
    }

    /**
     * Ogni connessione aperta da un account del ruolo.
     *
     * @param ruolo ruolo destinatario
     * @return destinatari con il solo ruolo
     */
    public static Destinatari ruolo(RuoloUtente ruolo) {
        return new Destinatari(EnumSet.of(ruolo), Set.of());
    }

    /**
     * Le connessioni degli account indicati; i valori {@code null} si ignorano, così un erogatore non ancora
     * assegnato non richiede un controllo a chi segnala.
     *
     * @param account account destinatari
     * @return destinatari con i soli account
     */
    public static Destinatari account(UUID... account) {
        return account(Arrays.asList(account));
    }

    /**
     * Le connessioni degli account indicati; i valori {@code null} si ignorano.
     *
     * @param account account destinatari
     * @return destinatari con i soli account
     */
    public static Destinatari account(Collection<UUID> account) {
        Set<UUID> presenti = new HashSet<>(account);
        presenti.remove(null);
        return new Destinatari(Set.of(), presenti);
    }

    /**
     * Unione con altri destinatari.
     *
     * @param altri destinatari da aggiungere
     * @return destinatari di entrambi
     */
    public Destinatari e(Destinatari altri) {
        Objects.requireNonNull(altri, "altri");
        Set<RuoloUtente> tuttiRuoli = EnumSet.noneOf(RuoloUtente.class);
        tuttiRuoli.addAll(ruoli);
        tuttiRuoli.addAll(altri.ruoli);
        Set<UUID> tuttiAccount = new HashSet<>(account);
        tuttiAccount.addAll(altri.account);
        return new Destinatari(tuttiRuoli, tuttiAccount);
    }
}
