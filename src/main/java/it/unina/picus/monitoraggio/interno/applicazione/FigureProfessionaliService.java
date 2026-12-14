package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.interno.dominio.CatalogoFigure;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;
import it.unina.picus.monitoraggio.interno.dominio.FigureProfessionali;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.RegoleFigure;
import it.unina.picus.monitoraggio.interno.dominio.RegoleFigure.FiguraRicevuta;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Elenco delle figure professionali che il Banco decide nelle impostazioni e che gli operatori dichiarano nella scheda.
 * Il Banco lo salva tutto insieme, con la revisione letta: aggiungere, rinominare, disattivare ed eliminare sono
 * tutti un nuovo elenco.
 */
@Service
public class FigureProfessionaliService {

    private final CatalogoFigure catalogo;
    private final SegnaliMonitoraggio segnali;

    FigureProfessionaliService(CatalogoFigure catalogo, SegnaliMonitoraggio segnali) {
        this.catalogo = catalogo;
        this.segnali = segnali;
    }

    /**
     * @param attore identità verificata del Banco
     * @return l'elenco in vigore, con le schede che dichiarano ogni figura e la revisione
     * @throws SecurityException se l'attore non è il Banco
     */
    @Transactional(readOnly = true)
    public StatoFigure leggi(IdentitaAutenticata attore) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        return StatoFigure.di(catalogo.figure(), catalogo.schedePerFigura());
    }

    /**
     * Salva il nuovo elenco soltanto se la revisione attesa è quella registrata. L'elenco resta bloccato fino al
     * commit: le schede in corso di salvataggio finiscono prima, così una figura appena dichiarata non si elimina.
     *
     * @param attore identità verificata del Banco
     * @param ricevute elenco inviato, nell'ordine voluto
     * @param versioneAttesa revisione letta dal client
     * @return l'elenco salvato con la nuova revisione
     * @throws SecurityException se l'attore non è il Banco
     * @throws ConflittoMonitoraggioException se la revisione manca o è superata, oppure se l'elenco toglie una figura
     *         che una scheda dichiara
     * @throws DatiSchedaNonValidiException se l'elenco non rispetta le regole
     */
    @Transactional
    public StatoFigure aggiorna(IdentitaAutenticata attore, List<FiguraRicevuta> ricevute, Long versioneAttesa) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        long attesa = revisioneAttesa(versioneAttesa);
        FigureProfessionali attuali = catalogo.bloccaInScrittura();
        if (attuali.revisione() != attesa) {
            throw new ConflittoMonitoraggioException("Le figure professionali sono cambiate. Ricaricale e riprova.");
        }
        Map<UUID, Long> usi = catalogo.schedePerFigura();
        List<FiguraProfessionale> figure = RegoleFigure.verifica(ricevute, attuali, usi, UUID::randomUUID);
        StatoFigure stato = StatoFigure.di(catalogo.salva(figure), usi);
        segnali.figure();
        return stato;
    }

    private static long revisioneAttesa(Long attesa) {
        if (attesa == null) {
            throw new ConflittoMonitoraggioException(
                    "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.");
        }
        if (attesa < 0) {
            throw new DatiSchedaNonValidiException("Revisione delle figure non valida.",
                    Map.of("versioneRecord", RegoleRettificheService.REVISIONE_NON_NEGATIVA));
        }
        return attesa;
    }

    /**
     * Elenco delle figure per il Banco, con la revisione da rimandare al salvataggio.
     *
     * @param figure figure in ordine, ognuna con le schede che la dichiarano
     * @param versioneRecord revisione dell'elenco
     */
    public record StatoFigure(List<FiguraInUso> figure, long versioneRecord) {

        /**
         * @param figure figure in ordine
         * @param versioneRecord revisione dell'elenco
         */
        public StatoFigure {
            figure = List.copyOf(figure);
        }

        static StatoFigure di(FigureProfessionali elenco, Map<UUID, Long> usi) {
            return new StatoFigure(elenco.figure().stream()
                    .map(figura -> new FiguraInUso(figura, usi.getOrDefault(figura.id(), 0L)))
                    .toList(), elenco.revisione());
        }
    }

    /**
     * @param figura figura professionale
     * @param schede schede che la dichiarano: se ce n'è almeno una, la figura non si elimina
     */
    public record FiguraInUso(FiguraProfessionale figura, long schede) {}
}
