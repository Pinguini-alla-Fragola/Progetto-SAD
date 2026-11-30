package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.DatiProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Valida i dati e la modalità della proposta secondo l'assegnazione della richiesta. */
public final class RegoleProposte {
    private RegoleProposte() {}

    public static DatiProposta valida(DatiProposta dati, AmbitoErogazione ambito) {
        if (dati == null || dati.modalita() == null) {
            throw new DatiRichiestaNonValidiException(Map.of("modalita", "Indica la modalità della proposta"));
        }
        Map<String, String> errori = new LinkedHashMap<>();
        boolean distanza = dati.modalita() == Modalita.A_DISTANZA;
        if (distanza != (ambito == AmbitoErogazione.CENTRO_PICUS_A_DISTANZA)) {
            errori.put("modalita", "La modalità deve corrispondere all'assegnazione");
        }
        String luogo = normalizza(dati.luogo());
        String link = normalizza(dati.link());
        String note = normalizza(dati.note());
        Instant quando = ValidazioneAccordo.validaData(dati.dataOra(), errori);
        if (distanza) {
            if (luogo != null) {
                errori.put("luogo", "Campo riservato agli appuntamenti in presenza");
            }
            if (link == null) {
                errori.put("link", "Indica il link dell'appuntamento");
            } else {
                try {
                    ValidazioneAccordo.validaDistanza(new AccordoADistanza(quando, URI.create(link)), errori);
                } catch (IllegalArgumentException ex) {
                    errori.put("link", "Indica un link valido");
                }
            }
        } else {
            ValidazioneAccordo.testo(luogo, "luogo", "il luogo", 500, errori);
            if (link != null) {
                errori.put("link", "Campo riservato agli appuntamenti a distanza");
            }
        }
        if (note != null && (note.length() > 1000 || note.codePoints().anyMatch(Character::isISOControl))) {
            errori.put("note", "Indica solo preferenze organizzative in testo semplice, fino a 1000 caratteri");
        }
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
        return new DatiProposta(dati.modalita(), quando, luogo, link, note);
    }

    private static String normalizza(String testo) {
        return testo == null || testo.isBlank() ? null : testo.strip();
    }
}
