package it.unina.picus.comunicazioni.interno.integrazioni;

import java.util.List;

import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Testi;

/**
 * Testo dell'avviso email di una nuova comunicazione del Banco, con l'impaginazione comune delle email di PICUS.
 * Contiene solo il saluto, l'avviso e il link a PICUS: niente titolo, testo o allegati della comunicazione, che
 * restano riservati ai destinatari dentro PICUS.
 */
final class ModelloEmailAvviso {

    static final String OGGETTO = "PICUS | Nuova comunicazione del Banco";

    private static final Testi NUOVA_COMUNICAZIONE = new Testi(OGGETTO, "Nuova comunicazione del Banco",
            "Il Banco ti ha inviato una nuova comunicazione su PICUS. Accedi per leggerla, scaricare gli eventuali "
                    + "allegati e confermarne la ricezione.",
            "Leggi la comunicazione", "Da sapere:",
            List.of("Il testo e gli allegati della comunicazione si leggono solo in PICUS, dopo l'accesso.",
                    "La ricezione si conferma solo in PICUS, con il pulsante «Confermo la ricezione»: questa email "
                            + "non la sostituisce."));

    private ModelloEmailAvviso() {
    }

    /**
     * Avviso di una nuova comunicazione.
     *
     * @param nome nome del destinatario, se noto
     * @param link indirizzo della sezione Comunicazioni di PICUS
     * @return oggetto e corpo dell'email
     */
    static Contenuto nuovaComunicazione(String nome, String link) {
        return ModelloEmailLink.componi(NUOVA_COMUNICAZIONE, nome, link);
    }
}
