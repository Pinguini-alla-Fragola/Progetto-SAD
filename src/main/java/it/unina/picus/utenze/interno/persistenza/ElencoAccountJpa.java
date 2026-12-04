package it.unina.picus.utenze.interno.persistenza;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

/**
 * Elenco paginato degli account di OPT e operatori con i riferimenti del profilo, letto con una sola query per pagina.
 * Ricerca e filtri valgono su tutto l'elenco.
 */
@Repository
public class ElencoAccountJpa {

    private static final String PROFILI = """
             from AccountJpa a
             left join ProfiloOptJpa po on po.accountId = a.id
             left join ProfiloOperatoreJpa pr on pr.accountId = a.id
            """;

    private final EntityManager entita;

    public ElencoAccountJpa(EntityManager entita) {
        this.entita = entita;
    }

    /**
     * Legge una pagina di account: prima le OPT, poi gli operatori, ciascun gruppo per nome.
     *
     * @param filtro ruoli, stato e testo cercato
     * @param pagina pagina da leggere
     * @return righe della pagina
     */
    public List<RigaAccount> cerca(FiltroAccount filtro, Paginazione pagina) {
        Condizioni condizioni = new Condizioni(filtro);
        TypedQuery<RigaAccount> query = entita.createQuery("""
                select a.id, a.nome, a.email, coalesce(po.codiceStruttura, pr.tipologia),
                       coalesce(po.comuneCodice, pr.comuneCodice), a.ruolo, a.stato
                """ + PROFILI + " where " + condizioni.clausola()
                + " order by case when a.ruolo = :primoRuolo then 0 else 1 end, lower(a.nome), a.id", RigaAccount.class)
                .setParameter("primoRuolo", RuoloUtente.OPT);
        return condizioni.parametri(query)
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList();
    }

    /**
     * Conta gli account che rispettano il filtro.
     *
     * @param filtro ruoli, stato e testo cercato
     * @return numero di account
     */
    public long conta(FiltroAccount filtro) {
        Condizioni condizioni = new Condizioni(filtro);
        return condizioni.parametri(entita.createQuery(
                "select count(a)" + PROFILI + " where " + condizioni.clausola(), Long.class)).getSingleResult();
    }

    /**
     * Conta gli account dei ruoli indicati per stato, senza altri filtri.
     *
     * @param ruoli ruoli da contare
     * @return numero di account per ogni stato, zero compreso
     */
    public Map<StatoUtenza, Long> contaPerStato(Set<RuoloUtente> ruoli) {
        Map<StatoUtenza, Long> conteggi = new EnumMap<>(StatoUtenza.class);
        for (StatoUtenza stato : StatoUtenza.values()) {
            conteggi.put(stato, 0L);
        }
        entita.createQuery("select a.stato, count(a) from AccountJpa a where a.ruolo in :ruoli group by a.stato",
                        Object[].class)
                .setParameter("ruoli", ruoli)
                .getResultList()
                .forEach(riga -> conteggi.put((StatoUtenza) riga[0], (Long) riga[1]));
        return conteggi;
    }

    /**
     * Ricerca nell'elenco degli account.
     *
     * @param ruoli ruoli degli account elencati
     * @param stato stato cercato; {@code null} per tutti
     * @param testo testo cercato in nome, email, codice struttura e tipologia; vuoto per non filtrare
     * @param comuni comuni il cui nome contiene il testo cercato
     */
    public record FiltroAccount(Set<RuoloUtente> ruoli, StatoUtenza stato, String testo, Set<String> comuni) {

        public FiltroAccount {
            ruoli = Set.copyOf(ruoli);
            testo = testo == null ? "" : testo.strip();
            comuni = Set.copyOf(comuni);
        }
    }

    /**
     * Account con i riferimenti del profilo.
     *
     * @param id identificativo dell'account
     * @param nome nome visualizzato
     * @param email indirizzo di accesso
     * @param riferimento codice struttura per una OPT, tipologia per un operatore
     * @param comuneCodice comune del profilo
     * @param ruolo ruolo dell'account
     * @param stato stato dell'account
     */
    public record RigaAccount(UUID id, String nome, String email, String riferimento, String comuneCodice,
            RuoloUtente ruolo, StatoUtenza stato) {}

    private static final class Condizioni {
        private final StringBuilder clausola = new StringBuilder("a.ruolo in :ruoli");
        private final Map<String, Object> valori = new HashMap<>();

        Condizioni(FiltroAccount filtro) {
            valori.put("ruoli", filtro.ruoli());
            if (filtro.stato() != null) {
                clausola.append(" and a.stato = :stato");
                valori.put("stato", filtro.stato());
            }
            if (!filtro.testo().isEmpty()) {
                List<String> alternative = new ArrayList<>(List.of(
                        "lower(a.nome) like :modello escape '!'",
                        "lower(a.email) like :modello escape '!'",
                        "lower(po.codiceStruttura) like :modello escape '!'",
                        "lower(pr.tipologia) like :modello escape '!'"));
                valori.put("modello", RicercaTestuale.modello(filtro.testo()));
                if (!filtro.comuni().isEmpty()) {
                    alternative.add("po.comuneCodice in :comuni");
                    alternative.add("pr.comuneCodice in :comuni");
                    valori.put("comuni", filtro.comuni());
                }
                clausola.append(" and (").append(String.join(" or ", alternative)).append(')');
            }
        }

        String clausola() {
            return clausola.toString();
        }

        <T> TypedQuery<T> parametri(TypedQuery<T> query) {
            valori.forEach(query::setParameter);
            return query;
        }
    }
}
