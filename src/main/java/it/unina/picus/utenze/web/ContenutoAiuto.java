package it.unina.picus.utenze.web;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Contenuti del menu Aiuto (#422), nell'ordine del menu. Ognuno ha un indirizzo stabile sotto {@code /aiuto/} e un
 * template omonimo in {@code templates/aiuto/}. Un contenuto pubblicato ha versione e data, mostrate dal menu e dalla
 * pagina; uno ancora da approvare non le ha: il menu lo indica «In arrivo» senza collegamento e il suo indirizzo
 * risponde 404. Per pubblicare una versione nuova si aggiornano insieme il testo del template, versione e data.
 */
enum ContenutoAiuto {

    MANUALE("manuale", "Manuale d’uso", new Pubblicazione("1.1", LocalDate.of(2026, 12, 7))),
    COOKIE_POLICY("cookie-policy", "Cookie policy"),
    PRIVACY_POLICY("privacy-policy", "Privacy policy");

    /** Voci del menu Aiuto: uguali per ogni account e ogni pagina, quindi calcolate una volta sola. */
    static final List<VoceAiuto> VOCI = Arrays.stream(values()).map(ContenutoAiuto::voce).toList();

    private final String nome;
    private final String titolo;
    /** Assente finché il committente non approva il testo. */
    private final Pubblicazione pubblicazione;

    ContenutoAiuto(String nome, String titolo, Pubblicazione pubblicazione) {
        this.nome = nome;
        this.titolo = titolo;
        this.pubblicazione = pubblicazione;
    }

    ContenutoAiuto(String nome, String titolo) {
        this(nome, titolo, null);
    }

    /**
     * Pagina del contenuto pubblicato con questo nome. Un nome sconosciuto e un contenuto in arrivo non hanno pagina:
     * il nome arriva dall'indirizzo e non sceglie mai un template fuori da questo elenco.
     *
     * @param nome ultimo segmento dell'indirizzo, per esempio {@code manuale}
     * @return la pagina, se il contenuto esiste ed è pubblicato
     */
    static Optional<PaginaAiuto> pagina(String nome) {
        return Arrays.stream(values())
                .filter(contenuto -> contenuto.nome.equals(nome) && contenuto.pubblicazione != null)
                .findFirst()
                .map(contenuto -> new PaginaAiuto(contenuto.titolo, "aiuto/" + contenuto.nome,
                        contenuto.pubblicazione));
    }

    private VoceAiuto voce() {
        return pubblicazione == null
                ? new VoceAiuto(titolo, false, "", "")
                : new VoceAiuto(titolo, true, "/aiuto/" + nome, pubblicazione.versione());
    }

    /**
     * Versione pubblicata di un contenuto.
     *
     * @param versione numero di versione mostrato al lettore, per esempio {@code 1.0}
     * @param data giorno da cui vale la versione
     */
    record Pubblicazione(String versione, LocalDate data) {

        private static final DateTimeFormatter DATA_ESTESA = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN);

        /** Data per esteso, per esempio «7 dicembre 2026». */
        String dataEstesa() {
            return DATA_ESTESA.format(data);
        }
    }

    /**
     * Contenuto da mostrare: titolo, template e versione.
     *
     * @param titolo titolo della pagina
     * @param vista nome del template
     * @param pubblicazione versione e data
     */
    record PaginaAiuto(String titolo, String vista, Pubblicazione pubblicazione) {}

    /**
     * Voce del menu Aiuto nella testata.
     *
     * @param titolo nome della voce
     * @param pubblicata {@code true} se il contenuto ha una pagina; altrimenti il menu mostra «In arrivo»
     * @param indirizzo pagina del contenuto, vuoto se non è pubblicato
     * @param versione versione pubblicata, vuota se non è pubblicato
     */
    record VoceAiuto(String titolo, boolean pubblicata, String indirizzo, String versione) {}
}
