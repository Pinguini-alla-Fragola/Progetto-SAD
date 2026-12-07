package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Verifica i campi di una proposta di appuntamento con le stesse regole della conferma dell'accordo e produce i
 * valori da registrare. Le preferenze organizzative non possono contenere identificativi delle persone assistite.
 */
public final class ValidazioneProposta {
    /** Lunghezza massima di luogo e preferenze. */
    static final int LUNGHEZZA_MASSIMA = 500;

    private ValidazioneProposta() {
    }

    /**
     * Valida la proposta e aggrega gli errori per consentire la correzione nello stesso invio.
     *
     * @param proposta dati ricevuti
     * @param ammessa modalità dell'assegnazione
     * @param ora istante dell'invio: un appuntamento già passato non si può proporre
     * @return dati normalizzati, con l'istante alla precisione del database
     * @throws DatiRichiestaNonValidiException se la modalità o uno dei campi non è valido
     */
    public static PropostaAppuntamento.Dati valida(NuovaProposta proposta, Modalita ammessa, Instant ora) {
        if (proposta == null || proposta.modalita() == null) {
            throw new DatiRichiestaNonValidiException(Map.of("modalita", "Seleziona la modalità"));
        }
        Map<String, String> errori = new LinkedHashMap<>();
        if (proposta.modalita() != ammessa) {
            errori.put("modalita", "La modalità deve corrispondere all'ambito dell'assegnazione");
        }
        Instant dataOra = ValidazioneAccordo.validaData(proposta.dataOra(), ora, errori);
        String luogo = luogo(proposta, errori);
        String preferenze = preferenze(proposta.preferenze(), errori);
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
        return new PropostaAppuntamento.Dati(proposta.modalita(), dataOra, luogo, preferenze);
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

    private static String preferenze(String valore, Map<String, String> errori) {
        String pulito = valore == null ? "" : valore.strip();
        if (pulito.isEmpty()) {
            return null;
        }
        if (pulito.length() > LUNGHEZZA_MASSIMA || Testo.contieneCaratteriDiControllo(pulito, Impaginazione.AMMESSA)) {
            errori.put("preferenze", "Indica le preferenze in testo semplice, fino a " + LUNGHEZZA_MASSIMA
                    + " caratteri");
        } else if (FormatiIdentificativi.contieneIdentificativi(pulito)) {
            errori.put("preferenze", "Togli email, telefoni, codici fiscali e IBAN: le preferenze non riguardano"
                    + " le persone assistite");
        }
        return pulito;
    }
}
