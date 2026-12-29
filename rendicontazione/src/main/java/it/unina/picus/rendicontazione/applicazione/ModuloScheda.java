package it.unina.picus.rendicontazione.applicazione;

import java.util.List;

import it.unina.picus.rendicontazione.dominio.Anagrafica;
import it.unina.picus.rendicontazione.dominio.FiguraProfessionale;
import it.unina.picus.rendicontazione.dominio.Inquadramento;
import it.unina.picus.rendicontazione.dominio.Scheda;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/**
 * Quello che serve per compilare la scheda di un trimestre.
 *
 * @param tipo scheda dell'operatore o dell'OPT
 * @param trimestre trimestre della scheda
 * @param anagrafica nome, cognome e codice fiscale dell'operatore come li registra il Banco; {@code null} per le OPT.
 *        Il codice fiscale è {@code null} se il Banco non l'ha registrato: senza, la scheda non si invia. È
 *        {@code null} anche se Utenze non risponde
 * @param anagraficaDisponibile se Utenze ha dato l'anagrafica; sempre vero per le OPT
 * @param inquadramento inquadramento della scheda del trimestre o, se non c'è, dell'ultima inviata, da proporre nel
 *        modulo; {@code null} per le OPT e per il primo invio
 * @param figure figure professionali che l'operatore può aggiungere, nell'ordine dell'elenco del Banco: le attive e,
 *        se la scheda è già inviata, quelle che dichiara anche se disattivate; vuote per le OPT
 * @param inviata scheda già inviata per il trimestre; {@code null} se manca
 * @param rettifica se le schede inviate si possono rettificare ora
 * @param ultimoConcluso trimestre concluso più recente, il solo che si invia per la prima volta fuori dalle rettifiche
 * @param inviati trimestri di cui l'account ha già inviato la scheda, dal più recente: si riaprono per leggerli e,
 *        nella finestra delle rettifiche, per correggerli
 */
public record ModuloScheda(TipoScheda tipo, Trimestre trimestre, Anagrafica anagrafica,
        boolean anagraficaDisponibile, Inquadramento inquadramento, List<FiguraProfessionale> figure,
        Scheda inviata, DisponibilitaRettifica rettifica, Trimestre ultimoConcluso, List<Trimestre> inviati) {

    /**
     * @param tipo scheda dell'operatore o dell'OPT
     * @param trimestre trimestre della scheda
     * @param anagrafica anagrafica dell'operatore; {@code null} per le OPT
     * @param anagraficaDisponibile se Utenze ha dato l'anagrafica
     * @param inquadramento inquadramento da proporre; {@code null} per le OPT e per il primo invio
     * @param figure figure professionali che l'operatore può aggiungere
     * @param inviata scheda già inviata per il trimestre; {@code null} se manca
     * @param rettifica se le schede inviate si possono rettificare ora
     * @param ultimoConcluso trimestre concluso più recente
     * @param inviati trimestri già inviati dall'account
     */
    public ModuloScheda {
        figure = List.copyOf(figure);
        inviati = List.copyOf(inviati);
    }

    /**
     * @param letta anagrafica data da Utenze; {@code null} se non risponde
     * @return lo stesso modulo con l'anagrafica dell'operatore
     */
    ModuloScheda conAnagrafica(Anagrafica letta) {
        return new ModuloScheda(tipo, trimestre, letta, letta != null, inquadramento, figure, inviata, rettifica,
                ultimoConcluso, inviati);
    }
}
