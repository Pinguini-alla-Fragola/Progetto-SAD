package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Letture del monitoraggio quando la rendicontazione è un servizio separato: chiede al servizio le stesse API del
 * browser, con l'inoltro e il token interno di sempre, e ne tiene solo stati, date e numeri. Anagrafica,
 * inquadramento e nomi degli operatori arrivano nella risposta del servizio ma non escono da qui.
 */
@Service
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
class LettureMonitoraggioRemote implements LettureMonitoraggioApi {

    private static final String TRIMESTRI = "/api/monitoraggio/trimestri/";
    private static final Map<String, List<String>> ACCETTA_JSON = Map.of("Accept", List.of("application/json"));

    private final InoltroRendicontazione inoltro;
    private final JsonMapper json;

    LettureMonitoraggioRemote(InoltroRendicontazione inoltro, JsonMapper json) {
        this.inoltro = inoltro;
        this.json = json;
    }

    @Override
    public QuadroTrimestre quadro(IdentitaAutenticata attore, int anno, int trimestre) {
        JsonNode riepilogo = leggi(attore, TRIMESTRI + anno + "/" + trimestre, null);
        JsonNode complessive = riepilogo.path("complessive");
        return new QuadroTrimestre(periodo(riepilogo.path("trimestre")), avanzamento(riepilogo.path("operatori")),
                avanzamento(riepilogo.path("opt")), new OreECosto(complessive.path("schede").asLong(),
                        decimale(complessive.path("ore")), decimale(complessive.path("costo"))));
    }

    @Override
    public InviiMancanti mancanti(IdentitaAutenticata attore, int anno, int trimestre) {
        String percorso = TRIMESTRI + anno + "/" + trimestre + "/invii";
        JsonNode opt = leggi(attore, percorso, "tipo=opt&stato=mancanti&pagina=0&dimensione=" + OPT_MANCANTI_MASSIME);
        JsonNode operatori = leggi(attore, percorso, "tipo=operatori&stato=mancanti&pagina=0&dimensione=1");
        List<String> nomi = new ArrayList<>();
        opt.path("elementi").forEach(invio -> nomi.add(invio.path("nome").asString()));
        return new InviiMancanti(new Periodo(anno, trimestre), nomi, opt.path("totale").asLong(),
                operatori.path("totale").asLong());
    }

    @Override
    public StatoScheda scheda(IdentitaAutenticata attore, Integer anno, Integer trimestre) {
        String query = anno == null && trimestre == null ? null : "anno=" + anno + "&trimestre=" + trimestre;
        JsonNode modulo = leggi(attore, "/api/monitoraggio/schede/modulo", query);
        JsonNode inviata = modulo.path("inviata");
        JsonNode rettifica = modulo.path("rettifica");
        List<Periodo> inviati = new ArrayList<>();
        modulo.path("inviati").forEach(periodo -> inviati.add(periodo(periodo)));
        boolean presente = inviata.isObject();
        return new StatoScheda(periodo(modulo.path("trimestre")), presente,
                presente ? inviata.path("versione").asInt() : null,
                presente ? istante(inviata.path("inviataIl")) : null,
                presente ? istante(inviata.path("rettificataIl")) : null,
                presente ? attivita(inviata.path("attivita")) : Map.of(), testo(rettifica.path("stato")),
                istante(rettifica.path("scadenza")), periodo(modulo.path("ultimoConcluso")), inviati);
    }

    private JsonNode leggi(IdentitaAutenticata attore, String percorso, String query) {
        RichiestaInoltrata richiesta = new RichiestaInoltrata("GET", percorso, query, ACCETTA_JSON, null, -1);
        try (RispostaInoltrata risposta = inoltro.inoltra(attore, richiesta)) {
            return switch (risposta.stato()) {
                case 200 -> oggetto(risposta);
                case 400, 409 -> throw new IllegalArgumentException(messaggio(risposta));
                case 401, 403 -> throw new AccessoNegatoException("Accesso al monitoraggio negato");
                case 404 -> throw new NoSuchElementException(messaggio(risposta));
                default -> throw new RendicontazioneNonDisponibileException("Risposta " + risposta.stato(), null);
            };
        } catch (IOException | JacksonException e) {
            throw new RendicontazioneNonDisponibileException("Risposta non leggibile", e);
        }
    }

    /** Per i rifiuti lo stato HTTP è sufficiente anche quando il proxy omette o sostituisce il corpo JSON. */
    private String messaggio(RispostaInoltrata risposta) {
        try {
            JsonNode corpo = json.readTree(risposta.corpo());
            return corpo != null && corpo.isObject() ? corpo.path("messaggio").asString("") : "";
        } catch (JacksonException ignorata) {
            return "";
        }
    }

    private JsonNode oggetto(RispostaInoltrata risposta) {
        JsonNode corpo = json.readTree(risposta.corpo());
        if (corpo == null || !corpo.isObject()) {
            throw new RendicontazioneNonDisponibileException("Risposta senza oggetto JSON", null);
        }
        return corpo;
    }

    private static Avanzamento avanzamento(JsonNode somme) {
        Map<String, Long> voci = new LinkedHashMap<>();
        somme.path("voci").properties().forEach(voce -> voci.put(voce.getKey(), voce.getValue().asLong()));
        return new Avanzamento(somme.path("ricevute").asLong(), somme.path("attese").asLong(), voci,
                somme.path("destinatari").asLong());
    }

    /** I numeri dell'attività con i nomi del contratto JSON, per esempio {@code nuclei.incontrati}. */
    private static Map<String, Integer> attivita(JsonNode attivita) {
        Map<String, Integer> numeri = new LinkedHashMap<>();
        attivita.properties().forEach(gruppo -> gruppo.getValue().properties().forEach(
                numero -> numeri.put(gruppo.getKey() + "." + numero.getKey(), numero.getValue().asInt())));
        return numeri;
    }

    private static Periodo periodo(JsonNode trimestre) {
        return new Periodo(trimestre.path("anno").asInt(), trimestre.path("numero").asInt());
    }

    private static BigDecimal decimale(JsonNode numero) {
        return numero.isNumber() ? numero.decimalValue() : BigDecimal.ZERO;
    }

    private static Instant istante(JsonNode valore) {
        return valore.isString() ? Instant.parse(valore.asString()) : null;
    }

    private static String testo(JsonNode valore) {
        return valore.isString() ? valore.asString() : null;
    }
}
