package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;

/**
 * Verifica i campi di una proposta di appuntamento con le stesse regole della conferma dell'accordo e produce i
 * valori da registrare. Le preferenze organizzative seguono le regole di {@link PreferenzeProposta}: senza
 * identificativi delle persone assistite se scritte, già con i segnaposto se oscurate.
 */
public final class ValidazioneProposta {
    /** Lunghezza massima del luogo e delle preferenze scritte. */
    static final int LUNGHEZZA_MASSIMA = PreferenzeProposta.LUNGHEZZA_MASSIMA;

    private ValidazioneProposta() {
    }

    /**
     * Valida la proposta con le preferenze come scritte dalla parte.
     *
     * @param proposta dati ricevuti
     * @param ammessa modalità dell'assegnazione
     * @param ora istante dell'invio: un appuntamento già passato non si può proporre
     * @return dati normalizzati, con l'istante alla precisione del database
     * @throws DatiRichiestaNonValidiException se la modalità o uno dei campi non è valido
     */
    public static PropostaAppuntamento.Dati valida(NuovaProposta proposta, Modalita ammessa, Instant ora) {
        return valida(proposta, PreferenzeProposta.scritte(proposta == null ? null : proposta.preferenze()), ammessa,
                ora);
    }

    /**
     * Valida la proposta e aggrega gli errori per consentire la correzione nello stesso invio.
     *
     * @param proposta dati ricevuti
     * @param preferenze preferenze da registrare al posto di quelle della proposta: scritte, da oscurare o oscurate
     * @param ammessa modalità dell'assegnazione
     * @param ora istante dell'invio: un appuntamento già passato non si può proporre
     * @return dati normalizzati, con l'istante alla precisione del database
     * @throws DatiRichiestaNonValidiException se la modalità o uno dei campi non è valido
     */
    public static PropostaAppuntamento.Dati valida(NuovaProposta proposta, PreferenzeProposta preferenze,
            Modalita ammessa, Instant ora) {
        if (proposta == null || proposta.modalita() == null) {
            throw new DatiRichiestaNonValidiException(Map.of("modalita", "Seleziona la modalità"));
        }
        Map<String, String> errori = new LinkedHashMap<>();
        if (proposta.modalita() != ammessa) {
            errori.put("modalita", "La modalità deve corrispondere all'ambito dell'assegnazione");
        }
        Instant dataOra = ValidazioneAccordo.validaData(proposta.dataOra(), ora, errori);
        String luogo = luogo(proposta, errori);
        preferenze.controlla(errori);
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
        return new PropostaAppuntamento.Dati(proposta.modalita(), dataOra, luogo, preferenze.daRegistrare());
    }

    private static String luogo(NuovaProposta proposta, Map<String, String> errori) {
        if (proposta.modalita() == Modalita.IN_PRESENZA) {
            return ValidazioneAccordo.testo(proposta.luogo(), "luogo", "il luogo", LUNGHEZZA_MASSIMA, errori);
        }
        if (proposta.luogo() != null && !proposta.luogo().isBlank()) {
            errori.put("luogo", "Il luogo serve solo per un appuntamento in presenza");
        }
        return null;
    }
}
