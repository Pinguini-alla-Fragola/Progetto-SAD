package it.unina.picus.shared.eventi;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Tipo di un evento pubblicato: chi lo produce e come si chiama. Sul broker diventa la chiave di instradamento
 * {@code <produttore>.<nome>}, per esempio {@code utenze.AccountAggiornato}.
 *
 * @param produttore modulo o servizio che produce l'evento, in minuscolo
 * @param nome nome dell'evento, come lo legge il consumatore nella busta
 */
public record TipoEvento(String produttore, String nome) {

    private static final Pattern PATTERN_PRODUTTORE = Pattern.compile("[a-z]+");
    private static final Pattern PATTERN_NOME_EVENTO = Pattern.compile("[A-Z][A-Za-z]+");

    /**
     * Controlla produttore e nome.
     *
     * @throws IllegalArgumentException se il produttore non è una parola minuscola o il nome non è in PascalCase
     */
    public TipoEvento {
        if (!PATTERN_PRODUTTORE.matcher(Objects.requireNonNull(produttore, "produttore")).matches()) {
            throw new IllegalArgumentException("Produttore non valido: " + produttore);
        }
        if (!PATTERN_NOME_EVENTO.matcher(Objects.requireNonNull(nome, "nome")).matches()) {
            throw new IllegalArgumentException("Nome dell'evento non valido: " + nome);
        }
    }

    /**
     * Chiave di instradamento sul broker.
     *
     * @return {@code <produttore>.<nome>}
     */
    public String chiaveDiInstradamento() {
        return produttore + "." + nome;
    }
}
