package it.unina.picus.richieste.web;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.shared.Errori;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.util.Map;
import java.util.UUID;

/**
 * Corpo dell'invio di una richiesta: solo i campi del modulo, con il tipo controllato dal lettore rigoroso. Gli
 * errori non riportano mai i valori ricevuti.
 *
 * @param misuraId identificativo numerico della misura
 * @param tipoDestinatario {@code PERSONA} o {@code NUCLEO}
 * @param comuneCodice codice del comune del catalogo
 * @param description descrizione facoltativa del bisogno
 * @param personeNucleo numero facoltativo di persone del nucleo, solo come intero JSON; limiti e legame con il tipo
 *                      di destinatario sono regole del dominio
 */
@JsonRigoroso(campo = "richiesta", messaggio = "Sono ammessi solo i campi del modulo")
record InvioRichiestaJson(
        @FormatoJson(InvioRichiestaJson.MISURA) Long misuraId,
        @FormatoJson(InvioRichiestaJson.DESTINATARIO) TipoDestinatario tipoDestinatario,
        @FormatoJson(InvioRichiestaJson.COMUNE) String comuneCodice,
        @FormatoJson(InvioRichiestaJson.DESCRIZIONE) String description,
        @FormatoJson(InvioRichiestaJson.PERSONE_NUCLEO) Integer personeNucleo) {

    static final String MISURA = "Seleziona una misura tramite il suo identificativo numerico";
    static final String DESTINATARIO = "Seleziona PERSONA o NUCLEO";
    static final String COMUNE = "Seleziona un comune del catalogo";
    static final String DESCRIZIONE = "Usa testo semplice senza identificativi degli assistiti";
    static final String PERSONE_NUCLEO = "Indica un numero intero di persone, almeno 1";

    /**
     * Dati di invio, da validare nel dominio.
     *
     * @return dati del modulo
     * @throws DatiRichiestaNonValidiException se manca uno dei campi obbligatori
     */
    DatiInvio dati() {
        Errori errori = new Errori();
        if (misuraId == null) {
            errori.aggiungi("misuraId", MISURA);
        }
        if (tipoDestinatario == null) {
            errori.aggiungi("tipoDestinatario", DESTINATARIO);
        }
        if (comuneCodice == null) {
            errori.aggiungi("comuneCodice", COMUNE);
        }
        if (!errori.vuoto()) {
            throw new DatiRichiestaNonValidiException(errori.perCampo());
        }
        return new DatiInvio(misuraId, tipoDestinatario, comuneCodice, description, personeNucleo);
    }

    /**
     * Legge la chiave di idempotenza dell'invio.
     *
     * @param header valore dell'intestazione {@code Idempotency-Key}, anche assente
     * @return riferimento dell'invio, oppure {@code null} se l'intestazione manca
     * @throws DatiRichiestaNonValidiException se il valore non è un UUID in forma canonica
     */
    static UUID riferimento(String header) {
        if (header == null) {
            return null;
        }
        try {
            UUID riferimento = UUID.fromString(header);
            if (!riferimento.toString().equalsIgnoreCase(header)) {
                throw new IllegalArgumentException();
            }
            return riferimento;
        } catch (IllegalArgumentException ex) {
            throw new DatiRichiestaNonValidiException(Map.of("riferimentoInvio", "Usa un UUID valido in Idempotency-Key"));
        }
    }
}
