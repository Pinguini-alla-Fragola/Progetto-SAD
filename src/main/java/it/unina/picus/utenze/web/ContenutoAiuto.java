package it.unina.picus.utenze.web;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Contenuti del menu Aiuto (#422), nell'ordine del menu. Ognuno ha un indirizzo stabile sotto {@code /aiuto/} e un
 * template omonimo in {@code templates/aiuto/}. Un contenuto pubblicato ha la data dell'ultimo aggiornamento,
 * mostrata dalla pagina. La disponibilità delle informative di prova non implica l'approvazione per l'esercizio.
 * Quando cambia il testo del template si aggiorna anche la data.
 */
enum ContenutoAiuto {

    MANUALE("manuale", "Manuale d’uso", new Pubblicazione(LocalDate.of(2026, 12, 14))),
    COOKIE_POLICY("cookie-policy", "Cookie policy", new Pubblicazione(LocalDate.of(2026, 12, 14))),
    PRIVACY_POLICY("privacy-policy", "Privacy policy", new Pubblicazione(LocalDate.of(2026, 12, 22)));

    static List<VoceAiuto> voci(boolean informativeDisponibili) {
        return Arrays.stream(values()).map(contenuto -> contenuto.voce(informativeDisponibili)).toList();
    }

    private final String nome;
    private final String titolo;
    private final Pubblicazione pubblicazione;

    ContenutoAiuto(String nome, String titolo, Pubblicazione pubblicazione) {
        this.nome = nome;
        this.titolo = titolo;
        this.pubblicazione = pubblicazione;
    }

    /**
     * Pagina del contenuto pubblicato con questo nome. Un nome sconosciuto e un contenuto in arrivo non hanno pagina:
     * il nome arriva dall'indirizzo e non sceglie mai un template fuori da questo elenco.
     *
     * @param nome ultimo segmento dell'indirizzo, per esempio {@code manuale}
     * @param informativeDisponibili se il profilo attivo ammette i testi di collaudo
     * @return la pagina, se il contenuto esiste ed è pubblicato
     */
    static Optional<PaginaAiuto> pagina(String nome, boolean informativeDisponibili) {
        return Arrays.stream(values())
                .filter(contenuto -> contenuto.nome.equals(nome) && contenuto.visibile(informativeDisponibili))
                .findFirst()
                .map(contenuto -> new PaginaAiuto(contenuto.titolo, "aiuto/" + contenuto.nome,
                        contenuto.pubblicazione));
    }

    private boolean visibile(boolean informativeDisponibili) {
        return this == MANUALE || informativeDisponibili;
    }

    private VoceAiuto voce(boolean informativeDisponibili) {
        return visibile(informativeDisponibili)
                ? new VoceAiuto(titolo, true, "/aiuto/" + nome)
                : new VoceAiuto(titolo, false, "");
    }

    /**
     * Pubblicazione di un contenuto.
     *
     * @param data giorno dell'ultimo aggiornamento del testo
     */
    record Pubblicazione(LocalDate data) {

        private static final DateTimeFormatter DATA_ESTESA = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN);

        /** Data per esteso, per esempio «7 dicembre 2026». */
        String dataEstesa() {
            return DATA_ESTESA.format(data);
        }
    }

    /**
     * Contenuto da mostrare: titolo, template e data dell'ultimo aggiornamento.
     *
     * @param titolo titolo della pagina
     * @param vista nome del template
     * @param pubblicazione data dell'ultimo aggiornamento
     */
    record PaginaAiuto(String titolo, String vista, Pubblicazione pubblicazione) {}

    /**
     * Voce del menu Aiuto nella testata.
     *
     * @param titolo nome della voce
     * @param pubblicata {@code true} se il contenuto ha una pagina; altrimenti il menu mostra «In arrivo»
     * @param indirizzo pagina del contenuto, vuoto se non è pubblicato
     */
    record VoceAiuto(String titolo, boolean pubblicata, String indirizzo) {}
}
