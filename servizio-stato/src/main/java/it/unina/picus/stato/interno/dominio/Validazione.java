package it.unina.picus.stato.interno.dominio;

import java.util.List;

/** Regole comuni ai testi e all'elenco dei servizi di incidenti e manutenzioni. */
final class Validazione {
    static final int LUNGHEZZA_TITOLO = 120;
    static final int LUNGHEZZA_TESTO = 1000;
    static final int MAX_AGGIORNAMENTI = 100;
    static final int MAX_SERVIZI = 20;

    private Validazione() {}

    /** Testo di una riga: senza spazi ai bordi, senza caratteri di controllo e di lunghezza limitata. */
    static String riga(String valore, String campo, int massimo) {
        if (valore == null || valore.isBlank()) throw new IllegalArgumentException(campo + " è obbligatorio");
        String pulito = valore.strip();
        if (pulito.length() > massimo) {
            throw new IllegalArgumentException(campo + " supera " + massimo + " caratteri");
        }
        if (pulito.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(campo + " contiene caratteri non ammessi");
        }
        return pulito;
    }

    /** Almeno un servizio, senza ripetizioni né voci vuote. */
    static List<String> servizi(List<String> servizi) {
        if (servizi == null || servizi.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un servizio coinvolto");
        }
        var distinti = servizi.stream().distinct().toList();
        if (distinti.size() > MAX_SERVIZI || distinti.stream().anyMatch(s -> s == null || s.isBlank())) {
            throw new IllegalArgumentException("L'elenco dei servizi coinvolti non è valido");
        }
        return distinti;
    }
}
