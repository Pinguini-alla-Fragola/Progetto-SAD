package it.unina.picus.monitoraggio.interno.persistenza;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Repository;

import it.unina.picus.monitoraggio.interno.dominio.CatalogoFigure;
import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;
import it.unina.picus.monitoraggio.interno.dominio.FigureProfessionali;

/**
 * Elenco delle figure professionali in {@code monitoraggio_figure}, con la revisione nella riga unica di
 * {@code monitoraggio_elenco_figure} (V89). I vincoli unici su nome e posizione si verificano al commit: un salvataggio
 * può scambiare due nomi o due posizioni.
 */
@Repository
class CatalogoFigureJpa implements CatalogoFigure {

    /** Ordine dell'elenco: la posizione decisa dal Banco. */
    static final String IN_ORDINE = "select f from FiguraJpa f order by f.posizione, f.nome";

    private final EntityManager entita;

    CatalogoFigureJpa(EntityManager entita) {
        this.entita = entita;
    }

    @Override
    public FigureProfessionali figure() {
        return leggi(elenco(LockModeType.NONE));
    }

    @Override
    public FigureProfessionali bloccaPerScheda() {
        return leggi(elenco(LockModeType.PESSIMISTIC_READ));
    }

    @Override
    public FigureProfessionali bloccaInScrittura() {
        return leggi(elenco(LockModeType.PESSIMISTIC_WRITE));
    }

    @Override
    public Map<UUID, Long> schedePerFigura() {
        return entita.createQuery("select v.figuraId, count(v) from OreFiguraJpa v group by v.figuraId", Object[].class)
                .getResultStream()
                .collect(Collectors.toMap(riga -> (UUID) riga[0], riga -> ((Number) riga[1]).longValue()));
    }

    @Override
    public FigureProfessionali salva(List<FiguraProfessionale> figure) {
        ElencoFigureJpa elenco = elenco(LockModeType.PESSIMISTIC_WRITE);
        Map<UUID, FiguraJpa> salvate = salvate().stream().collect(Collectors.toMap(FiguraJpa::id, figura -> figura));
        Set<UUID> rimaste = new HashSet<>();
        for (int indice = 0; indice < figure.size(); indice++) {
            FiguraProfessionale figura = figure.get(indice);
            rimaste.add(figura.id());
            FiguraJpa salvata = salvate.get(figura.id());
            if (salvata == null) {
                entita.persist(new FiguraJpa(figura, indice + 1));
            } else {
                salvata.aggiorna(figura, indice + 1);
            }
        }
        salvate.values().stream().filter(salvata -> !rimaste.contains(salvata.id())).forEach(entita::remove);
        elenco.avanza();
        entita.flush();
        return leggi(elenco);
    }

    private ElencoFigureJpa elenco(LockModeType blocco) {
        ElencoFigureJpa elenco = entita.find(ElencoFigureJpa.class, ElencoFigureJpa.UNICO, blocco);
        if (elenco == null) {
            throw new IllegalStateException("Elenco delle figure professionali assente");
        }
        return elenco;
    }

    private List<FiguraJpa> salvate() {
        return entita.createQuery(IN_ORDINE, FiguraJpa.class).getResultList();
    }

    private FigureProfessionali leggi(ElencoFigureJpa elenco) {
        return new FigureProfessionali(salvate().stream().map(FiguraJpa::aFigura).toList(), elenco.revisione());
    }
}
