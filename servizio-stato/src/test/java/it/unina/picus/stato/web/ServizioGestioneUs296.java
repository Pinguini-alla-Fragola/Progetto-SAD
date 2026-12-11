package it.unina.picus.stato.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * US-296 · Servizio di stato avviato con la gestione degli incidenti, usato dall'esterno come farebbe il team con
 * {@code curl}: scritture su {@code /gestione/incidenti} con l'intestazione {@code Authorization} scelta dalla prova e
 * letture pubbliche di {@code /stato/stato.json}. Riusa {@link ServizioStatoAvviato} per composizione (nessun tag
 * ereditato) e imposta solo le variabili documentate {@code STATO_GESTIONE_TOKEN} e {@code STATO_ARCHIVIO_INCIDENTI}.
 * L'archivio degli incidenti sta in una cartella propria, distinta da quella dello storico giornaliero.
 */
final class ServizioGestioneUs296 implements AutoCloseable {
    /** Token sintetico di prova: 48 caratteri, oltre il minimo documentato di 32. */
    static final String TOKEN = "us296-token-sintetico-di-prova-0123456789abcdefg";
    static final String BEARER = "Bearer " + TOKEN;
    static final String PERCORSO = "/gestione/incidenti";

    private final ServizioStatoAvviato servizio;
    private final Path archivioIncidenti;

    private ServizioGestioneUs296(ServizioStatoAvviato servizio, Path archivioIncidenti) {
        this.servizio = servizio;
        this.archivioIncidenti = archivioIncidenti;
    }

    /**
     * Avvia il servizio con il token indicato ({@code ""} disattiva la gestione). Lo storico va in
     * {@code cartellaStorico}, gli incidenti nel file {@code archivioIncidenti}.
     */
    static ServizioGestioneUs296 avvia(Path cartellaStorico, Path archivioIncidenti, String token,
                                       ComponenteFinto picus, ComponenteFinto rendicontazione,
                                       ComponenteFinto oscuratore) {
        ServizioStatoAvviato.cartelle(cartellaStorico, archivioIncidenti.getParent());
        var servizio = ServizioStatoAvviato.avvia(cartellaStorico, picus, rendicontazione, oscuratore, Map.of(
                "STATO_GESTIONE_TOKEN", token,
                "STATO_ARCHIVIO_INCIDENTI", archivioIncidenti.toString()));
        return new ServizioGestioneUs296(servizio, archivioIncidenti);
    }

    // Scritture del team

    /** POST con corpo JSON (o senza corpo se {@code corpo} è null) e l'intestazione Authorization indicata, o nessuna. */
    HttpResponse<String> post(String percorso, String autorizzazione, String corpo) {
        return servizio.invia("POST", percorso, autorizzazione, corpo);
    }

    /** GET con l'intestazione Authorization indicata. */
    HttpResponse<String> get(String percorso, String autorizzazione) {
        return servizio.invia("GET", percorso, autorizzazione, null);
    }

    /** Apre un incidente con il token del team, verifica il 201 e restituisce l'incidente della risposta. */
    Map<String, Object> apri(String titolo, String impatto, List<String> componenti) {
        var risposta = post(PERCORSO, BEARER, corpoApertura(titolo, impatto, componenti));
        assertThat(risposta.statusCode()).as("apertura con il token del team: " + risposta.body()).isEqualTo(201);
        return json(risposta);
    }

    static String percorsoAggiornamenti(String id) {
        return PERCORSO + "/" + id + "/aggiornamenti";
    }

    static String percorsoRisoluzione(String id) {
        return PERCORSO + "/" + id + "/risoluzione";
    }

    /** Corpo documentato per l'apertura. I testi di prova sono sintetici e senza virgolette. */
    static String corpoApertura(String titolo, String impatto, List<String> componenti) {
        var elenco = String.join(",", componenti.stream().map(c -> "\"" + c + "\"").toList());
        return "{\"titolo\":\"" + titolo + "\",\"impatto\":\"" + impatto + "\",\"componenti\":[" + elenco + "]}";
    }

    /** Corpo documentato per aggiornamenti e risoluzione. */
    static String corpoTesto(String testo) {
        return "{\"testo\":\"" + testo + "\"}";
    }

    // Letture pubbliche

    /** I dati pubblici correnti di {@code stato.json}. */
    Map<String, Object> stato() {
        return servizio.stato();
    }

    /** L'incidente con questo id in {@code stato.json}, se pubblicato: il confronto non dipende dagli altri incidenti. */
    Optional<Map<String, Object>> incidentePubblico(String id) {
        return incidenti(stato()).stream().filter(i -> id.equals(i.get("id"))).findFirst();
    }

    /** Incidenti di {@code stato.json} con questo titolo: per verificare che un tentativo non ne abbia creato uno. */
    List<Map<String, Object>> incidentiConTitolo(String titolo) {
        return incidenti(stato()).stream().filter(i -> titolo.equals(i.get("titolo"))).toList();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> incidenti(Map<String, Object> stato) {
        return (List<Map<String, Object>>) stato.get("incidenti");
    }

    /** Byte correnti del file degli incidenti; vuoto se il file non esiste ancora. */
    byte[] archivio() {
        return ServizioStatoAvviato.byteDi(archivioIncidenti);
    }

    static Map<String, Object> json(HttpResponse<String> risposta) {
        return ServizioStatoAvviato.json(risposta);
    }

    @Override
    public void close() {
        servizio.close();
    }
}
