package it.unina.picus.agenti.interno.applicazione;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.shared.ParametriElencoNonValidiException;

/**
 * Argomenti di una chiamata, letti con il tipo che lo strumento si aspetta. Un argomento mancante, di tipo sbagliato o
 * fuori dai limiti ferma la chiamata con un messaggio per il modello. Gli argomenti non dichiarati nello schema sono
 * respinti, così un errore di battitura del modello non passa inosservato.
 */
public final class ArgomentiStrumento {

    private final Map<String, Object> valori;

    /**
     * @param valori argomenti ricevuti; {@code null} per nessuno
     */
    public ArgomentiStrumento(Map<String, Object> valori) {
        this.valori = valori == null ? Map.of() : Map.copyOf(valori.entrySet().stream()
                .filter(voce -> voce.getKey() != null && voce.getValue() != null)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    /**
     * Respinge gli argomenti che lo strumento non dichiara.
     *
     * @param ammessi nomi dichiarati nello schema
     * @return questi argomenti
     */
    public ArgomentiStrumento soloTra(Collection<String> ammessi) {
        valori.keySet().stream().filter(nome -> !ammessi.contains(nome)).sorted().findFirst().ifPresent(nome -> {
            throw new StrumentoNonEseguibileException("Argomento non previsto: " + nome + ".");
        });
        return this;
    }

    /**
     * @param nome nome dell'argomento
     * @return testo, se presente e non vuoto
     */
    public Optional<String> testo(String nome) {
        Object valore = valori.get(nome);
        if (valore == null) {
            return Optional.empty();
        }
        if (!(valore instanceof String testo)) {
            throw new StrumentoNonEseguibileException("L'argomento " + nome + " deve essere un testo.");
        }
        return testo.isBlank() ? Optional.empty() : Optional.of(testo.strip());
    }

    /**
     * Applica i limiti degli elenchi del sito prima di interrogare le API delle richieste.
     *
     * @param nome argomento del filtro testuale
     * @return testo normalizzato, vuoto se il filtro manca
     * @throws StrumentoNonEseguibileException se il testo viola un limite di ricerca
     */
    public String ricerca(String nome) {
        var parametri = new ParametriElenco();
        String filtro = parametri.testo(testo(nome).orElse(""));
        try {
            parametri.verifica();
        } catch (ParametriElencoNonValidiException e) {
            throw new StrumentoNonEseguibileException(e.campi().getOrDefault("testo", e.getMessage()));
        }
        return filtro;
    }

    /**
     * @param nome nome dell'argomento
     * @return identificativo letto dall'argomento obbligatorio
     */
    public UUID identificativo(String nome) {
        String testo = testo(nome).orElseThrow(() -> new StrumentoNonEseguibileException(
                "Manca l'argomento " + nome + "."));
        try {
            return UUID.fromString(testo);
        } catch (IllegalArgumentException e) {
            throw new StrumentoNonEseguibileException("L'argomento " + nome + " non è un identificativo valido.");
        }
    }

    /**
     * @param nome nome dell'argomento
     * @param minimo valore minimo
     * @param massimo valore massimo
     * @param predefinito valore se l'argomento manca
     * @return numero intero nei limiti
     */
    public int intero(String nome, int minimo, int massimo, int predefinito) {
        Object valore = valori.get(nome);
        if (valore == null) {
            return predefinito;
        }
        if (!(valore instanceof Number numero) || numero.doubleValue() != Math.rint(numero.doubleValue())) {
            throw new StrumentoNonEseguibileException("L'argomento " + nome + " deve essere un numero intero.");
        }
        long intero = numero.longValue();
        if (intero < minimo || intero > massimo) {
            throw new StrumentoNonEseguibileException(
                    "L'argomento " + nome + " deve essere tra " + minimo + " e " + massimo + ".");
        }
        return (int) intero;
    }

    /**
     * @param nome nome dell'argomento
     * @param ammessi valori ammessi
     * @return valore scelto, se presente
     */
    public Optional<String> scelta(String nome, Set<String> ammessi) {
        Optional<String> scelto = testo(nome);
        if (scelto.isPresent() && !ammessi.contains(scelto.get())) {
            throw new StrumentoNonEseguibileException("L'argomento " + nome + " ammette solo: "
                    + String.join(", ", ammessi.stream().sorted().toList()) + ".");
        }
        return scelto;
    }

    /**
     * @param nome nome dell'argomento
     * @return data nel formato AAAA-MM-GG, se presente
     */
    public Optional<LocalDate> data(String nome) {
        try {
            return testo(nome).map(LocalDate::parse);
        } catch (DateTimeParseException e) {
            throw new StrumentoNonEseguibileException("L'argomento " + nome + " deve essere una data AAAA-MM-GG.");
        }
    }

    /**
     * @param nome nome dell'argomento
     * @param predefinito valore se l'argomento manca
     * @return valore vero o falso
     */
    public boolean vero(String nome, boolean predefinito) {
        Object valore = valori.get(nome);
        if (valore == null) {
            return predefinito;
        }
        if (!(valore instanceof Boolean booleano)) {
            throw new StrumentoNonEseguibileException("L'argomento " + nome + " deve essere true o false.");
        }
        return booleano;
    }
}
