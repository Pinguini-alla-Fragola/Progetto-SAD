package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Le notifiche dell'account, come nel centro notifiche: tipo, istante, misura, comune e trimestre. */
@Component
class StrumentoNotifiche extends StrumentoDiLettura {

    private static final Map<String, CategoriaNotifica> CATEGORIE = Arrays.stream(CategoriaNotifica.values())
            .collect(Collectors.toUnmodifiableMap(categoria -> categoria.name().toLowerCase(Locale.ROOT),
                    Function.identity()));

    private final LettureComunicazioniApi letture;
    private final Riferimenti riferimenti;

    StrumentoNotifiche(LettureComunicazioniApi letture, Riferimenti riferimenti) {
        super("notifiche", "Notifiche",
                "Elenca le notifiche dell'account in PICUS, dalla più recente, e dice quante non sono ancora lette. "
                        + "Ogni notifica ha tipo, istante, misura, comune o trimestre e il collegamento alla pagina. "
                        + "Leggerle da qui non le segna come lette.",
                conPagina(SchemaArgomenti.oggetto()
                        .scelta("categoria", "Solo le notifiche di questa categoria.", CATEGORIE.keySet().stream()
                                .sorted().toList(), false)
                        .vero("solo_non_lette", "true per le sole notifiche non ancora lette.")),
                EnumSet.allOf(RuoloUtente.class));
        this.letture = letture;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        CategoriaNotifica categoria = argomenti.scelta("categoria", CATEGORIE.keySet()).map(CATEGORIE::get)
                .orElse(null);
        var lette = letture.notifiche(chiamata.identita(), categoria, argomenti.vero("solo_non_lette", false),
                leggiPaginazione(argomenti));
        Map<String, String> comuni = riferimenti.comuni(lette.elementi().stream().map(Notifica::comuneCodice)
                .toList());
        return new Notifiche(letture.notificheNonLette(chiamata.identita()),
                Elenco.di(lette, elementi -> elementi.stream().map(notifica -> voce(notifica, comuni)).toList()));
    }

    private VoceNotifica voce(Notifica notifica, Map<String, String> comuni) {
        return new VoceNotifica(notifica.id(), notifica.tipo().name(),
                notifica.categoria() == null ? null : notifica.categoria().name(),
                Riferimenti.roma(notifica.registrataIl()), notifica.lettaIl() != null, notifica.nomeMisura(),
                notifica.comuneCodice() == null ? null : comuni.getOrDefault(notifica.comuneCodice(),
                        notifica.comuneCodice()),
                notifica.anno(), notifica.trimestre(), notifica.richiestaId(), notifica.contattoId(),
                notifica.comunicazioneId(), pagina(notifica));
    }

    private String pagina(Notifica notifica) {
        if (notifica.contattoId() != null) {
            return riferimenti.pagina("/richieste/contatti/" + notifica.contattoId());
        }
        if (notifica.richiestaId() != null) {
            return riferimenti.pagina("/richieste/" + notifica.richiestaId());
        }
        if (notifica.comunicazioneId() != null) {
            return riferimenti.pagina("/comunicazioni/" + notifica.comunicazioneId());
        }
        return null;
    }

    /**
     * @param nonLette notifiche non lette in tutto
     * @param notifiche pagina delle notifiche
     */
    record Notifiche(long nonLette, Elenco<VoceNotifica> notifiche) {
    }

    /**
     * @param id identificativo
     * @param tipo tipo di avviso
     * @param categoria categoria
     * @param registrataIl data e ora a Roma
     * @param letta se l'account l'ha già letta
     * @param misura nome della misura
     * @param comune nome del comune
     * @param anno anno del trimestre, per il monitoraggio
     * @param trimestre numero del trimestre, per il monitoraggio
     * @param richiesta identificativo della richiesta
     * @param contatto identificativo della richiesta di disponibilità
     * @param comunicazione identificativo della comunicazione
     * @param pagina pagina di PICUS da aprire
     */
    record VoceNotifica(UUID id, String tipo, String categoria, OffsetDateTime registrataIl, boolean letta,
            String misura, String comune, Integer anno, Integer trimestre, UUID richiesta, UUID contatto,
            UUID comunicazione, String pagina) {
    }
}
