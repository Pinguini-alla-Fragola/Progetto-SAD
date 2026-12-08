package it.unina.picus.comunicazioni.interno.persistenza;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.AvvisoAnnullamento;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.ConteggiAnnullamenti;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.FiltroAnnullamenti;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.QueryHql;
import it.unina.picus.shared.RicercaTestuale;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * Avvisi di annullamento letti con l'indice parziale per destinatario e istante (V66). Ogni parola cercata diventa
 * un'alternativa tra la misura conservata nell'avviso e i comuni, le OPT e i destinatari che la contengono.
 */
@Repository
class ArchivioAnnullamentiJpa implements ArchivioAnnullamenti {
    private static final String DA_LEGGERE = "a.lettaIl is null";
    private static final String APPUNTAMENTO_PERSO = "a.appuntamentoIl is not null";

    private final EntityManager entityManager;

    ArchivioAnnullamentiJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public ConteggiAnnullamenti conta(UUID destinatarioId, List<ParolaCercata> parole) {
        Condizioni condizioni = new Condizioni(destinatarioId, parole);
        Object[] riga = condizioni.parametri(entityManager.createQuery(QueryHql.componi(
                "select count(a), coalesce(sum(case when ", DA_LEGGERE, " then 1 else 0 end), 0),",
                " coalesce(sum(case when ", APPUNTAMENTO_PERSO, " then 1 else 0 end), 0)",
                " from AvvisoOperativoJpa a where ", condizioni.clausola()), Object[].class)).getSingleResult();
        return new ConteggiAnnullamenti(numero(riga[0]), numero(riga[1]), numero(riga[2]));
    }

    @Override
    public List<AvvisoAnnullamento> pagina(UUID destinatarioId, List<ParolaCercata> parole, FiltroAnnullamenti filtro,
            Paginazione pagina) {
        Condizioni condizioni = new Condizioni(destinatarioId, parole);
        String voce = filtro == null ? "" : " and " + switch (filtro) {
            case DA_LEGGERE -> DA_LEGGERE;
            case APPUNTAMENTO_PERSO -> APPUNTAMENTO_PERSO;
        };
        return condizioni.parametri(entityManager.createQuery(QueryHql.componi(
                        "select a from AvvisoOperativoJpa a where ", condizioni.clausola(), voce,
                        " order by a.registratoIl desc, a.id desc"), AvvisoOperativoJpa.class))
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList().stream().map(AvvisoOperativoJpa::aAnnullamento).toList();
    }

    private static long numero(Object valore) {
        return ((Number) valore).longValue();
    }

    /** Perimetro dell'account e parole cercate; i nomi dei parametri sono scritti qui, i valori arrivano a parte. */
    private static final class Condizioni {
        private final StringBuilder clausola = new StringBuilder("a.destinatarioId = :destinatario and a.tipo = :tipo");
        private final Map<String, Object> valori = new HashMap<>();

        Condizioni(UUID destinatarioId, List<ParolaCercata> parole) {
            valori.put("destinatario", destinatarioId);
            valori.put("tipo", TipoAvviso.RICHIESTA_ANNULLATA.name());
            for (int indice = 0; indice < parole.size(); indice++) {
                ParolaCercata parola = parole.get(indice);
                List<String> alternative = new ArrayList<>();
                alternative.add(RicercaTestuale.contiene("a.nomeMisura", "misura" + indice));
                valori.put("misura" + indice, RicercaTestuale.modello(parola.parola()));
                aggiungi(alternative, "a.comuneCodice in :comuni" + indice, "comuni" + indice, parola.comuni());
                aggiungi(alternative, "a.titolareId in :opt" + indice, "opt" + indice, parola.opt());
                aggiungi(alternative, "a.tipoDestinatario in :destinatari" + indice, "destinatari" + indice,
                        parola.destinatari());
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

        private void aggiungi(List<String> alternative, String condizione, String nome, Set<?> ammessi) {
            if (!ammessi.isEmpty()) {
                alternative.add(condizione);
                valori.put(nome, ammessi);
            }
        }
    }
}
