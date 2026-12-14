package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;

/**
 * Lettura delle comunicazioni inviate dal Banco, una riga per comunicazione: quanti destinatari hanno confermato la
 * lettura e quanti l'hanno aperta dal pulsante dell'email di avviso. Sono solo totali: chi ha aperto dall'email non
 * si vede da nessuna parte.
 */
public interface RiepilogoLettura {

    /**
     * Legge una pagina di righe, già filtrata e ordinata dal database.
     *
     * @param filtro ricerca, filtri e ordine
     * @param paginazione pagina chiesta
     * @return la pagina, con il totale delle righe che rispettano il filtro
     */
    Pagina<RigaLettura> leggi(FiltroLettura filtro, Paginazione paginazione);

    /**
     * Conta le comunicazioni di ciascun genere che rispettano il filtro, senza guardare il suo genere: servono ai
     * numeri accanto ai filtri per tipo.
     *
     * @param filtro ricerca e filtri; il genere non conta
     * @return comunicazioni e promemoria
     */
    ConteggiGenere perGenere(FiltroLettura filtro);

    /**
     * Mesi in cui il Banco ha inviato almeno una comunicazione, nell'ora di Roma, dal più recente.
     *
     * @return i mesi da proporre nel filtro
     */
    List<YearMonth> mesi();

    /**
     * Ricerca e filtri della lettura.
     *
     * @param testo parole da cercare in oggetto e testo; vuoto per non filtrare
     * @param mese mese d'invio nell'ora di Roma; {@code null} per tutti
     * @param destinatari tipo di destinatari; {@code null} per tutti
     * @param genere comunicazioni o promemoria; {@code null} per tutti
     * @param ordine ordine delle righe
     */
    record FiltroLettura(String testo, YearMonth mese, TipoDestinatari destinatari, GenereComunicazione genere,
            OrdineLettura ordine) {

        public FiltroLettura {
            Objects.requireNonNull(testo, "testo");
            Objects.requireNonNull(ordine, "ordine");
        }
    }

    /** Ordine delle righe; a parità vale la comunicazione più recente. */
    enum OrdineLettura {
        /** Dalla più recente. */
        RECENTI,
        /** Dalla percentuale di conferme più bassa. */
        MENO_LETTE,
        /** Dalla percentuale di aperture dall'email più bassa; le comunicazioni senza email misurabili in fondo. */
        MENO_APERTE_EMAIL
    }

    /**
     * Una comunicazione inviata, con i suoi totali.
     *
     * @param id comunicazione
     * @param titolo oggetto, se indicato
     * @param genere comunicazione o promemoria
     * @param inviataIl istante dell'invio
     * @param destinatari tipo di destinatari
     * @param persone account destinatari
     * @param confermate destinatari che hanno confermato la lettura
     * @param emailConsegnate destinatari che hanno ricevuto almeno un'email con il pulsante misurabile; le email
     *            spedite prima del conteggio dei clic non contano
     * @param emailAperte destinatari che hanno aperto la comunicazione dal pulsante dell'email, una volta ciascuno
     */
    record RigaLettura(UUID id, String titolo, GenereComunicazione genere, Instant inviataIl,
            TipoDestinatari destinatari, int persone, int confermate, int emailConsegnate, int emailAperte) {}

    /**
     * Comunicazioni per genere.
     *
     * @param comunicazioni comunicazioni
     * @param promemoria promemoria
     */
    record ConteggiGenere(long comunicazioni, long promemoria) {}
}
