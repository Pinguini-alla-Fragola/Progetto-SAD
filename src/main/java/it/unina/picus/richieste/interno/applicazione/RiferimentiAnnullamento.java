package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import java.time.Instant;

/**
 * Riferimenti della pratica annullata che l'avviso conserva: l'elenco degli avvisi li mostra, li filtra e li cerca
 * senza leggere le richieste. Li usano l'annullamento con un comando e quello che segue la revoca dell'erogatore.
 */
final class RiferimentiAnnullamento {

    private RiferimentiAnnullamento() {
    }

    /**
     * Riferimenti di una pratica appena annullata.
     *
     * @param annullata pratica annullata, che conserva l'eventuale accordo
     * @param nomeMisura nome della misura, {@code null} se il catalogo non la risolve più
     * @return riferimenti da registrare nell'avviso
     */
    static RichiestaAnnullata di(RichiestaDiMisura annullata, String nomeMisura) {
        return new RichiestaAnnullata(annullata.id(), nomeMisura, annullata.comuneCodice(),
                DestinatarioMisura.valueOf(annullata.tipoDestinatario().name()), annullata.inviataIl(),
                annullata.titolareId(), appuntamento(annullata));
    }

    /** {@return istante dell'appuntamento concordato che l'annullamento fa saltare, {@code null} se non c'era} */
    private static Instant appuntamento(RichiestaDiMisura annullata) {
        return switch (annullata.accordo()) {
            case AccordoInPresenza accordo -> accordo.dataOra();
            case AccordoADistanza accordo -> accordo.dataOra();
            case null -> null;
        };
    }
}
