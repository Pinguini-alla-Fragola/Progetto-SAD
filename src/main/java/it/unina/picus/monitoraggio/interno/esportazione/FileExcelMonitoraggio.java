package it.unina.picus.monitoraggio.interno.esportazione;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.Livello;
import it.unina.picus.monitoraggio.interno.dominio.OreFigura;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaContratto;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Complessive;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.TotaleFigura;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.shared.MappaCompleta;

/**
 * File Excel del monitoraggio sui modelli del committente. La scheda dell'operatore usa il modello «Scheda operatore»
 * con una X sulle caselle scelte; quella dell'OPT lo stesso modello senza dati personali, inquadramento, ore, costo e
 * firma; i totali del trimestre hanno una colonna per gli operatori, una per le OPT e il totale. Le figure
 * professionali sono quelle dell'elenco del Banco, nel suo ordine, al posto delle tre del modello: nella scheda ogni
 * figura dichiarata ha la X e, accanto, le sue ore; nei totali ogni figura ha una riga prima del totale.
 */
@Component
public class FileExcelMonitoraggio {

    private static final String CARTELLA = "/modelli/monitoraggio/";
    private static final String X = "X";
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final Locale ITALIANO = Locale.ITALIAN;

    private static final int RIGA_TRIMESTRE_OPERATORE = 48;
    /** Le figure del modello: una riga con la casella e una vuota, tre volte dalla riga 12. */
    private static final int PRIMA_FIGURA = 12;
    private static final int RIGHE_PER_FIGURA = 2;
    private static final int FIGURE_NEL_MODELLO = 3;
    private static final int RIGA_COSTO_ORARIO = 43;
    private static final int RIGA_ORE = 45;
    private static final Map<TipologiaContratto, Integer> RIGHE_CONTRATTO = MappaCompleta.di(TipologiaContratto.class,
            Map.of(TipologiaContratto.FULL_TIME_INDETERMINATO, 22,
                    TipologiaContratto.PART_TIME_INDETERMINATO, 23,
                    TipologiaContratto.FULL_TIME_DETERMINATO, 24,
                    TipologiaContratto.PART_TIME_DETERMINATO, 25,
                    TipologiaContratto.CO_CO_CO, 26,
                    TipologiaContratto.PRESTAZIONE_OPERA, 27,
                    TipologiaContratto.PRESTAZIONE_OCCASIONALE, 28));
    private static final Map<Livello, Integer> RIGHE_LIVELLO = MappaCompleta.di(Livello.class,
            Map.of(Livello.C3, 34, Livello.D1, 35, Livello.D2, 36, Livello.D3, 37, Livello.E1, 38, Livello.E2, 39));
    /** Stile del modello per le ore con decimali: quello della cella, con due decimali invece di nessuno. */
    private static final int STILE_ORE_DECIMALI = 21;

    private static final int RIGA_TRIMESTRE_OPT = 6;

    private static final int RIGA_TRIMESTRE_TOTALI = 5;
    private static final int RIGA_SCHEDE_TOTALI = 6;
    /** Le figure del modello dei totali: una riga ciascuna, tre volte dalla riga 46, poi il totale. */
    private static final int PRIMA_FIGURA_TOTALI = 46;
    private static final int RIGA_TOTALE_FIGURE = 49;

    private final ModelloXlsx operatore = ModelloXlsx.carica(CARTELLA + "scheda-operatore.xlsx");
    private final ModelloXlsx opt = ModelloXlsx.carica(CARTELLA + "conteggi-opt.xlsx");
    private final ModelloXlsx totali = ModelloXlsx.carica(CARTELLA + "totali-trimestre.xlsx");

    /**
     * @param scheda scheda di un operatore
     * @param figure figure da elencare, nell'ordine dell'elenco del Banco: le attive e quelle che la scheda dichiara
     * @return la scheda compilata sul modello del committente
     */
    public byte[] schedaOperatore(Scheda scheda, List<FiguraProfessionale> figure) {
        Anagrafica anagrafica = scheda.anagrafica();
        Inquadramento inquadramento = scheda.dati().inquadramento();
        ModelloXlsx.Compilazione file = operatore.compila()
                .ripeti(PRIMA_FIGURA, RIGHE_PER_FIGURA, FIGURE_NEL_MODELLO, figure.size(), "C")
                .testo("B3", anagrafica.nome())
                .testo("B4", anagrafica.cognome())
                .testo("B5", inquadramento.luogoNascita())
                .testo("B6", DATA.format(inquadramento.dataNascita()))
                .testo("B7", anagrafica.codiceFiscale());
        scriviFigure(file, figure, scheda.dati().figure());
        int trimestre = file.riga(RIGA_TRIMESTRE_OPERATORE);
        BigDecimal ore = scheda.dati().ore();
        file.testo("B" + file.riga(RIGHE_CONTRATTO.get(inquadramento.contratto())), X)
                .numero("B" + file.riga(RIGA_COSTO_ORARIO), inquadramento.costoOrario())
                .numero("B" + file.riga(RIGA_ORE), ore, conDecimali(ore) ? STILE_ORE_DECIMALI : null)
                .testo("B" + trimestre, scheda.sintesi().trimestre().mesiDelModello());
        if (inquadramento.livello() != null) {
            file.testo("B" + file.riga(RIGHE_LIVELLO.get(inquadramento.livello())), X);
        }
        BloccoAttivita.scrivi(file, "B", trimestre, voce -> voce.di(scheda.dati().attivita()));
        return file.file();
    }

    /** Ogni figura con il suo nome; quelle dichiarate con la X e, accanto, le ore. */
    private static void scriviFigure(ModelloXlsx.Compilazione file, List<FiguraProfessionale> figure,
            List<OreFigura> dichiarate) {
        Map<UUID, BigDecimal> perFigura = dichiarate.stream()
                .collect(Collectors.toMap(OreFigura::figura, OreFigura::ore));
        for (int indice = 0; indice < figure.size(); indice++) {
            FiguraProfessionale figura = figure.get(indice);
            int riga = file.rigaDellaVoce(indice);
            BigDecimal ore = perFigura.get(figura.id());
            file.testo("A" + riga, figura.nome().toUpperCase(ITALIANO))
                    .testo("B" + riga, ore == null ? null : X)
                    .testo("C" + riga, ore == null ? null : testoOre(ore));
        }
    }

    /** Le ore come le legge una persona, con la virgola dei decimali: «1 ora», «36 ore», «12,5 ore». */
    static String testoOre(BigDecimal ore) {
        if (ore.compareTo(BigDecimal.ONE) == 0) {
            return "1 ora";
        }
        DecimalFormat formato = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(ITALIANO));
        return formato.format(ore) + " ore";
    }

    /**
     * @param scheda scheda di un'OPT
     * @param denominazione nome dell'OPT
     * @param codiceStruttura codice della struttura; {@code null} se non registrato
     * @return la scheda compilata sul modello delle OPT
     */
    public byte[] schedaOpt(Scheda scheda, String denominazione, String codiceStruttura) {
        ModelloXlsx.Compilazione file = opt.compila()
                .testo("B3", denominazione)
                .testo("B4", codiceStruttura)
                .testo("B" + RIGA_TRIMESTRE_OPT, scheda.sintesi().trimestre().mesiDelModello());
        BloccoAttivita.scrivi(file, "B", RIGA_TRIMESTRE_OPT, voce -> voce.di(scheda.dati().attivita()));
        return file.file();
    }

    /**
     * @param trimestre trimestre dei totali
     * @param somme somme del trimestre
     * @return i totali compilati sul modello dei totali
     */
    public byte[] totali(Trimestre trimestre, TotaliTrimestre somme) {
        Somme operatori = somme.perTipo().get(TipoScheda.OPERATORE);
        Somme dalleOpt = somme.perTipo().get(TipoScheda.OPT);
        // Almeno una riga: senza figure il totale sommerebbe la riga dell'intestazione.
        ModelloXlsx.Compilazione file = totali.compila()
                .ripeti(PRIMA_FIGURA_TOTALI, 1, FIGURE_NEL_MODELLO, Math.max(somme.perFigura().size(), 1))
                .testo("B3", trimestre.mesiDelModello())
                .numero("B" + RIGA_SCHEDE_TOTALI, operatori.schede())
                .numero("C" + RIGA_SCHEDE_TOTALI, dalleOpt.schede())
                .numero("D" + RIGA_SCHEDE_TOTALI, operatori.schede() + dalleOpt.schede());
        BloccoAttivita.scrivi(file, "B", RIGA_TRIMESTRE_TOTALI, operatori::di);
        BloccoAttivita.scrivi(file, "C", RIGA_TRIMESTRE_TOTALI, dalleOpt::di);
        BloccoAttivita.scrivi(file, "D", RIGA_TRIMESTRE_TOTALI, voce -> operatori.di(voce) + dalleOpt.di(voce));
        scriviFigure(file, somme);
        return file.file();
    }

    /**
     * Una riga per figura e il totale: ore e costo sono le somme delle righe, mentre le schede sono quelle degli
     * operatori, perché una scheda con due figure conta in due righe ma è una scheda sola.
     */
    private static void scriviFigure(ModelloXlsx.Compilazione file, TotaliTrimestre somme) {
        List<TotaleFigura> figure = somme.perFigura();
        if (figure.isEmpty()) {
            file.testo("A" + file.rigaDellaVoce(0), null);
        }
        for (int indice = 0; indice < figure.size(); indice++) {
            TotaleFigura figura = figure.get(indice);
            int riga = file.rigaDellaVoce(indice);
            file.testo("A" + riga, figura.nome().toUpperCase(ITALIANO))
                    .numero("B" + riga, figura.schede())
                    .numero("C" + riga, figura.ore())
                    .numero("D" + riga, figura.costo());
        }
        Complessive complessive = somme.complessive();
        int totale = file.riga(RIGA_TOTALE_FIGURE);
        int ultima = PRIMA_FIGURA_TOTALI + Math.max(figure.size(), 1) - 1;
        file.formula("B" + totale, "B" + RIGA_SCHEDE_TOTALI, complessive.schede())
                .formula("C" + totale, "SUM(C" + PRIMA_FIGURA_TOTALI + ":C" + ultima + ")", complessive.ore())
                .formula("D" + totale, "SUM(D" + PRIMA_FIGURA_TOTALI + ":D" + ultima + ")", complessive.costo());
    }

    private static boolean conDecimali(BigDecimal numero) {
        return numero.stripTrailingZeros().scale() > 0;
    }
}
