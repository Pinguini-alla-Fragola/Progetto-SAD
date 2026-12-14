package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Map;

import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;

/**
 * Risposta del solo controllo preliminare del Banco. Il report definitivo mantiene il proprio
 * tipo privo di dati anagrafici, anche quando il controllo viene ripetuto alla conferma.
 *
 * @param righe esiti previsti nell'ordine del file
 * @param confronti differenze per numero di riga fisica, solo per OPT esistenti e righe valide
 */
public record AnteprimaImportazioneOpt(List<RisultatoRiga> righe, Map<Long, Confronto> confronti) {

    public AnteprimaImportazioneOpt {
        righe = List.copyOf(righe);
        confronti = Map.copyOf(confronti);
    }

    /** Valore registrato e valore normalizzato del CSV. Per il comune entrambi sono codici canonici. */
    public record Valori(String attuale, String nelFile) {}

    /**
     * Confronto dei dati della OPT identificata dal codice struttura.
     * L'email è presente solo se difforme e non viene mai applicata tramite CSV.
     */
    public record Confronto(String codiceStruttura, Valori nome, Valori comune, Valori email, boolean rimuoveSede) {}
}
