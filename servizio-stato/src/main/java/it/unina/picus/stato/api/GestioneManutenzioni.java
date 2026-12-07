package it.unina.picus.stato.api;

import java.time.Instant;
import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.Manutenzione;

/**
 * Operazioni con cui il team pubblica le manutenzioni programmate. Chi le espone decide chi può chiamarle.
 * Lo stato (programmata, in corso, conclusa) lo ricava il servizio dalla finestra: non si imposta.
 */
public interface GestioneManutenzioni {

    /**
     * Pubblica una manutenzione. L'inizio non può essere nel passato oltre una breve tolleranza e la durata non
     * supera 7 giorni.
     *
     * @throws IllegalArgumentException se i dati o la finestra non sono validi
     */
    Manutenzione pubblica(String titolo, String motivo, List<String> componenti, Instant inizio, Instant fine);

    /**
     * Modifica una manutenzione. Prima dell'inizio cambia tutto; durante la manutenzione solo la fine.
     *
     * @throws ManutenzioneNonTrovataException  se la manutenzione non esiste
     * @throws OperazioneNonConsentitaException se è conclusa o si tocca altro che la fine mentre è in corso
     */
    Manutenzione modifica(String id, String titolo, String motivo, List<String> componenti, Instant inizio,
                          Instant fine);

    /**
     * Aggiunge un messaggio a una manutenzione non conclusa.
     *
     * @throws ManutenzioneNonTrovataException  se la manutenzione non esiste
     * @throws OperazioneNonConsentitaException se è conclusa o ha raggiunto il limite di aggiornamenti
     */
    Manutenzione aggiorna(String id, String testo);

    /**
     * Chiude subito la manutenzione, con un ultimo messaggio facoltativo.
     *
     * @throws ManutenzioneNonTrovataException  se la manutenzione non esiste
     * @throws OperazioneNonConsentitaException se è già conclusa
     */
    Manutenzione chiudi(String id, String testo);
}
