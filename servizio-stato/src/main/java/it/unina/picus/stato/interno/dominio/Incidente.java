package it.unina.picus.stato.interno.dominio;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import it.unina.picus.stato.api.OperazioneNonConsentitaException;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.Impatto;

/**
 * Un incidente pubblicato dal team. Ogni modifica restituisce un nuovo incidente e quello originale non cambia.
 * Contiene solo testi sintetici e già validati: niente autore, log o dettagli interni.
 *
 * @param id            identificativo stabile usato nei dati pubblici
 * @param titolo        descrizione sintetica
 * @param impatto       gravità dichiarata dal team
 * @param componenti    identificativi dei servizi coinvolti
 * @param iniziatoIl    istante di apertura
 * @param risoltoIl     istante di chiusura, assente finché l'incidente è in corso
 * @param aggiornamenti messaggi pubblicati, dal più vecchio al più recente
 */
public record Incidente(String id, String titolo, Impatto impatto, List<String> componenti, Instant iniziatoIl,
                        Instant risoltoIl, List<Aggiornamento> aggiornamenti) {
    static final int LUNGHEZZA_TITOLO = 120;
    static final int LUNGHEZZA_TESTO = 1000;
    static final int MAX_COMPONENTI = 20;
    static final int MAX_AGGIORNAMENTI = 100;

    public Incidente {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("L'incidente non ha un identificativo");
        titolo = testo(titolo, "Il titolo", LUNGHEZZA_TITOLO);
        if (impatto == null) throw new IllegalArgumentException("L'impatto è obbligatorio");
        componenti = componentiValidi(componenti);
        if (iniziatoIl == null) throw new IllegalArgumentException("L'istante di apertura è obbligatorio");
        if (risoltoIl != null && risoltoIl.isBefore(iniziatoIl)) {
            throw new IllegalArgumentException("La risoluzione non può precedere l'apertura");
        }
        aggiornamenti = aggiornamenti == null ? List.of() : List.copyOf(aggiornamenti);
        if (aggiornamenti.size() > MAX_AGGIORNAMENTI) {
            throw new IllegalArgumentException("Troppi aggiornamenti per un incidente");
        }
    }

    /** Apre un incidente in corso e senza aggiornamenti. */
    public static Incidente apri(String id, String titolo, Impatto impatto, List<String> componenti, Instant ora) {
        return new Incidente(id, titolo, impatto, componenti, ora, null, List.of());
    }

    public boolean risolto() {
        return risoltoIl != null;
    }

    /** Aggiunge un messaggio a un incidente in corso. */
    public Incidente aggiorna(String testoAggiornamento, Instant ora) {
        if (risolto()) throw new OperazioneNonConsentitaException("L'incidente è già risolto");
        if (aggiornamenti.size() >= MAX_AGGIORNAMENTI) {
            throw new OperazioneNonConsentitaException("L'incidente ha raggiunto il numero massimo di aggiornamenti");
        }
        return conAggiornamenti(testoAggiornamento, ora, null);
    }

    /** Chiude un incidente in corso. Un ultimo messaggio, se c'è, compare tra gli aggiornamenti. */
    public Incidente risolvi(String testoFinale, Instant ora) {
        if (risolto()) throw new OperazioneNonConsentitaException("L'incidente è già risolto");
        boolean conMessaggio = testoFinale != null && !testoFinale.isBlank();
        if (conMessaggio && aggiornamenti.size() >= MAX_AGGIORNAMENTI) {
            throw new OperazioneNonConsentitaException("L'incidente ha raggiunto il numero massimo di aggiornamenti");
        }
        return conMessaggio ? conAggiornamenti(testoFinale, ora, ora)
                : new Incidente(id, titolo, impatto, componenti, iniziatoIl, ora, aggiornamenti);
    }

    /** Forma pubblicata nei dati di stato. */
    public StatoPubblico.Incidente pubblico() {
        return new StatoPubblico.Incidente(id, titolo, impatto.name(), componenti, iniziatoIl, risoltoIl, aggiornamenti);
    }

    private Incidente conAggiornamenti(String testoAggiornamento, Instant ora, Instant chiusura) {
        var nuovi = new ArrayList<>(aggiornamenti);
        nuovi.add(new Aggiornamento(ora, testo(testoAggiornamento, "Il testo", LUNGHEZZA_TESTO)));
        return new Incidente(id, titolo, impatto, componenti, iniziatoIl, chiusura, nuovi);
    }

    private static List<String> componentiValidi(List<String> componenti) {
        if (componenti == null || componenti.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un servizio coinvolto");
        }
        var distinti = componenti.stream().distinct().toList();
        if (distinti.size() > MAX_COMPONENTI || distinti.stream().anyMatch(c -> c == null || c.isBlank())) {
            throw new IllegalArgumentException("L'elenco dei servizi coinvolti non è valido");
        }
        return distinti;
    }

    /** Testo di una riga: senza spazi ai bordi, senza caratteri di controllo e di lunghezza limitata. */
    private static String testo(String valore, String campo, int massimo) {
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
}
