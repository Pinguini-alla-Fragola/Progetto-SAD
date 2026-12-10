package it.unina.picus.monitoraggio.interno.esportazione;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.Livello;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaContratto;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.OreTipologia;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.shared.MappaCompleta;

/**
 * File Excel del monitoraggio sui modelli del committente. La scheda dell'operatore usa il modello «Scheda operatore»
 * così com'è, con una X sulle caselle scelte; quella dell'OPT lo stesso modello senza dati personali, inquadramento,
 * ore, costo e firma; i totali del trimestre hanno una colonna per gli operatori, una per le OPT e il totale.
 */
@Component
public class FileExcelMonitoraggio {

    private static final String CARTELLA = "/modelli/monitoraggio/";
    private static final String X = "X";
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final int RIGA_TRIMESTRE_OPERATORE = 48;
    private static final Map<TipologiaOperatore, Integer> RIGHE_TIPOLOGIA = MappaCompleta.di(TipologiaOperatore.class,
            Map.of(TipologiaOperatore.ASSISTENTE_SOCIALE, 12,
                    TipologiaOperatore.PSICOLOGO, 14,
                    TipologiaOperatore.MEDIATORE_SOCIO_CULTURALE, 16));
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
    private static final Map<TipologiaOperatore, Integer> RIGHE_TIPOLOGIA_TOTALI = MappaCompleta.di(
            TipologiaOperatore.class,
            Map.of(TipologiaOperatore.ASSISTENTE_SOCIALE, 46,
                    TipologiaOperatore.PSICOLOGO, 47,
                    TipologiaOperatore.MEDIATORE_SOCIO_CULTURALE, 48));
    private static final int RIGA_TOTALE_TIPOLOGIE = 49;

    private final ModelloXlsx operatore = ModelloXlsx.carica(CARTELLA + "scheda-operatore.xlsx");
    private final ModelloXlsx opt = ModelloXlsx.carica(CARTELLA + "conteggi-opt.xlsx");
    private final ModelloXlsx totali = ModelloXlsx.carica(CARTELLA + "totali-trimestre.xlsx");

    /**
     * @param scheda scheda di un operatore
     * @return la scheda compilata sul modello del committente
     */
    public byte[] schedaOperatore(Scheda scheda) {
        Anagrafica anagrafica = scheda.anagrafica();
        Inquadramento inquadramento = scheda.dati().inquadramento();
        ModelloXlsx.Compilazione file = operatore.compila()
                .testo("B3", anagrafica.nome())
                .testo("B4", anagrafica.cognome())
                .testo("B5", inquadramento.luogoNascita())
                .testo("B6", DATA.format(inquadramento.dataNascita()))
                .testo("B7", anagrafica.codiceFiscale())
                .testo("B" + RIGHE_TIPOLOGIA.get(inquadramento.tipologia()), X)
                .testo("B" + RIGHE_CONTRATTO.get(inquadramento.contratto()), X)
                .numero("B43", inquadramento.costoOrario())
                .numero("B45", scheda.dati().ore(), conDecimali(scheda.dati().ore()) ? STILE_ORE_DECIMALI : null)
                .testo("B" + RIGA_TRIMESTRE_OPERATORE, scheda.sintesi().trimestre().mesiDelModello());
        if (inquadramento.livello() != null) {
            file.testo("B" + RIGHE_LIVELLO.get(inquadramento.livello()), X);
        }
        BloccoAttivita.scrivi(file, "B", RIGA_TRIMESTRE_OPERATORE, voce -> voce.di(scheda.dati().attivita()));
        return file.file();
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
        ModelloXlsx.Compilazione file = totali.compila()
                .testo("B3", trimestre.mesiDelModello())
                .numero("B" + RIGA_SCHEDE_TOTALI, operatori.schede())
                .numero("C" + RIGA_SCHEDE_TOTALI, dalleOpt.schede())
                .numero("D" + RIGA_SCHEDE_TOTALI, operatori.schede() + dalleOpt.schede());
        BloccoAttivita.scrivi(file, "B", RIGA_TRIMESTRE_TOTALI, operatori::di);
        BloccoAttivita.scrivi(file, "C", RIGA_TRIMESTRE_TOTALI, dalleOpt::di);
        BloccoAttivita.scrivi(file, "D", RIGA_TRIMESTRE_TOTALI, voce -> operatori.di(voce) + dalleOpt.di(voce));
        scriviTipologie(file, somme);
        return file.file();
    }

    private static void scriviTipologie(ModelloXlsx.Compilazione file, TotaliTrimestre somme) {
        Map<TipologiaOperatore, OreTipologia> perTipologia = new EnumMap<>(TipologiaOperatore.class);
        somme.perTipologia().forEach(riga -> perTipologia.put(riga.tipologia(), riga));
        long schede = 0;
        BigDecimal ore = BigDecimal.ZERO;
        BigDecimal costo = BigDecimal.ZERO;
        for (TipologiaOperatore tipologia : TipologiaOperatore.values()) {
            OreTipologia riga = perTipologia.getOrDefault(tipologia,
                    new OreTipologia(tipologia, 0, BigDecimal.ZERO, BigDecimal.ZERO));
            int numero = RIGHE_TIPOLOGIA_TOTALI.get(tipologia);
            file.numero("B" + numero, riga.schede()).numero("C" + numero, riga.ore()).numero("D" + numero, riga.costo());
            schede += riga.schede();
            ore = ore.add(riga.ore());
            costo = costo.add(riga.costo());
        }
        file.numero("B" + RIGA_TOTALE_TIPOLOGIE, schede)
                .numero("C" + RIGA_TOTALE_TIPOLOGIE, ore)
                .numero("D" + RIGA_TOTALE_TIPOLOGIE, costo);
    }

    private static boolean conDecimali(BigDecimal numero) {
        return numero.stripTrailingZeros().scale() > 0;
    }
}
