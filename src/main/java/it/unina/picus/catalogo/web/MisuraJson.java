package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CatalogoApi.DatiMisura;
import it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException;
import it.unina.picus.shared.Errori;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Corpi JSON dei comandi sulle misure. I tipi dei campi li controlla il lettore rigoroso condiviso; qui restano
 * solo le regole sui campi obbligatori. Campi estranei sono rifiutati: niente assegnazioni di massa.
 */
final class MisuraJson {

    static final String CAMPI_AMMESSI = "Sono ammessi solo i campi previsti per la misura";
    static final String CODICE = "Indica un codice misura testuale";
    static final String NOME = "Indica il nome della misura in formato testuale";
    static final String DESCRIZIONE = "Indica una descrizione in formato testuale";
    static final String EROGABILE_A_DISTANZA = "Indica vero o falso per l'erogazione a distanza";
    static final String ATTIVA = "Indica se la misura è attiva";
    static final String ATTIVA_LETTA = "Indica vero o falso per lo stato della misura letto prima della modifica";

    private MisuraJson() {
    }

    /**
     * Nuova misura; {@code erogabileADistanza} assente vale {@code false} e senza {@code codice} lo assegna PICUS,
     * mentre un {@code null} esplicito è rifiutato.
     *
     * @param codice codice univoco, {@code null} se assente
     * @param nome nome della misura
     * @param descrizione descrizione
     * @param erogabileADistanza erogazione a distanza ammessa
     */
    @JsonRigoroso(campo = "misura", messaggio = CAMPI_AMMESSI)
    record Creazione(@FormatoJson(CODICE)
                     @JsonDeserialize(using = LettoreTestoFacoltativo.class) String codice,
                     @FormatoJson(NOME) String nome,
                     @FormatoJson(DESCRIZIONE) String descrizione,
                     @FormatoJson(EROGABILE_A_DISTANZA)
                     @JsonDeserialize(using = LettoreBooleanoFacoltativo.class) Boolean erogabileADistanza) {

        DatiMisura dati() {
            return new DatiMisura(codice, nome, descrizione, Boolean.TRUE.equals(erogabileADistanza));
        }
    }

    /**
     * Sostituzione dei dati e dello stato di una misura: i due booleani vanno sempre indicati. Lo stato letto è
     * facoltativo: se c'è, una modifica che riporterebbe indietro un'attivazione o una disattivazione fatta nel
     * frattempo da un'altra sessione è un conflitto.
     *
     * @param codice codice univoco
     * @param nome nome della misura
     * @param descrizione descrizione
     * @param erogabileADistanza erogazione a distanza ammessa
     * @param attiva stato di attivazione richiesto
     * @param attivaLetta stato di attivazione letto prima della modifica, {@code null} se assente
     */
    @JsonRigoroso(campo = "misura", messaggio = CAMPI_AMMESSI)
    record Aggiornamento(@FormatoJson(CODICE) String codice,
                         @FormatoJson(NOME) String nome,
                         @FormatoJson(DESCRIZIONE) String descrizione,
                         @FormatoJson(EROGABILE_A_DISTANZA) Boolean erogabileADistanza,
                         @FormatoJson(ATTIVA) Boolean attiva,
                         @FormatoJson(ATTIVA_LETTA)
                         @JsonDeserialize(using = LettoreBooleanoFacoltativo.class) Boolean attivaLetta) {

        /**
         * Dati descrittivi della misura.
         *
         * @return dati da validare nel dominio
         * @throws DatiMisuraNonValidiException se manca uno dei due booleani
         */
        DatiMisura dati() {
            Errori errori = new Errori();
            if (erogabileADistanza == null) {
                errori.aggiungi("erogabileADistanza", EROGABILE_A_DISTANZA);
            }
            if (attiva == null) {
                errori.aggiungi("attiva", ATTIVA);
            }
            if (!errori.vuoto()) {
                throw new DatiMisuraNonValidiException(errori.perCampo());
            }
            return new DatiMisura(codice, nome, descrizione, erogabileADistanza);
        }
    }
}
