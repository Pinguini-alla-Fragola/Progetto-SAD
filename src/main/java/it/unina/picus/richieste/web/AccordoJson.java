package it.unina.picus.richieste.web;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.shared.Errori;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.OraDiRoma;

import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * Corpo della conferma dell'accordo. Data e link restano testi fino alla lettura qui sotto, così un formato
 * sbagliato ha un messaggio proprio, distinto da un valore che non è un testo.
 *
 * @param modalita {@code IN_PRESENZA} o {@code A_DISTANZA}
 * @param dataOra data e ora ISO 8601; senza fuso valgono in ora di Roma
 * @param luogo luogo dell'incontro, solo in presenza
 * @param link link della videochiamata, solo a distanza
 * @param nomeReferente nome del referente, solo in presenza
 * @param cognomeReferente cognome del referente, solo in presenza
 * @param telefonoReferente telefono del referente, solo in presenza
 * @param revisione revisione delle proposte vista da chi conferma, facoltativa: se lo scambio è cambiato dopo la
 *                  lettura la conferma è in conflitto
 */
@JsonRigoroso(campo = "accordo", messaggio = "Usa solo i campi della conferma")
record AccordoJson(
        @FormatoJson(AccordoJson.MESSAGGIO_MODALITA) Modalita modalita,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String dataOra,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String luogo,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String link,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String nomeReferente,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String cognomeReferente,
        @FormatoJson(AccordoJson.MESSAGGIO_TESTO) String telefonoReferente,
        @FormatoJson(AccordoJson.MESSAGGIO_REVISIONE) Integer revisione) {

    static final String MESSAGGIO_MODALITA = "Seleziona IN_PRESENZA o A_DISTANZA";
    static final String MESSAGGIO_TESTO = "Inserisci un valore testuale";
    static final String MESSAGGIO_REVISIONE = "Indica la revisione delle proposte come numero intero";
    private static final String MESSAGGIO_NON_PREVISTO = "Campo non previsto per la modalità scelta";

    /** Modalità dell'incontro accettate nel corpo. */
    enum Modalita { IN_PRESENZA, A_DISTANZA }

    /**
     * Dettagli tipizzati della modalità scelta, da validare nel dominio.
     *
     * @return accordo in presenza o a distanza
     * @throws DatiRichiestaNonValidiException se manca la modalità, se data o link non si leggono o se sono
     *                                         compilati campi dell'altra modalità
     */
    DettagliAccordo dettagli() {
        if (modalita == null) {
            throw new DatiRichiestaNonValidiException(Map.of("modalita", MESSAGGIO_MODALITA));
        }
        Errori errori = new Errori();
        Instant data = data(errori);
        DettagliAccordo accordo = switch (modalita) {
            case IN_PRESENZA -> {
                nonPrevisto("link", link, errori);
                yield new AccordoInPresenza(data, luogo, nomeReferente, cognomeReferente, telefonoReferente);
            }
            case A_DISTANZA -> {
                nonPrevisto("luogo", luogo, errori);
                nonPrevisto("nomeReferente", nomeReferente, errori);
                nonPrevisto("cognomeReferente", cognomeReferente, errori);
                nonPrevisto("telefonoReferente", telefonoReferente, errori);
                yield new AccordoADistanza(data, indirizzo(errori));
            }
        };
        if (!errori.vuoto()) {
            throw new DatiRichiestaNonValidiException(errori.perCampo());
        }
        return accordo;
    }

    private Instant data(Errori errori) {
        return dataOra(dataOra, errori);
    }

    /**
     * Legge la data e l'ora di un appuntamento; senza fuso valgono in ora di Roma.
     *
     * @param testo valore ricevuto
     * @param errori errori del corpo, a cui si aggiunge quello sulla data
     * @return istante letto, {@code null} se manca o non si legge
     */
    static Instant dataOra(String testo, Errori errori) {
        if (testo == null || testo.isBlank()) {
            return null;
        }
        try {
            return OraDiRoma.leggi(testo);
        } catch (DateTimeParseException ex) {
            errori.aggiungi("dataOra", "Indica una data e un orario esistenti, in ora di Roma");
            return null;
        }
    }

    private URI indirizzo(Errori errori) {
        if (link == null || link.isBlank()) {
            return null;
        }
        try {
            return URI.create(link.strip());
        } catch (IllegalArgumentException ex) {
            errori.aggiungi("link", "Indica un link valido");
            return null;
        }
    }

    private static void nonPrevisto(String campo, String valore, Errori errori) {
        if (valore != null && !valore.isBlank()) {
            errori.aggiungi(campo, MESSAGGIO_NON_PREVISTO);
        }
    }
}
