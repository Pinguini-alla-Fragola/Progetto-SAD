package it.unina.picus.richieste.web;

import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * Corpi JSON di {@code POST /api/richieste/{id}/conferma} usati dai test della #327.
 *
 * Ogni metodo restituisce una mappa nuova e modificabile, così un test può aggiungere un campo non previsto (per
 * esempio quelli delle fasce rimosse dalla #443) senza manipolare il testo JSON.
 */
final class CorpiConfermaAccordo {

    static final String LUOGO = "Sede di prova, via Sintetica 1";
    static final String LINK = "https://videochiamata.example/stanza-327";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private CorpiConfermaAccordo() {
    }

    /** Accordo in presenza con tutti i campi richiesti e la data scritta come la scriverebbe il Banco. */
    static Map<String, Object> inPresenza(String dataOra) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", dataOra);
        corpo.put("luogo", LUOGO);
        corpo.put("nomeReferente", "Referente");
        corpo.put("cognomeReferente", "Sintetico");
        corpo.put("telefonoReferente", "+39 081 000 0000");
        return corpo;
    }

    /** Accordo a distanza con il link della videochiamata. */
    static Map<String, Object> aDistanza(String dataOra) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "A_DISTANZA");
        corpo.put("dataOra", dataOra);
        corpo.put("link", LINK);
        return corpo;
    }

    static String json(Object corpo) {
        return JSON.writeValueAsString(corpo);
    }
}
