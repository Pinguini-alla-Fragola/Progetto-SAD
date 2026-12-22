package it.unina.picus.richieste.web;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.utenze.api.UtenzeApi;

/** Nomi leggibili e appuntamento che i riepiloghi di una pratica conclusa hanno in comune. */
@Component
class NomiPratica {
    private final UtenzeApi utenze;
    private final ConsultazioneCatalogoApi catalogo;

    NomiPratica(UtenzeApi utenze, ConsultazioneCatalogoApi catalogo) {
        this.utenze = utenze;
        this.catalogo = catalogo;
    }

    /** {@return nome del comune con la sigla della provincia, oppure il codice se il catalogo non lo risolve} */
    String comune(String codice) {
        return catalogo.cercaComune(codice).map(PresentazionePratica::comuneConProvincia).orElse(codice);
    }

    /** {@return nome visualizzato dell'account, {@code null} se manca o non è più risolto} */
    String account(UUID accountId) {
        return accountId == null ? null
                : utenze.cercaAccount(accountId).map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse(null);
    }

    /**
     * Appuntamento concordato.
     *
     * @param dataOra istante concordato
     * @param luogo luogo dell'incontro in presenza, {@code null} a distanza
     * @param aDistanza {@code true} per un incontro a distanza
     */
    public record Appuntamento(Instant dataOra, String luogo, boolean aDistanza) {

        /** {@return appuntamento dell'accordo, {@code null} se l'accordo manca} */
        static Appuntamento di(DettagliAccordo accordo) {
            return switch (accordo) {
                case AccordoInPresenza presenza -> new Appuntamento(presenza.dataOra(), presenza.luogo(), false);
                case AccordoADistanza distanza -> new Appuntamento(distanza.dataOra(), null, true);
                case null -> null;
            };
        }
    }
}
