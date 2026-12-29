package it.unina.picus.agenti.interno.applicazione;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Descrive ed esegue un tipo di azione per conto dell'account che la conferma in PICUS. Esegue con le API dei moduli,
 * le stesse delle pagine, con l'identità della sessione: i controlli sono quelli di sempre.
 */
public interface EsecutoreAzione {

    /** {@return il tipo di azione} */
    TipoAzione tipo();

    /**
     * Descrive l'azione nella pagina di conferma, con i dati che l'account vede in PICUS.
     *
     * @param attore account della sessione, lo stesso che ha collegato l'assistente
     * @param azione azione preparata
     * @return titolo, dati e campi da completare
     */
    DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione);

    /**
     * Esegue l'azione confermata.
     *
     * @param attore account della sessione
     * @param azione azione preparata
     * @param campi valori dei campi della pagina di conferma, solo quelli dichiarati dalla descrizione
     * @return esito da confermare nella stessa transazione, con una frase priva di dati personali
     * @throws CampiAzioneNonValidiException se un campo va corretto: l'azione torna in attesa
     */
    Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi);

    /**
     * Prepara l'esecuzione di un'azione confermata, prima della transazione della conferma. Chi deve attendere un
     * servizio esterno lo fa qui, così l'attesa non tiene occupata una connessione al database.
     *
     * @param attore account della sessione
     * @param azione azione preparata
     * @param campi valori dei campi della pagina di conferma
     * @return esecuzione da avviare nella transazione della conferma, con le stesse regole di {@link #esegui}
     * @throws CampiAzioneNonValidiException se un campo va corretto: l'azione resta in attesa
     */
    default Supplier<Esito> predisponi(IdentitaAutenticata attore, AzionePreparata azione,
            Map<String, String> campi) {
        return () -> esegui(attore, azione, campi);
    }

    /**
     * Risultato che il modulo vuole conservare anche quando l’operazione è stata respinta.
     *
     * @param stato codice HTTP per la conferma
     * @param frase messaggio prestabilito che può leggere anche l’assistente
     */
    record Esito(int stato, String frase) {
        public static Esito eseguita(String frase) {
            return new Esito(200, frase);
        }

        public boolean riuscita() {
            return stato == 200;
        }
    }

    /**
     * Azione come la mostra la pagina di conferma.
     *
     * @param titolo domanda a cui l'utente risponde confermando, per esempio «Prendere in carico la richiesta?»
     * @param dati dati dell'azione, in ordine
     * @param pagina pagina di PICUS dove controllare prima di confermare; {@code null} se non c'è
     * @param etichettaPagina testo del link alla pagina
     * @param campi campi che l'utente completa prima di confermare
     * @param nota avvertenza da mostrare sopra i pulsanti; {@code null} se non serve
     */
    record DescrizioneAzione(String titolo, List<Dato> dati, String pagina, String etichettaPagina,
            List<CampoAzione> campi, String nota) {

        public DescrizioneAzione {
            dati = List.copyOf(dati);
            campi = List.copyOf(campi);
        }
    }

    /**
     * Dato mostrato nella pagina di conferma.
     *
     * @param etichetta nome del dato
     * @param valore valore come lo mostra PICUS
     */
    record Dato(String etichetta, String valore) {
    }

    /**
     * Campo che l'utente scrive nella pagina di conferma: i testi liberi non arrivano mai dall'assistente.
     *
     * @param nome nome del campo nel modulo
     * @param etichetta etichetta del campo
     * @param aiuto suggerimento sotto il campo; {@code null} se non serve
     * @param obbligatorio se va scritto per confermare
     * @param massimo lunghezza massima in caratteri
     * @param righe righe dell'area di testo; 1 per una sola riga
     */
    record CampoAzione(String nome, String etichetta, String aiuto, boolean obbligatorio, int massimo, int righe) {
    }
}
