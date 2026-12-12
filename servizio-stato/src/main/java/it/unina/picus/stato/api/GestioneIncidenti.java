package it.unina.picus.stato.api;

import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;

/**
 * Operazioni con cui il team pubblica gli incidenti. Chi le espone decide chi può chiamarle: questa interfaccia
 * non conosce l'identità di chi scrive e restituisce sempre l'incidente nella forma pubblica.
 */
public interface GestioneIncidenti {

    /**
     * Incidenti del team ancora aperti, dal più recente: gli unici su cui il team può scrivere. Non comprende i
     * disservizi rilevati dalle sonde, che si chiudono da soli.
     *
     * @throws IncidentiNonDisponibiliException se l'archivio non è leggibile
     */
    List<Incidente> inCorso();

    /**
     * Apre un incidente a partire dall'istante corrente.
     *
     * @throws IllegalArgumentException se titolo, impatto o componenti non sono validi
     */
    Incidente apri(String titolo, Impatto impatto, List<String> componenti);

    /**
     * Aggiunge un aggiornamento a un incidente in corso.
     *
     * @throws IncidenteNonTrovatoException    se l'incidente non esiste
     * @throws OperazioneNonConsentitaException se l'incidente è già risolto o ha raggiunto il limite di aggiornamenti
     */
    Incidente aggiorna(String id, String testo);

    /**
     * Risolve un incidente, con un ultimo messaggio facoltativo.
     *
     * @throws IncidenteNonTrovatoException    se l'incidente non esiste
     * @throws OperazioneNonConsentitaException se l'incidente è già risolto
     */
    Incidente risolvi(String id, String testo);
}
