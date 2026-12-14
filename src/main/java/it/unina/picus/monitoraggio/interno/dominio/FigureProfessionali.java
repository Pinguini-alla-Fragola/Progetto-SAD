package it.unina.picus.monitoraggio.interno.dominio;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Elenco delle figure professionali come lo salva il Banco, nell'ordine in cui compaiono nella scheda e nei file.
 *
 * @param figure figure, attive e disattivate, in ordine
 * @param revisione revisione dell'elenco, che fa rifiutare il salvataggio di chi ha letto un elenco nel frattempo
 *        cambiato
 */
public record FigureProfessionali(List<FiguraProfessionale> figure, long revisione) {

    /**
     * @param figure figure in ordine
     * @param revisione revisione dell'elenco
     */
    public FigureProfessionali {
        figure = List.copyOf(figure);
    }

    /** {@return le figure che gli operatori possono scegliere, in ordine} */
    public List<FiguraProfessionale> attive() {
        return figure.stream().filter(FiguraProfessionale::attiva).toList();
    }

    /**
     * Le figure di una scheda: quelle che l'operatore può scegliere e quelle che la scheda dichiara già, anche se il
     * Banco le ha disattivate dopo. Sono le figure del modulo, di una rettifica e del file Excel della scheda.
     *
     * @param dati dati in vigore della scheda; {@code null} se la scheda non è ancora inviata
     * @return le figure attive e quelle dichiarate, in ordine
     */
    public List<FiguraProfessionale> perScheda(DatiScheda dati) {
        Set<UUID> dichiarate = dati == null ? Set.of()
                : dati.figure().stream().map(OreFigura::figura).collect(Collectors.toSet());
        return figure.stream().filter(figura -> figura.attiva() || dichiarate.contains(figura.id())).toList();
    }

    /**
     * @param id identificativo cercato
     * @return la figura, se è nell'elenco
     */
    public Optional<FiguraProfessionale> cerca(UUID id) {
        return figure.stream().filter(figura -> figura.id().equals(id)).findFirst();
    }
}
