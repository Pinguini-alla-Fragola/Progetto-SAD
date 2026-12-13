package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Le parti di una richiesta che possono uscire verso un assistente: misura, comune, persona o nucleo, stato, date e
 * modalità dell'appuntamento. Descrizione, luogo, referente, link della videochiamata e motivi restano in PICUS; della
 * descrizione si dice solo se c'è.
 */
final class ProiezioniRichieste {

    /** Stati scelti con l'argomento {@code stato}, in minuscolo. */
    static final Map<String, StatoRichiesta> STATI = Arrays.stream(StatoRichiesta.values())
            .collect(Collectors.toUnmodifiableMap(stato -> stato.name().toLowerCase(Locale.ROOT), Function.identity()));

    private ProiezioniRichieste() {
    }

    /**
     * Legge in una volta le richieste di una pagina, con le regole di accesso del sito.
     *
     * @param richieste API delle richieste
     * @param attore chi chiama
     * @param ids richieste della pagina
     * @return dettaglio per richiesta; mancano quelle non consultabili
     */
    static Map<UUID, RichiestaDettaglio> dettagli(ConsultazioneRichiesteApi richieste, IdentitaAutenticata attore,
            Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return richieste.consultaRichieste(attore, List.copyOf(ids)).stream()
                .collect(Collectors.toMap(dettaglio -> dettaglio.richiesta().id(), Function.identity(),
                        (primo, secondo) -> primo));
    }

    /**
     * @param dettaglio richiesta; {@code null} se non consultabile
     * @return {@code PERSONA} o {@code NUCLEO}
     */
    static String destinatario(RichiestaDettaglio dettaglio) {
        return dettaglio == null || dettaglio.tipoDestinatario() == null ? null : dettaglio.tipoDestinatario().name();
    }

    /**
     * @param dettaglio richiesta; {@code null} se non consultabile
     * @return se la richiesta ha una descrizione, senza dire quale
     */
    static Boolean descrizionePresente(RichiestaDettaglio dettaglio) {
        return dettaglio == null ? null : dettaglio.description() != null && !dettaglio.description().isBlank();
    }

    /**
     * @param accordo accordo confermato; {@code null} se non c'è
     * @return giorno, ora e modalità, senza luogo, referente o link
     */
    static Appuntamento appuntamento(DettagliAccordo accordo) {
        return switch (accordo) {
            case null -> null;
            case AccordoInPresenza presenza -> new Appuntamento(Riferimenti.roma(presenza.dataOra()), "IN_PRESENZA");
            case AccordoADistanza distanza -> new Appuntamento(Riferimenti.roma(distanza.dataOra()), "A_DISTANZA");
        };
    }

    /**
     * @param ammessi stati che l'argomento può scegliere
     * @return valori dell'argomento {@code stato}
     */
    static List<String> nomiStati(Set<StatoRichiesta> ammessi) {
        return ammessi.stream().map(stato -> stato.name().toLowerCase(Locale.ROOT)).sorted().toList();
    }

    /**
     * Appuntamento confermato.
     *
     * @param dataOra data e ora a Roma
     * @param modalita {@code IN_PRESENZA} o {@code A_DISTANZA}
     */
    record Appuntamento(OffsetDateTime dataOra, String modalita) {
    }
}
