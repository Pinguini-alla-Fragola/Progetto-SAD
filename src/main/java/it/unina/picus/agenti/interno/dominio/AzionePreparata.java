package it.unina.picus.agenti.interno.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Azione preparata da un assistente per un account. Parte solo quando l'account la conferma dalla propria sessione di
 * PICUS, entro {@link #DURATA} dalla preparazione, e una sola volta.
 *
 * @param id identificativo, nel link della pagina di conferma
 * @param accountId account per cui è preparata: solo lui la vede e la conferma
 * @param ruolo ruolo dell'account alla preparazione
 * @param collegamentoId collegamento dell'assistente che l'ha preparata
 * @param tipo azione da eseguire
 * @param parametri argomenti: identificativi, codici e istanti, mai testi scritti dall'assistente
 * @param creataIl istante della preparazione
 * @param scadeIl istante oltre il quale non si conferma più
 * @param stato stato salvato
 * @param esitoIl istante dell'esito; {@code null} finché non c'è
 * @param esito frase dell'esito; {@code null} finché non c'è
 */
public record AzionePreparata(UUID id, UUID accountId, RuoloUtente ruolo, String collegamentoId, TipoAzione tipo,
        Map<String, String> parametri, Instant creataIl, Instant scadeIl, StatoAzione stato, Instant esitoIl,
        String esito) {

    /** Tempo per confermare un'azione, lo stesso promesso nella pagina del consenso. */
    public static final Duration DURATA = Duration.ofMinutes(10);

    public AzionePreparata {
        parametri = Map.copyOf(parametri);
    }

    /**
     * @param istante momento della lettura
     * @return lo stato visto in quel momento: un'azione in attesa oltre la scadenza è scaduta
     */
    public StatoAzione statoIl(Instant istante) {
        return stato == StatoAzione.IN_ATTESA && !istante.isBefore(scadeIl) ? StatoAzione.SCADUTA : stato;
    }

    /**
     * @param nome nome del parametro
     * @return valore del parametro
     * @throws IllegalStateException se l'azione non ha il parametro: lo strumento che l'ha preparata non lo ha salvato
     */
    public String parametro(String nome) {
        String valore = parametri.get(nome);
        if (valore == null) {
            throw new IllegalStateException("Parametro dell'azione mancante: " + nome);
        }
        return valore;
    }

    /**
     * @param nome nome del parametro
     * @return parametro letto come identificativo
     */
    public UUID identificativo(String nome) {
        return UUID.fromString(parametro(nome));
    }
}
