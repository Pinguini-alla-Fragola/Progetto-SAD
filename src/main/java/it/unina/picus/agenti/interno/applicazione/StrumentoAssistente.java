package it.unina.picus.agenti.interno.applicazione;

import java.util.Map;
import java.util.Set;

import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Uno strumento che un assistente AI può chiamare. Ogni strumento usa solo le API degli altri moduli, con l'identità
 * della chiamata: vede quello che l'utente vede in PICUS, mai di più. Non restituisce dati personali degli utenti né
 * testi liberi: solo stati, date, conteggi e nomi di enti.
 */
public interface StrumentoAssistente {

    /** @return nome dello strumento, in minuscolo con trattini bassi */
    String nome();

    /** @return titolo breve, per le persone */
    String titolo();

    /** @return descrizione per il modello: cosa fa, quando usarlo, cosa restituisce */
    String descrizione();

    /** @return schema JSON degli argomenti, un oggetto */
    Map<String, Object> schemaArgomenti();

    /** @return ambito richiesto: lettura o azioni */
    Ambito ambito();

    /** @return ruoli che possono usarlo */
    Set<RuoloUtente> ruoli();

    /**
     * Esegue lo strumento.
     *
     * @param chiamata chi chiama
     * @param argomenti argomenti della chiamata
     * @return risultato strutturato, un record o una mappa serializzabili in JSON
     * @throws StrumentoNonEseguibileException con un messaggio da mostrare al modello
     */
    Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti);
}
