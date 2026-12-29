package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.QueryHql;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.NomiAccountApi.Nominativo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

/**
 * Elenco paginato degli account di OPT e operatori con i riferimenti del profilo, letto con una sola query per pagina.
 * Ricerca e filtri valgono su tutto l'elenco; il testo cercato si confronta parola per parola con
 * {@link RicercaTestuale}.
 */
@Repository
public class ElencoAccountJpa {

    private static final String RIGHE = """
            select a.id, a.nome, a.email, coalesce(po.codiceStruttura, cast(pr.tipologia as String)),
                   coalesce(po.comuneCodice, pr.comuneCodice), a.ruolo, a.stato,
                   po.referenteNome, po.referenteCognome, po.referenteTelefono,
                   a.revocatoIl, a.creatoIl, autore.nome, invito.creatoIl, invito.scadenza
            """;
    private static final String PROFILI = """
             from AccountJpa a
             left join ProfiloOptJpa po on po.accountId = a.id
             left join ProfiloOperatoreJpa pr on pr.accountId = a.id
            """;
    /** Chi ha creato l'account e l'ultimo link di attivazione ancora da usare, solo per le righe mostrate. */
    private static final String DETTAGLI = """
             left join AccountJpa autore on autore.id = a.creatoDa
             left join TokenAttivazioneJpa invito on invito.accountId = a.id and invito.usatoIl is null
                  and invito.ordineEmissione = (select max(t.ordineEmissione) from TokenAttivazioneJpa t
                                                 where t.accountId = a.id)
            """;

    private final EntityManager entita;

    public ElencoAccountJpa(EntityManager entita) {
        this.entita = entita;
    }

    /**
     * Legge una pagina di account: prima le OPT, poi gli operatori, ciascun gruppo per nome.
     *
     * @param filtro ruoli, stato e parole cercate
     * @param pagina pagina da leggere
     * @return righe della pagina
     */
    public List<RigaAccount> cerca(FiltroAccount filtro, Paginazione pagina) {
        Condizioni condizioni = new Condizioni(filtro);
        TypedQuery<RigaAccount> query = entita.createQuery(QueryHql.componi(RIGHE, PROFILI, DETTAGLI, " where ",
                        condizioni.clausola(),
                        " order by case when a.ruolo = :primoRuolo then 0 else 1 end, lower(a.nome), a.id"),
                RigaAccount.class)
                .setParameter("primoRuolo", RuoloUtente.OPT);
        return condizioni.parametri(query)
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList();
    }

    /**
     * Conta gli account che rispettano il filtro.
     *
     * @param filtro ruoli, stato e parole cercate
     * @return numero di account
     */
    public long conta(FiltroAccount filtro) {
        Condizioni condizioni = new Condizioni(filtro);
        return condizioni.parametri(entita.createQuery(
                QueryHql.componi("select count(a)", PROFILI, " where ", condizioni.clausola()), Long.class))
                .getSingleResult();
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
     * Account indicati che hanno un omonimo: un altro account dello stesso ruolo, in qualsiasi stato, con lo stesso
     * nome senza contare le maiuscole.
     *
     * @param ids account da controllare
     * @return identificativi degli account con un omonimo
     */
    public Set<UUID> omonimi(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(entita.createQuery("""
                select a.id from AccountJpa a
                where a.id in :ids and exists (select altro.id from AccountJpa altro
                    where altro.ruolo = a.ruolo and altro.id <> a.id and lower(altro.nome) = lower(a.nome))
                """, UUID.class).setParameter("ids", ids).getResultList());
    }

    /**
     * Nominativi degli account indicati, in qualsiasi stato. Gli omonimi si cercano fra tutti gli account dello stesso
     * ruolo, come nella rubrica completa.
     *
     * @param ids account da leggere
     * @return nominativi per identificativo, senza voci per gli account sconosciuti
     */
    public Map<UUID, Nominativo> nominativi(Set<UUID> ids) {
        Set<UUID> omonimi = omonimi(ids);
        Map<UUID, Nominativo> nominativi = new HashMap<>();
        // Solo nome, riferimento e stato: autore e ultimo invito servono all'elenco, non ai nominativi.
        entita.createQuery(QueryHql.componi("""
                        select a.id, a.nome, coalesce(po.codiceStruttura, cast(pr.tipologia as String)), a.stato
                        """, PROFILI, " where a.id in :ids"), Object[].class)
                .setParameter("ids", ids)
                .getResultList()
                .forEach(riga -> {
                    UUID id = (UUID) riga[0];
                    nominativi.put(id, new Nominativo((String) riga[1], (String) riga[2], (StatoUtenza) riga[3],
                            omonimi.contains(id)));
                });
        return Map.copyOf(nominativi);
    }

    /**
     * Comune del profilo degli account indicati, in qualsiasi stato: la sede di una OPT, il territorio di un operatore.
     *
     * @param ids account da leggere
     * @return codice del comune per identificativo, senza voci per gli account sconosciuti o senza comune
     */
    public Map<UUID, String> codiciComune(Set<UUID> ids) {
        Map<UUID, String> comuni = new HashMap<>();
        entita.createQuery(QueryHql.componi("select a.id, coalesce(po.comuneCodice, pr.comuneCodice)", PROFILI,
                        " where a.id in :ids and coalesce(po.comuneCodice, pr.comuneCodice) is not null"),
                        Object[].class)
                .setParameter("ids", ids)
                .getResultList()
                .forEach(riga -> comuni.put((UUID) riga[0], (String) riga[1]));
        return Map.copyOf(comuni);
    }

    /**
     * Comuni in cui gli operatori indicati lavorano oltre a quello scelto dal Banco, come li hanno indicati nel profilo.
     *
     * @param ids account da leggere
     * @return codici dei comuni per identificativo, senza voci per gli account che non ne hanno
     */
    public Map<UUID, List<String>> altriComuni(Set<UUID> ids) {
        Map<UUID, List<String>> comuni = new HashMap<>();
        entita.createQuery("select c from OperatoreComuneJpa c where c.id.accountId in :ids order by c.id.comuneCodice",
                        OperatoreComuneJpa.class)
                .setParameter("ids", ids)
                .getResultList()
                .forEach(c -> comuni.computeIfAbsent(c.getAccountId(), id -> new ArrayList<>()).add(c.getComuneCodice()));
        Map<UUID, List<String>> lette = new HashMap<>();
        comuni.forEach((id, codici) -> lette.put(id, List.copyOf(codici)));
        return Map.copyOf(lette);
    }

    /**
     * Identificativi degli account di un ruolo, in qualsiasi stato, il cui nome contiene la parola senza distinguere
     * maiuscole e accenti.
     *
     * @param parola parola cercata
     * @param ruolo ruolo degli account
     * @return identificativi trovati
     */
    public List<UUID> idPerNome(String parola, RuoloUtente ruolo) {
        return entita.createQuery(QueryHql.componi("select a.id from AccountJpa a where a.ruolo = :ruolo and ",
                        RicercaTestuale.contiene("a.nome", "modello")), UUID.class)
                .setParameter("ruolo", ruolo)
                .setParameter("modello", RicercaTestuale.modello(parola))
                .getResultList();
    }

    /**
     * Ricerca nell'elenco degli account. Un account corrisponde se ogni parola cercata compare in almeno uno dei suoi
     * campi.
     *
     * @param ruoli ruoli degli account elencati
     * @param stato stato cercato; {@code null} per tutti
     * @param parole parole cercate; nessuna per non filtrare
     * @param profiliScaduti account revocati oltre la conservazione: non si trovano per i dati curati nel profilo,
     *                       referente e comuni di lavoro, ma solo per quelli scelti dal Banco
     */
    public record FiltroAccount(Set<RuoloUtente> ruoli, StatoUtenza stato, List<ParolaAccount> parole,
            Set<UUID> profiliScaduti) {

        public FiltroAccount {
            ruoli = Set.copyOf(ruoli);
            parole = List.copyOf(parole);
            profiliScaduti = Set.copyOf(profiliScaduti);
        }
    }

    /**
     * Una parola cercata, con i valori che la contengono fuori dalle colonne di testo dell'account.
     *
     * @param parola parola cercata in nome, email, codice struttura, referente e tipologia
     * @param comuni comuni il cui nome contiene la parola
     * @param ruoli ruoli la cui etichetta contiene la parola
     * @param stati stati la cui etichetta contiene la parola
     */
    public record ParolaAccount(String parola, Set<String> comuni, Set<RuoloUtente> ruoli, Set<StatoUtenza> stati) {

        public ParolaAccount {
            comuni = Set.copyOf(comuni);
            ruoli = Set.copyOf(ruoli);
            stati = Set.copyOf(stati);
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
     * @param referenteNome nome del referente di una OPT, se indicato
     * @param referenteCognome cognome del referente di una OPT, se indicato
     * @param referenteTelefono telefono del referente di una OPT, se indicato
     * @param revocatoIl istante della revoca, solo per un account revocato che lo ha registrato
     * @param creatoIl istante della creazione, se registrato
     * @param autore nome dell'account del Banco che lo ha creato, se registrato
     * @param invitoInviatoIl emissione dell'ultimo link di attivazione non ancora usato, se c'è
     * @param invitoScadenza scadenza dello stesso link
     */
    public record RigaAccount(UUID id, String nome, String email, String riferimento, String comuneCodice,
            RuoloUtente ruolo, StatoUtenza stato, String referenteNome, String referenteCognome,
            String referenteTelefono, Instant revocatoIl,
            Instant creatoIl, String autore, Instant invitoInviatoIl, Instant invitoScadenza) {}

    private static final class Condizioni {
        private final StringBuilder clausola = new StringBuilder("a.ruolo in :ruoli");
        private final Map<String, Object> valori = new HashMap<>();

        Condizioni(FiltroAccount filtro) {
            valori.put("ruoli", filtro.ruoli());
            if (filtro.stato() != null) {
                clausola.append(" and a.stato = :stato");
                valori.put("stato", filtro.stato());
            }
            Set<UUID> scaduti = filtro.profiliScaduti();
            // Il referente di un'OPT e i comuni di lavoro di un operatore si cercano finché la conservazione dopo la
            // revoca non è finita (#42).
            String soloConservati = scaduti.isEmpty() ? "" : " and a.id not in :scaduti";
            if (!scaduti.isEmpty() && !filtro.parole().isEmpty()) {
                valori.put("scaduti", scaduti);
            }
            for (int indice = 0; indice < filtro.parole().size(); indice++) {
                ParolaAccount parola = filtro.parole().get(indice);
                String modello = "modello" + indice;
                List<String> alternative = new ArrayList<>(List.of(
                        RicercaTestuale.contiene("a.nome", modello),
                        RicercaTestuale.contiene("a.email", modello),
                        RicercaTestuale.contiene("po.codiceStruttura", modello),
                        "(" + RicercaTestuale.contiene("po.referenteNome", modello) + soloConservati + ")",
                        "(" + RicercaTestuale.contiene("po.referenteCognome", modello) + soloConservati + ")",
                        RicercaTestuale.contiene("cast(pr.tipologia as String)", modello)));
                valori.put(modello, RicercaTestuale.modello(parola.parola()));
                // Un operatore si trova anche per i comuni in cui lavora oltre a quello del Banco.
                aggiungi(alternative, "(coalesce(po.comuneCodice, pr.comuneCodice) in :comuni" + indice
                        + " or exists (select 1 from OperatoreComuneJpa oc where oc.id.accountId = a.id"
                        + " and oc.id.comuneCodice in :comuni" + indice + soloConservati + "))",
                        "comuni" + indice, parola.comuni());
                aggiungi(alternative, "a.ruolo in :ruoli" + indice, "ruoli" + indice, parola.ruoli());
                aggiungi(alternative, "a.stato in :stati" + indice, "stati" + indice, parola.stati());
                clausola.append(" and (").append(String.join(" or ", alternative)).append(')');
            }
        }

        private void aggiungi(List<String> alternative, String condizione, String nome, Set<?> ammessi) {
            if (!ammessi.isEmpty()) {
                alternative.add(condizione);
                valori.put(nome, ammessi);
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
