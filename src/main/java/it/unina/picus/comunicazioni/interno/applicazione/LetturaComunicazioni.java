package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura.ConteggiGenere;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura.RigaLettura;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Lettura delle comunicazioni per il Banco, nella Panoramica: conferme di lettura e aperture dal pulsante delle email,
 * comunicazione per comunicazione. Conta anche chi apre una comunicazione dal pulsante della sua email.
 */
public interface LetturaComunicazioni {

    /**
     * Legge una pagina della lettura. Ogni parametro è facoltativo; un valore non ammesso riceve {@code 400} sul suo
     * parametro, come negli altri elenchi.
     *
     * @param attore account della sessione, solo il Banco
     * @param richiesta valori ricevuti dalla pagina
     * @return righe, totale, conteggi per genere e mesi da proporre
     * @throws it.unina.picus.shared.AccessoNegatoException se l'account non è il Banco
     * @throws it.unina.picus.shared.ParametriElencoNonValidiException se un valore non è ammesso
     */
    Lettura leggi(IdentitaAutenticata attore, RichiestaLettura richiesta);

    /**
     * Registra che il destinatario ha aperto la comunicazione dal pulsante dell'email, la prima volta. Un codice che
     * non è dell'account, o un Banco che apre il link, non conta nulla. Non lancia errori: l'apertura della pagina
     * non dipende dal conteggio.
     *
     * @param attore account della sessione
     * @param comunicazioneId comunicazione aperta
     * @param codice codice arrivato con il link dell'email
     */
    void apertaDallEmail(IdentitaAutenticata attore, UUID comunicazioneId, String codice);

    /**
     * Valori come arrivano dalla pagina.
     *
     * @param testo parole da cercare
     * @param mese mese d'invio, per esempio {@code 2026-12}
     * @param destinatari nome del tipo di destinatari
     * @param genere {@code comunicazioni} o {@code promemoria}
     * @param ordine {@code recenti}, {@code meno-lette} o {@code meno-aperte-email}
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     */
    record RichiestaLettura(String testo, String mese, String destinatari, String genere, String ordine,
            String pagina, String dimensione) {}

    /**
     * Risultato della lettura.
     *
     * @param righe pagina di comunicazioni
     * @param perGenere comunicazioni e promemoria che rispettano gli altri filtri
     * @param mesi mesi con almeno una comunicazione, dal più recente
     */
    record Lettura(Pagina<RigaLettura> righe, ConteggiGenere perGenere, List<YearMonth> mesi) {}
}
