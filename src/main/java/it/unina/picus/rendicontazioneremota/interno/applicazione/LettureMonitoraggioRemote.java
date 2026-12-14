package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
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
    /** Il servizio restituisce tutte le voci anche con zero schede. Si leggono solo i campi del contratto. */
    private static final List<String> VOCI = List.of("NUCLEI_INCONTRATI", "NUCLEI_SERVIZI_PUBBLICI",
            "NUCLEI_SERVIZI_PRIVATI", "DONNE", "UOMINI", "ETA_MINORI", "ETA_18_29", "ETA_30_64", "ETA_DA_65",
            "DISABILITA", "PAESI_TERZI", "STRANIERI_MINORANZE", "SENZA_DIMORA");
    private static final Map<String, List<String>> ATTIVITA = Map.of(
            "nuclei", List.of("incontrati", "serviziPubblici", "serviziPrivati"),
            "destinatari", List.of("donne", "uomini"),
            "eta", List.of("minori", "da18a29", "da30a64", "da65"),
            "diCui", List.of("disabilita", "paesiTerzi", "stranieriMinoranze", "senzaDimora"));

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
        Periodo periodo = periodo(riepilogo.path("trimestre"));
        verifica(periodo.equals(new Periodo(anno, trimestre)));
        return new QuadroTrimestre(periodo, avanzamento(riepilogo.path("operatori")),
                avanzamento(riepilogo.path("opt")), new OreECosto(conteggio(complessive.path("schede")),
                        decimale(complessive.path("ore")), decimale(complessive.path("costo"))));
    }

    @Override
    public InviiMancanti mancanti(IdentitaAutenticata attore, int anno, int trimestre) {
        String percorso = TRIMESTRI + anno + "/" + trimestre + "/invii";
        JsonNode opt = leggi(attore, percorso, "tipo=opt&stato=mancanti&pagina=0&dimensione=" + OPT_MANCANTI_MASSIME);
        JsonNode operatori = leggi(attore, percorso, "tipo=operatori&stato=mancanti&pagina=0&dimensione=1");
        List<String> nomi = new ArrayList<>();
        elenco(opt.path("elementi")).forEach(invio -> nomi.add(testo(invio.path("nome"))));
        long totale = conteggio(opt.path("totale"));
        verifica(nomi.size() == Math.min(totale, OPT_MANCANTI_MASSIME));
        return new InviiMancanti(new Periodo(anno, trimestre), nomi, totale, conteggio(operatori.path("totale")));
    }

    @Override
    public StatoScheda scheda(IdentitaAutenticata attore, Integer anno, Integer trimestre) {
        String query = anno == null && trimestre == null ? null : "anno=" + anno + "&trimestre=" + trimestre;
        JsonNode modulo = leggi(attore, "/api/monitoraggio/schede/modulo", query);
        JsonNode inviata = modulo.path("inviata");
        JsonNode rettifica = modulo.path("rettifica");
        List<Periodo> inviati = new ArrayList<>();
        elenco(modulo.path("inviati")).forEach(periodo -> inviati.add(periodo(periodo)));
        verifica(inviata.isNull() || inviata.isObject());
        String stato = testo(rettifica.path("stato"));
        verifica(List.of("APERTA", "CHIUSA", "SCADUTA").contains(stato));
        boolean presente = inviata.isObject();
        return new StatoScheda(periodo(modulo.path("trimestre")), presente,
                presente ? intero(inviata.path("versione"), 1, Integer.MAX_VALUE) : null,
                presente ? istante(inviata.path("inviataIl")) : null,
                presente ? istanteFacoltativo(inviata.path("rettificataIl")) : null,
                presente ? attivita(inviata.path("attivita")) : Map.of(), stato,
                istanteFacoltativo(rettifica.path("scadenza")), periodo(modulo.path("ultimoConcluso")), inviati);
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
        JsonNode valori = somme.path("voci");
        VOCI.forEach(voce -> voci.put(voce, conteggio(valori.path(voce))));
        return new Avanzamento(conteggio(somme.path("ricevute")), conteggio(somme.path("attese")), voci,
                conteggio(somme.path("destinatari")));
    }

    /** I numeri dell'attività con i nomi del contratto JSON, per esempio {@code nuclei.incontrati}. */
    private static Map<String, Integer> attivita(JsonNode attivita) {
        Map<String, Integer> numeri = new LinkedHashMap<>();
        ATTIVITA.forEach((gruppo, campi) -> campi.forEach(campo -> numeri.put(gruppo + "." + campo,
                intero(attivita.path(gruppo).path(campo), 0, Integer.MAX_VALUE))));
        return numeri;
    }

    private static Periodo periodo(JsonNode trimestre) {
        return new Periodo(intero(trimestre.path("anno"), 2000, 2100), intero(trimestre.path("numero"), 1, 4));
    }

    /** Nessuna conversione implicita di valori mancanti, stringhe o frazioni in conteggi validi. */
    private static long conteggio(JsonNode nodo) {
        verifica(nodo.isIntegralNumber() && nodo.canConvertToLong() && nodo.longValue() >= 0);
        return nodo.longValue();
    }

    private static int intero(JsonNode nodo, int minimo, int massimo) {
        long valore = conteggio(nodo);
        verifica(valore >= minimo && valore <= massimo);
        return (int) valore;
    }

    private static BigDecimal decimale(JsonNode numero) {
        verifica(numero.isNumber() && Double.isFinite(numero.doubleValue()));
        BigDecimal valore = numero.decimalValue();
        verifica(valore.signum() >= 0);
        return valore;
    }

    private static JsonNode elenco(JsonNode valore) {
        verifica(valore.isArray());
        return valore;
    }

    private static Instant istanteFacoltativo(JsonNode valore) {
        return valore.isNull() || valore.isMissingNode() ? null : istante(valore);
    }

    private static Instant istante(JsonNode valore) {
        try {
            return Instant.parse(testo(valore));
        } catch (DateTimeParseException e) {
            throw new RendicontazioneNonDisponibileException("Data di rendicontazione non valida", e);
        }
    }

    private static String testo(JsonNode valore) {
        verifica(valore.isString() && !valore.asString().isBlank());
        return valore.asString();
    }

    /** Una risposta HTTP 200 fuori contratto indica indisponibilità del servizio, come un JSON illeggibile. */
    private static void verifica(boolean valida) {
        if (!valida) {
            throw new RendicontazioneNonDisponibileException("Dati di rendicontazione incompleti o non validi", null);
        }
    }
}
