package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.shared.QueryHql;
import it.unina.picus.shared.RicercaTestuale;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Adattatore di lettura: restituisce DTO senza esporre le entità JPA. */
@Repository
@Transactional(readOnly = true)
public class ConsultazioneCatalogoJpa implements ConsultazioneCatalogoApi {
    private final EntityManager entityManager;

    public ConsultazioneCatalogoJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<Misura> elencoMisureAttive() {
        return entityManager.createQuery(
                "select m from MisuraJpa m where m.attiva = true order by m.codice", MisuraJpa.class)
                .getResultList().stream().map(MisuraJpa::aDto).toList();
    }

    @Override
    public Optional<Misura> cercaMisura(long misuraId) {
        return Optional.ofNullable(entityManager.find(MisuraJpa.class, misuraId)).map(MisuraJpa::aDto);
    }

    @Override
    public List<Comune> elencoComuni() {
        return entityManager.createQuery(
                "select c from ComuneJpa c order by lower(c.nome), c.siglaProvincia, c.codice", ComuneJpa.class)
                .getResultList().stream().map(ComuneJpa::aDto).toList();
    }

    @Override
    public Optional<Comune> cercaComune(String codice) {
        if (codice == null || codice.isBlank()) {
            return Optional.empty();
        }
        String pulito = codice.strip();
        ComuneJpa diretto = entityManager.find(ComuneJpa.class, pulito);
        if (diretto != null) {
            return Optional.of(diretto.aDto());
        }
        if (pulito.length() == 6 && pulito.chars().allMatch(Character::isDigit)) {
            return entityManager.createQuery(
                    "select c from ComuneJpa c where c.codiceIstat = :codiceIstat", ComuneJpa.class)
                    .setParameter("codiceIstat", pulito)
                    .getResultStream()
                    .findFirst()
                    .map(ComuneJpa::aDto);
        }
        return Optional.empty();
    }

    @Override
    public Set<Long> cercaMisurePerNome(String parola) {
        return new LinkedHashSet<>(entityManager.createQuery(
                QueryHql.componi("select m.id from MisuraJpa m where ",
                        RicercaTestuale.contiene("m.nome", "modello")), Long.class)
                .setParameter("modello", RicercaTestuale.modello(parola))
                .getResultList());
    }

    @Override
    public Set<String> cercaComuniPerNome(String parola) {
        return new LinkedHashSet<>(entityManager.createQuery(
                QueryHql.componi("select c.codice from ComuneJpa c where ",
                        RicercaTestuale.contiene("c.nome", "modello")), String.class)
                .setParameter("modello", RicercaTestuale.modello(parola))
                .getResultList());
    }

    @Override
    public Map<Long, Misura> cercaMisure(Collection<Long> misuraIds) {
        Set<Long> ids = misuraIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return entityManager.createQuery("select m from MisuraJpa m where m.id in :ids", MisuraJpa.class)
                .setParameter("ids", ids)
                .getResultList().stream().map(MisuraJpa::aDto)
                .collect(Collectors.toUnmodifiableMap(Misura::id, misura -> misura));
    }

    @Override
    public Map<String, Comune> cercaComuni(Collection<String> codici) {
        Set<String> richiesti = codici.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (richiesti.isEmpty()) {
            return Map.of();
        }
        Map<String, Comune> trovati = new HashMap<>();
        entityManager.createQuery("select c from ComuneJpa c where c.codice in :codici", ComuneJpa.class)
                .setParameter("codici", richiesti)
                .getResultList().stream().map(ComuneJpa::aDto)
                .forEach(comune -> trovati.put(comune.codice(), comune));
        // I codici non canonici (spazi, codice ISTAT) seguono la stessa risoluzione della ricerca singola.
        for (String codice : new HashSet<>(richiesti)) {
            if (!trovati.containsKey(codice)) {
                cercaComune(codice).ifPresent(comune -> trovati.put(codice, comune));
            }
        }
        return trovati;
    }
}
