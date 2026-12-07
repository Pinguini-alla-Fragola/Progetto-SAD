package it.unina.picus.richieste.web;

import java.time.Instant;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;
import it.unina.picus.shared.Errori;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

/**
 * Corpo di una proposta di appuntamento. La data resta un testo fino alla lettura qui sotto, così un formato
 * sbagliato ha un messaggio proprio.
 *
 * @param revisione revisione dello scambio letta, assente o 0 se non c'erano proposte
 * @param modalita {@code IN_PRESENZA} o {@code A_DISTANZA}
 * @param dataOra data e ora ISO 8601; senza fuso valgono in ora di Roma
 * @param luogo luogo dell'incontro, solo in presenza
 * @param preferenze preferenze organizzative facoltative
 */
@JsonRigoroso(campo = "proposta", messaggio = "Usa solo i campi della proposta")
record PropostaJson(
        @FormatoJson(PropostaJson.MESSAGGIO_REVISIONE) Integer revisione,
        @FormatoJson(AccordoJson.MESSAGGIO_MODALITA) Modalita modalita,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String dataOra,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String luogo,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String preferenze) {

    static final String MESSAGGIO_REVISIONE = "Indica la revisione dello scambio che hai letto";

    /**
     * Dati della proposta da validare nel dominio.
     *
     * @return proposta con la data letta
     * @throws DatiRichiestaNonValidiException se la data non si legge
     */
    NuovaProposta proposta() {
        Errori errori = new Errori();
        Instant data = AccordoJson.dataOra(dataOra, errori);
        if (!errori.vuoto()) {
            throw new DatiRichiestaNonValidiException(errori.perCampo());
        }
        return new NuovaProposta(revisione == null ? 0 : revisione, modalita, data, luogo, preferenze);
    }
}
