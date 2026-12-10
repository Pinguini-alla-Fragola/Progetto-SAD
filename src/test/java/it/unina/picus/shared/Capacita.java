package it.unina.picus.shared;

/**
 * Residuo dell'impalcatura delle capacità della suite #28: tutte sono consegnate e i test chiedono i contratti
 * direttamente con {@link ScenarioAccessi#contratto(Class)} e {@link ClientHttp#richiediEndpointConsegnato}.
 *
 * <p>Restano solo i valori ancora nominati da {@code ImportazioneOptBlackBox} e
 * {@code AvvisiEmailComunicazioniBlackBoxTest}; quando quei test useranno gli aiuti diretti, questo tipo,
 * {@link ScenarioAccessi#capacita} e {@link ClientHttp#richiediEndpointDellaCapacita} si possono eliminare.</p>
 */
public enum Capacita {

    /** Importazione delle OPT da CSV (#24). */
    IMPORTAZIONE_OPT,
    /** Avvisi email delle comunicazioni del Banco (#261). */
    AVVISI_EMAIL_COMUNICAZIONI
}
